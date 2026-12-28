package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.feature.MessageSink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Health check, repair, download verification, and diagnostic export.
 * Repair only resets the engine, clears orphan temporary files, and
 * settles stuck queue items; history, settings, and cookie profiles
 * are left alone.
 */
class SettingsHealthController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val tasks: TaskRepository,
    private val engine: EngineGateway,
    private val downloads: DownloadGateway,
    private val temporaryFiles: TemporaryFileCleaner,
    private val backupFiles: BackupFileStore,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    private val _state = MutableStateFlow(HealthState())
    val state: StateFlow<HealthState> = _state.asStateFlow()

    /** Diagnostic text held across the document-picker round trip. */
    private var pendingDiagnosticsText: String? = null

    fun runHealthCheck(snapshot: HealthPlatformSnapshot, cookies: HealthCookieSummary) {
        if (_state.value.busy) return
        _state.update { it.copy(checking = true) }
        scope.launch {
            try {
                val results = evaluate(snapshot, cookies)
                _state.update {
                    it.copy(
                        checking = false,
                        results = results,
                        checkedAtMillis = System.currentTimeMillis(),
                    )
                }
            } catch (error: CancellationException) {
                _state.update { it.copy(checking = false) }
                throw error
            } catch (_: Exception) {
                _state.update { it.copy(checking = false) }
                messages.showRes(R.string.health_check_failed)
            }
        }
    }

    private suspend fun evaluate(
        snapshot: HealthPlatformSnapshot,
        cookies: HealthCookieSummary,
    ): List<HealthCheckResult> {
        val settings = settingsRepository.current()
        val tools = runCatching { engine.toolAvailability() }.getOrDefault(emptyMap())
        return SettingsHealthLogic.evaluate(
            HealthInputs(
                engineVersion = engine.version().ifBlank { settings.engineVersion },
                engineState = engine.state.value,
                tools = tools,
                platform = snapshot,
                cookies = cookies,
                queueTasks = tasks.queueSummaries().first(),
                runningCount = downloads.runningCount(),
                nowMillis = System.currentTimeMillis(),
            ),
        )
    }

    fun repair() {
        if (_state.value.busy) return
        _state.update { it.copy(repairing = true, repairReport = "") }
        scope.launch {
            try {
                if (downloads.liveRunningCount() > 0) {
                    _state.update { it.copy(repairing = false) }
                    messages.showRes(R.string.health_repair_active_downloads)
                    return@launch
                }
                val lines = mutableListOf<String>()

                val engineResult = runCatching { engine.repairEngine() }
                lines += engineResult.fold(
                    onSuccess = { summary ->
                        val clean = Redaction.redact(summary).trim()
                        if (clean.isBlank()) {
                            platform.string(R.string.health_repair_engine_done)
                        } else {
                            clean
                        }
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        platform.string(R.string.health_repair_engine_failed)
                    },
                )
                if (engineResult.isSuccess) {
                    runCatching {
                        settingsRepository.update {
                            it.copy(engineVersion = engine.version())
                        }
                    }
                }

                val cleaned = runCatching {
                    temporaryFiles.clear(tasks.protectedTaskIds())
                }
                lines += if (cleaned.isSuccess) {
                    platform.string(R.string.health_repair_temp_done)
                } else {
                    val error = cleaned.exceptionOrNull()
                    if (error is CancellationException) throw error
                    platform.string(R.string.health_repair_temp_failed)
                }

                val recovered = runCatching { downloads.recoverQueue() }
                lines += recovered.fold(
                    onSuccess = { count ->
                        platform.quantityString(
                            R.plurals.health_repair_queue_done,
                            count,
                            count,
                        )
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        platform.string(R.string.health_repair_queue_failed)
                    },
                )

                val report = lines.joinToString("\n")
                _state.update { it.copy(repairing = false, repairReport = report) }
                messages.show(report.replace("\n", " "))
            } catch (error: CancellationException) {
                _state.update { it.copy(repairing = false) }
                throw error
            }
        }
    }

    fun verifyDownloads() {
        if (_state.value.busy) return
        _state.update { it.copy(verifying = true) }
        scope.launch {
            try {
                tasks.verifyStoredOutputs()
                val summary = SettingsHealthLogic.verificationSummary(
                    tasks.storageProjection().first(),
                )
                _state.update { it.copy(verifying = false, verification = summary) }
                messages.show(
                    platform.string(
                        R.string.health_verify_result,
                        summary.checkedCompleted,
                        summary.missing,
                        summary.corruptSuspect,
                    ),
                )
            } catch (error: CancellationException) {
                _state.update { it.copy(verifying = false) }
                throw error
            } catch (_: Exception) {
                _state.update { it.copy(verifying = false) }
                messages.showRes(R.string.health_verify_failed)
            }
        }
    }

    fun prepareDiagnosticsExport(request: HealthDiagnosticsRequest, onReady: () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(verifying = true) }
        scope.launch {
            try {
                pendingDiagnosticsText = buildDiagnostics(request)
                onReady()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.update { it.copy(verifying = false) }
                messages.showRes(R.string.health_diagnostics_failed)
            }
        }
    }

    fun writePendingDiagnostics(uri: String?) {
        val text = pendingDiagnosticsText
        pendingDiagnosticsText = null
        _state.update { it.copy(verifying = false) }
        if (uri == null || text == null) return
        scope.launch {
            runCatching { backupFiles.write(uri, text) }
                .onSuccess { messages.showRes(R.string.health_diagnostics_exported) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    messages.showRes(R.string.health_diagnostics_failed)
                }
        }
    }

    private suspend fun buildDiagnostics(request: HealthDiagnosticsRequest): String {
        val settings = settingsRepository.current()
        val queue = tasks.queueSummaries().first()
        val history = tasks.historySummaries().first()
        val counts = tasks.taskListCounts().first()
        val logTaskIds = (queue + history)
            .sortedWith(
                compareByDescending<com.wyzro.cassandra.core.model.TaskSummary> {
                    it.status == TaskStatus.FAILED || it.status == TaskStatus.INTERRUPTED
                }.thenByDescending { it.updatedAtMillis },
            )
            .filter { !it.incognito }
            .take(3)
            .map { it.id }
        val recentLogs = logTaskIds.flatMap { taskId ->
            runCatching { tasks.observeLogs(taskId).first() }
                .getOrDefault(emptyList())
                .takeLast(20)
                .map { log -> "${log.level}: ${log.message}" }
        }
        return SettingsHealthLogic.diagnosticJson(
            request = request,
            generatedAtMillis = System.currentTimeMillis(),
            engineVersion = engine.version().ifBlank { settings.engineVersion },
            engineState = engine.state.value,
            tools = runCatching { engine.toolAvailability() }.getOrDefault(emptyMap()),
            queueTasks = queue,
            runningCount = downloads.runningCount(),
            historyCount = counts.history,
            projection = tasks.storageProjection().first(),
            recentLogs = recentLogs,
        )
    }
}
