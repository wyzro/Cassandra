package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.engine.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.update.UpdateErrorKind
import com.wyzro.cassandra.core.update.UpdateException
import com.wyzro.cassandra.core.update.UpdateInfo
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.SettingsState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** App self-update state; held here so scrolling or leaving the About
 * category never cancels a check or download. */
data class AppUpdateState(
    val phase: String = "idle",
    val info: UpdateInfo? = null,
    val progress: Float = -1f,
    val downloadedApkPath: String = "",
    val errorKind: String = "",
) {
    val busy: Boolean get() = phase == "checking" || phase == "downloading"
}

/**
 * Settings, templates, observed sources, engine maintenance, backup, and
 * app-update state. Backup document IO and update orchestration run in
 * this scope, not in a LazyColumn item.
 */
class SettingsController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val templatesRepository: TemplateRepository,
    private val observedSourcesRepository: ObservedSourceRepository,
    private val tasks: TaskRepository,
    private val engine: EngineGateway,
    private val downloads: DownloadGateway,
    private val backupManager: BackupManager,
    private val backupFiles: BackupFileStore,
    private val temporaryFiles: TemporaryFileCleaner,
    private val appUpdates: AppUpdateGateway,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    /**
     * UI settings state. [SettingsState.Loading] until DataStore first
     * emits; domain operations never read this flow, they load
     * [currentSettings] or query the repository directly.
     */
    val settingsState: StateFlow<SettingsState> = settingsRepository.settings
        .map<AppSettings, SettingsState> { SettingsState.Loaded(it) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), SettingsState.Loading)

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val templates: StateFlow<List<TemplateUi>> = templatesRepository.observeAll()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val observedSources: StateFlow<List<ObservedSourceUi>> =
        observedSourcesRepository.observeAll()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val engineState = engine.state

    /** Corrupt-settings recovery banner state. */
    val settingsRecovery = settingsRepository.recoveryState

    fun restoreCorruptSettings() {
        scope.launch {
            val restored = settingsRepository.restoreCorruptSettings()
            messages.showRes(
                if (restored) {
                    R.string.settings_recovery_restored
                } else {
                    R.string.settings_recovery_restore_failed
                },
            )
        }
    }

    fun discardCorruptSettings() {
        scope.launch { settingsRepository.discardCorruptSettings() }
    }

    suspend fun currentSettings(): AppSettings = settingsRepository.current()

    fun refreshEngineVersion() {
        scope.launch {
            val actual = engine.version()
            if (settingsRepository.current().engineVersion != actual) {
                settingsRepository.update { it.copy(engineVersion = actual) }
            }
        }
    }

    internal suspend fun ensureEngineFresh() {
        val current = settingsRepository.current()
        if (!engine.isStale(engine.version())) return
        if (!current.autoCheckEngineUpdates && !current.autoUpdateEngine) return
        val freshness = try {
            engine.ensureFresh(current.updateChannel)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.isProgrammingError()) throw error
            return
        }
        settingsRepository.update {
            it.copy(
                engineVersion = freshness.versionAfter,
                engineLastCheckedMillis = System.currentTimeMillis(),
                engineLastUpdatedMillis = if (
                    freshness.status == EngineFreshnessStatus.UPDATED
                ) {
                    System.currentTimeMillis()
                } else {
                    it.engineLastUpdatedMillis
                },
            )
        }
        if (freshness.status != EngineFreshnessStatus.CURRENT) {
            messages.show(freshness.message)
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launch {
            val current = settingsRepository.current()
            val preview = transform(current)
            val error = Arguments.validateOptions(preview.defaultOptions)
            if (error != null &&
                argumentFieldsChanged(current.defaultOptions, preview.defaultOptions)
            ) {
                messages.show(error)
                return@launch
            }
            runCatching { settingsRepository.update(transform) }
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    messages.showRes(R.string.msg_could_not_save_settings)
                }
        }
    }

    private fun argumentFieldsChanged(before: DownloadOptions, after: DownloadOptions): Boolean {
        return before.customArguments != after.customArguments ||
            before.customCommand != after.customCommand ||
            before.extractorArguments != after.extractorArguments ||
            before.jsRuntime != after.jsRuntime ||
            before.filenameTemplate != after.filenameTemplate ||
            before.poToken != after.poToken
    }

    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) {
        val error = Arguments.validateCustomArgumentText(arguments)
            ?: options?.let { Arguments.validateOptions(it) }
        if (error != null) {
            messages.show(error)
            return
        }
        scope.launch {
            runCatching {
                templatesRepository.save(
                    id = id,
                    name = name.trim().ifBlank {
                        platform.string(R.string.msg_custom_template)
                    },
                    arguments = arguments.trim(),
                    options = options,
                )
            }.onSuccess {
                messages.showRes(R.string.ui_template_saved)
            }.onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                messages.showRes(R.string.msg_could_not_save_template)
            }
        }
    }

    fun deleteTemplate(id: String) {
        scope.launch { templatesRepository.delete(id) }
    }

    fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) {
        Arguments.validateOptions(options)?.let { error ->
            messages.show(error)
            return
        }
        scope.launch {
            runCatching {
                observedSourcesRepository.save(
                    id = id,
                    label = label.trim().ifBlank {
                        Urls.displayHost(url).ifBlank {
                            platform.string(R.string.msg_observed_source_default)
                        }
                    },
                    url = url.trim(),
                    options = options,
                    destinationUri = settingsRepository.current().destinationUri,
                    intervalMinutes = intervalMinutes.coerceAtLeast(15),
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    enabled = enabled,
                )
                platform.schedulePeriodic()
            }.onSuccess {
                messages.showRes(R.string.ui_observed_source_saved)
            }.onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                messages.showRes(R.string.msg_could_not_save_observed_source)
            }
        }
    }

    fun deleteObservedSource(id: String) {
        scope.launch { observedSourcesRepository.delete(id) }
    }

    fun checkObservedSourcesNow() {
        platform.checkObservedSourcesNow()
        messages.showRes(R.string.ui_checking_observed_sources)
    }

    fun updateEngine() {
        scope.launch {
            runCatching {
                if (downloads.runningCount() > 0) {
                    throw IllegalStateException(
                        platform.string(R.string.msg_pause_before_engine_update),
                    )
                }
                val result = engine.update(
                    settingsRepository.current().updateChannel,
                )
                settingsRepository.update {
                    it.copy(
                        engineVersion = engine.version(),
                        engineLastCheckedMillis = System.currentTimeMillis(),
                        engineLastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
                result
            }.onSuccess(messages::show)
                .onFailure {
                    messages.show(
                        it.message ?: platform.string(R.string.msg_engine_update_failed),
                    )
                }
        }
    }

    fun initializeEngine() {
        scope.launch {
            runCatching { engine.initialize() }
                .onSuccess {
                    settingsRepository.update {
                        it.copy(engineVersion = engine.version())
                    }
                    messages.showRes(R.string.msg_engine_ready, engine.version())
                }
                .onFailure {
                    messages.show(
                        it.message ?: platform.string(R.string.msg_engine_init_failed),
                    )
                }
        }
    }

    fun clearTemporaryFiles() {
        scope.launch {
            // Protected ids come from the repository before any deletion,
            // never from a possibly-unloaded UI flow.
            val protectedTaskIds = tasks.protectedTaskIds()
            temporaryFiles.clear(protectedTaskIds)
            messages.showRes(R.string.ui_cache_and_finished_temporary_files_cleared)
        }
    }

    fun clearDownloadArchive() {
        scope.launch {
            tasks.clearDownloadArchive()
            messages.showRes(R.string.ui_download_archive_cleared)
        }
    }

    suspend fun exportBackup(): String = backupManager.export()

    /** Export text held across the document-picker round trip. */
    private var pendingBackupText: String? = null

    fun prepareBackupExport(onReady: () -> Unit) {
        scope.launch {
            pendingBackupText = backupManager.export()
            onReady()
        }
    }

    fun writePendingBackup(uri: String?) {
        val text = pendingBackupText
        pendingBackupText = null
        if (uri == null || text == null) return
        scope.launch {
            runCatching { backupFiles.write(uri, text) }
                .onSuccess {
                    messages.showRes(R.string.ui_backup_exported_without_cookie_profiles)
                }
                .onFailure { error ->
                    messages.show(error.message ?: "Backup export failed.")
                }
        }
    }

    fun importBackupFrom(uri: String) {
        scope.launch {
            val text = runCatching { backupFiles.read(uri) }.getOrDefault("")
            if (text.isBlank()) {
                messages.showRes(R.string.ui_the_selected_backup_file_is_empty)
            } else {
                importBackup(text)
            }
        }
    }

    fun importBackup(text: String) {
        scope.launch {
            runCatching {
                backupManager.import(
                    text = text,
                    defaultTemplateName = platform.string(R.string.msg_custom_template),
                    defaultObservedSourceName =
                        platform.string(R.string.msg_observed_source_default),
                )
            }.onSuccess { result ->
                val restored =
                    platform.string(R.string.ui_backup_restored_cookie_profiles_were_not_include)
                val notes = buildList {
                    if (result.migratedSecrets) {
                        add(platform.string(R.string.msg_backup_secrets_moved))
                    }
                    if (result.adjustedSettings) {
                        add(platform.string(R.string.msg_backup_defaults_cleared))
                    }
                    if (result.skipped.isNotEmpty()) {
                        val joined = result.skipped.take(3).joinToString(", ")
                        val names = if (result.skipped.size > 3) {
                            platform.string(
                                R.string.msg_backup_skipped_more,
                                joined,
                                result.skipped.size - 3,
                            )
                        } else {
                            joined
                        }
                        add(
                            platform.string(
                                R.string.msg_backup_skipped_items,
                                result.skipped.size,
                                names,
                            ),
                        )
                    }
                }
                messages.show((listOf(restored) + notes).joinToString(" "))
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                messages.show(
                    Redaction.redact(
                        error.message ?: platform.string(R.string.msg_could_not_restore_backup),
                    ),
                )
            }
        }
    }

    private val _appUpdateState = MutableStateFlow(AppUpdateState())
    val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

    fun checkForAppUpdate(currentVersion: String) {
        if (_appUpdateState.value.busy) return
        _appUpdateState.update { it.copy(phase = "checking", errorKind = "") }
        scope.launch {
            runCatching {
                appUpdates.check(
                    currentVersion,
                    settingsRepository.current().appUpdateChannel,
                )
            }
                .onSuccess { info ->
                    _appUpdateState.value = if (info == null) {
                        AppUpdateState(phase = "latest")
                    } else {
                        AppUpdateState(phase = "available", info = info)
                    }
                }
                .onFailure { error ->
                    _appUpdateState.value = AppUpdateState(
                        phase = "error",
                        errorKind = (error as? UpdateException)?.kind?.name
                            ?: UpdateErrorKind.NETWORK.name,
                    )
                }
        }
    }

    /**
     * Downloads the update APK, or reuses an already-downloaded one.
     * [onInstallReady] and [onInstallPermissionNeeded] are UI intents.
     */
    fun downloadAppUpdate(
        canInstall: Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) {
        val state = _appUpdateState.value
        if (state.busy) return
        val info = state.info ?: return
        val existing = state.downloadedApkPath
            .takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { it.isFile }
        if (existing != null) {
            if (canInstall) onInstallReady(existing) else onInstallPermissionNeeded()
            return
        }
        _appUpdateState.update {
            it.copy(phase = "downloading", errorKind = "", progress = 0f)
        }
        scope.launch {
            runCatchingCancellable {
                appUpdates.download(info) { progress ->
                    _appUpdateState.update { it.copy(progress = progress) }
                }
            }.onSuccess { apk ->
                _appUpdateState.update {
                    it.copy(
                        phase = "ready",
                        progress = -1f,
                        downloadedApkPath = apk.absolutePath,
                    )
                }
                onInstallReady(apk)
            }.onFailure { error ->
                _appUpdateState.update {
                    it.copy(
                        phase = "error",
                        progress = -1f,
                        errorKind = (error as? UpdateException)?.kind?.name
                            ?: UpdateErrorKind.NETWORK.name,
                    )
                }
            }
        }
    }

    fun markAppUpdateInstallFailed() {
        _appUpdateState.update {
            it.copy(phase = "error", errorKind = UpdateErrorKind.PACKAGE.name)
        }
    }
}
