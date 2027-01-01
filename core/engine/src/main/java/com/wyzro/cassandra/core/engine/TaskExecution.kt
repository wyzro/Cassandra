package com.wyzro.cassandra.core.engine

import android.content.Context
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadGuard
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.LogLabel
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.sanitizedForSafeMode
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.withNumericRangesClamped
import com.wyzro.cassandra.core.model.withStableSitePreset
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.redactedMessage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Runs one claimed task to a terminal or scheduled state. */
internal interface TaskRunner {
    suspend fun run(taskId: String)
}

private const val MAX_RESUME_SCAN_FILES = 512

internal class DownloadAttemptState(var currentSpec: DownloadSpec) {
    var freshRetries = 0
    var engineUpdateRetried = false
    var musicMetadataRetried = false
    var potProviderRetried = false
    var potProviderDisabled = false
    var mediaBytesSeen = false
    var rollbackRetried = false

    // Stages recorded on the stored spec from earlier attempts of
    // this task, so the fallback bound holds across restarts and
    // automatic retries instead of resetting per attempt.
    val fallbackStages: MutableSet<ProviderFallbackPolicy.Stage> =
        ProviderFallbackPolicy.recordedStages(currentSpec).toMutableSet()

    // In-memory provider-fallback variant, rebuilt from the recorded
    // stages; the variant options are never persisted over the
    // stored specification, only the stage names are.
    var fallbackSpec: DownloadSpec? = if (fallbackStages.isEmpty()) {
        null
    } else {
        ProviderFallbackPolicy.Stage.entries
            .filter { it in fallbackStages }
            .fold(currentSpec) { spec, stage ->
                ProviderFallbackPolicy.applyStage(spec, stage)
            }
    }
}

/**
 * Task execution: claim, metadata refresh, the retry state machine,
 * publishing with rollback, failure handling, and task logs. Pause/cancel
 * settling is delegated to [controls]; queue signals go through [queue].
 */
internal class TaskExecution(
    private val appContext: Context,
    private val database: CassandraDatabase,
    private val registry: TaskRuntimeRegistry,
    private val stateStore: TaskStateStore,
    private val scope: CoroutineScope,
    private val cookieVault: CookieVault,
    private val storagePublisher: StoragePublisher,
    private val engine: YtDlpEngine,
    private val notifications: DownloadNotifier,
    private val json: Json,
    private val localThumbnails: LocalThumbnailStore,
    private val lyricsFetcher: LyricsFetcher,
    private val queue: QueueOwnership,
    private val controls: TaskControlOperations,
    private val currentSettings: suspend () -> AppSettings,
    private val updateSettings: suspend ((AppSettings) -> AppSettings) -> Unit,
    private val recordBackgroundError: (String?) -> Unit,
) : TaskRunner {
    private val publisher = TaskPublisher(storagePublisher, database.downloadArchive())
    private val postProcessor = DownloadPostProcessor(appContext, lyricsFetcher) { id, level, message, incognito ->
        log(id, level, message, incognito)
    }

    // While the foreground service is alive it owns the active
    // notification; progress writes then skip their own rebuild.
    @Volatile
    private var notificationOwnerActive = false

    fun setNotificationOwnerActive(active: Boolean) {
        notificationOwnerActive = active
    }

    override suspend fun run(taskId: String) {
        val initialTask = database.downloadTasks().getById(taskId) ?: return
        if (initialTask.status != TaskStatus.QUEUED.name) return
        val decodedSpec = runCatching { json.decodeFromString<DownloadSpec>(initialTask.specJson) }
            .getOrElse { error ->
                if (error is CancellationException) throw error
                failTask(initialTask, ErrorClassifier.classifyLocal(error))
                return
            }
        if (!DownloadGuard.isDownloadableUrl(decodedSpec.url)) {
            // A stored specification without a usable link can never
            // succeed; fail deterministically instead of burning
            // engine attempts.
            failTask(
                initialTask,
                ErrorClassifier.classifyLocal(
                    IllegalArgumentException("Stored download has no usable link."),
                ),
            )
            return
        }
        val settings = currentSettings()
        val decodedWithIncognito =
            decodedSpec.copy(incognito = initialTask.incognito || decodedSpec.incognito)
        val spec = if (settings.safeMode) {
            decodedWithIncognito.copy(
                options = decodedWithIncognito.options
                    .sanitizedForSafeMode()
                    .withStableSitePreset(decodedWithIncognito.url),
            )
        } else {
            decodedWithIncognito
        }.let { resolved ->
            // A task stored by an older build may carry numeric
            // options outside today's form ranges. Clamp them for
            // this run instead of refusing the stored download; the
            // stored specification itself is left unchanged.
            resolved.copy(
                options = resolved.options.withNumericRangesClamped(),
            )
        }
        val attempt = initialTask.attemptCount + 1
        val processId = "$taskId-$attempt-${System.currentTimeMillis()}"
        val tempDirectory = storagePublisher.taskDirectory(taskId)
        var cookieFile: File? = null
        var cookieProfileId: String? = null

        // Claim the task atomically; a pause/cancel that landed first wins
        // and this job exits without touching the row.
        val claimed = stateStore.updateIfStatus(taskId, setOf(TaskStatus.QUEUED)) {
            it.copy(
                status = TaskStatus.RUNNING.name,
                phase = DownloadPhase.DOWNLOADING.name,
                attemptCount = attempt,
                processId = processId,
                tempDirectory = tempDirectory.absolutePath,
                startedAtMillis = System.currentTimeMillis(),
                errorKind = ErrorKind.NONE.name,
                errorMessage = "",
            )
        } ?: return
        try {
            try {
                ensureEngineFresh(taskId, settings, spec.incognito)
            } catch (error: CancellationException) {
                throw error
            } catch (error: EngineCanceledException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                log(
                    taskId,
                    "warning",
                    "Download engine update check failed: ${error.redactedMessage()}",
                    spec.incognito,
                )
            }
            if (registry.desiredTerminalStatus[taskId] != null) {
                // Paused or canceled while the engine update was running.
                controls.finishDesired(taskId)
                return
            }
            log(taskId, "info", "Download started.", spec.incognito)
            log(taskId, "info", "Probe stage: checking metadata before download.", spec.incognito)

            cookieProfileId = if (settings.safeMode) {
                null
            } else {
                cookieVault.resolveProfileId(spec.options.cookieProfileId, spec.url)
            }
            if (cookieProfileId != null) {
                cookieFile = cookieVault.materialize(cookieProfileId, taskId)
            }
            val effectiveSpec = refreshMissingMetadata(
                taskId = taskId,
                spec = spec,
                processId = processId,
                cookieFile = cookieFile,
                settings = settings,
            )
            val outputTemplate = storagePublisher.outputTemplate(
                taskId,
                effectiveSpec.options.filenameTemplate,
            )
            if (registry.desiredTerminalStatus[taskId] != null) {
                // Pause/cancel landed while metadata was refreshed.
                controls.finishDesired(taskId)
                return
            }
            val music = postProcessor.prepareMusic(taskId, effectiveSpec, tempDirectory)
            if (registry.desiredTerminalStatus[taskId] != null) {
                // Pause/cancel landed during music preparation, which
                // runs no engine process the controls could destroy.
                controls.finishDesired(taskId)
                return
            }
            cleanResumeState(taskId, tempDirectory, spec.incognito)
            val (result, currentSpec) = downloadWithRetries(
                taskId = taskId,
                spec = effectiveSpec,
                processId = processId,
                outputTemplate = outputTemplate,
                cookieFile = cookieFile,
                settings = settings,
                lyrics = music.lyrics,
            )
            if (registry.desiredTerminalStatus[taskId] != null) {
                // Pause/cancel landed as the download finished; do not
                // start post-processing the user just asked to stop.
                controls.finishDesired(taskId)
                return
            }
            postProcessor.applyMusicFiles(taskId, currentSpec, result, music)
            postProcessor.applyBurnSubtitles(taskId, currentSpec, result)
            if (registry.desiredTerminalStatus[taskId] != null) {
                // Pause/cancel landed after the download finished but
                // before publishing; honor it and keep partial files for
                // pause, delete them for cancel when requested.
                controls.finishDesired(taskId)
                return
            }
            val published = publishResult(taskId, currentSpec, result, settings)
            if (!published) {
                controls.finishDesired(taskId)
            }
        } catch (error: EngineCanceledException) {
            controls.handleEngineCanceled(taskId, spec.incognito)
        } catch (error: CancellationException) {
            // Owner/timeout cancellation: state is settled by the caller
            // that canceled and joins this job, never recorded as failure.
            throw error
        } catch (error: Exception) {
            // Programming errors are recorded as deterministic failures
            // with their type in the log, never masked as network errors
            // and never auto-retried (see handleFailure).
            handleFailure(taskId, claimed, spec, settings, attempt, cookieProfileId, error)
        } finally {
            withContext(NonCancellable) {
                try {
                    if (cookieProfileId != null && cookieFile != null) {
                        cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
                    } else {
                        cookieFile?.delete()
                    }
                } catch (error: Exception) {
                    log(
                        taskId,
                        "warning",
                        "Cookie cleanup failed: ${error.redactedMessage()}",
                        spec.incognito,
                    )
                }
            }
            registry.activeProcessIds.remove(taskId)
            registry.desiredTerminalStatus.remove(taskId)
        }
    }

    /**
     * Tasks enqueued from a bare link carry only a host name. When the
     * title, thumbnail, or source is missing, analyze once before the
     * download so the queue and history show the real media. Failure
     * keeps the original specification and never blocks the download.
     */
    private suspend fun refreshMissingMetadata(
        taskId: String,
        spec: DownloadSpec,
        processId: String,
        cookieFile: File?,
        settings: AppSettings,
    ): DownloadSpec {
        if (spec.incognito) return spec
        val metadataMissing = MediaTitles.isPlaceholder(spec.title, spec.url) ||
            spec.thumbnailUrl.isBlank() ||
            spec.extractor.isBlank() ||
            spec.mediaId.isBlank()
        if (!metadataMissing) return spec
        val probeLogLines = mutableListOf<String>()
        val fresh = try {
            registry.withActiveProcess(taskId, "$processId-metadata") {
                engine.probe(
                    url = spec.url,
                    flatPlaylist = false,
                    options = spec.options,
                    cookieFile = cookieFile,
                    processId = "$processId-metadata",
                    potProvider = engine.potProviderInjection(
                        settings = settings,
                        url = spec.url,
                        extractor = spec.extractor,
                        options = spec.options,
                        incognito = spec.incognito,
                    ),
                    onLog = { line ->
                        probeLogLines += line
                    },
                    // Best-effort metadata only; never delay the
                    // download itself for a full probe deadline.
                    timeoutMillis = 45_000,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: EngineCanceledException) {
            throw error
        } catch (_: Exception) {
            logBatch(taskId, "engine", probeLogLines, spec.incognito)
            return spec
        }
        logBatch(taskId, "engine", probeLogLines, spec.incognito)
        val refreshed = spec.copy(
            title = MediaTitles.resolve(
                spec.title,
                spec.url,
                fresh.title,
                MediaTitles.fromDescription(fresh.description),
            ),
            thumbnailUrl = fresh.thumbnailUrl.ifBlank { spec.thumbnailUrl },
            extractor = fresh.extractor.ifBlank { spec.extractor },
            mediaId = fresh.id.ifBlank { spec.mediaId },
            uploader = fresh.uploader.ifBlank { fresh.channel }.ifBlank { spec.uploader },
            durationSeconds = fresh.durationSeconds.takeIf { it > 0 }
                ?: spec.durationSeconds,
        )
        if (refreshed == spec) return spec
        stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
        ) {
            it.copy(
                specJson = json.encodeToString(refreshed),
                title = refreshed.title,
                thumbnailUrl = refreshed.thumbnailUrl,
                extractor = refreshed.extractor,
                mediaId = refreshed.mediaId,
            )
        }
        return refreshed
    }

    private suspend fun downloadWithRetries(
        taskId: String,
        spec: DownloadSpec,
        processId: String,
        outputTemplate: String,
        cookieFile: File?,
        settings: AppSettings,
        lyrics: LyricsResult? = null,
    ): Pair<EngineResult, DownloadSpec> {
        val attempt = DownloadAttemptState(spec)
        var lastNotificationWrite = 0L
        val reporter = TaskProgressReporter(
            applyProgress = { progress ->
                val updated = stateStore.updateProgress(
                    taskId = taskId,
                    phase = progress.phase.name,
                    progressPercent = progress.percent,
                    downloadedBytes = progress.downloadedBytes,
                    totalBytes = progress.totalBytes,
                    speedBytesPerSecond = progress.speedBytesPerSecond,
                    etaSeconds = progress.etaSeconds,
                )
                val now = System.currentTimeMillis()
                if (updated && !notificationOwnerActive &&
                    now - lastNotificationWrite >= 1000 &&
                    settings.notificationsEnabled
                ) {
                    lastNotificationWrite = now
                    val generation = notifications.activeGeneration()
                    notifications.showActive(
                        database.downloadTasks().getNotificationState(),
                        generation,
                    )
                }
            },
            onError = { error ->
                recordBackgroundError(error.redactedMessage())
            },
            applyLogs = { lines ->
                logBatch(
                    taskId,
                    "engine",
                    lines.filter { !it.startsWith(CommandBuilder.PROGRESS_PREFIX) },
                    spec.incognito,
                )
            },
        )
        // Writers are supervised so a progress/log write failure cannot
        // cancel the download itself. A manually created SupervisorJob
        // scope must not be used here: it never completes on its own and
        // would hang the enclosing scope after a successful download.
        return supervisorScope {
            reporter.start(this)
            try {
                while (true) {
                    val attemptProcessId = when {
                        attempt.fallbackStages.isNotEmpty() ->
                            "$processId-fallback${attempt.fallbackStages.size}"
                        attempt.musicMetadataRetried -> "$processId-musicless"
                        attempt.freshRetries > 0 -> "$processId-fresh${attempt.freshRetries}"
                        attempt.engineUpdateRetried -> "$processId-engine"
                        attempt.potProviderRetried -> "$processId-potless"
                        else -> processId
                    }
                    val attemptSpec = attempt.fallbackSpec ?: attempt.currentSpec
                    // Resolved per attempt from the current settings,
                    // never from the stored specification, so toggling
                    // the provider affects queued tasks when they run.
                    val attemptSettings = try {
                        currentSettings()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        settings
                    }
                    val potProvider = if (attempt.potProviderDisabled) {
                        null
                    } else {
                        engine.potProviderInjection(
                            settings = attemptSettings,
                            url = attemptSpec.url,
                            extractor = attemptSpec.extractor,
                            options = attemptSpec.options,
                            incognito = attemptSpec.incognito ||
                                attemptSettings.incognito,
                        )
                    }
                    val rolledBackVersionBefore = engine.rolledBackEngineVersion()
                    try {
                        val result = registry.withActiveProcess(taskId, attemptProcessId) {
                            engine.download(
                                spec = attemptSpec,
                                processId = attemptProcessId,
                                context = CommandContext(
                                    outputTemplate = outputTemplate,
                                    cookieFile = cookieFile,
                                    potProvider = potProvider,
                                    lyrics = if (attempt.musicMetadataRetried) null else lyrics,
                                    includeMusicMetadata = !attempt.musicMetadataRetried,
                                ),
                                onProgress = { progress ->
                                    if (progress.downloadedBytes > 0) {
                                        attempt.mediaBytesSeen = true
                                    }
                                    reporter.onProgress(progress)
                                },
                                onLog = reporter::onLog,
                            )
                        }
                        return@supervisorScope result to (attempt.fallbackSpec ?: attempt.currentSpec)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: EngineCanceledException) {
                        throw error
                    } catch (error: Exception) {
                        if (error.isProgrammingError()) throw error
                        val classified = when (error) {
                            is EngineExecutionException ->
                                ErrorClassifier.classify(error.output, error.exitCode)
                            else -> ErrorClassifier.classifyLocal(error)
                        }
                        val musicEntries = CommandBuilder.musicMetadataEntries(
                            attempt.currentSpec.options,
                            lyrics,
                        )
                        val outputText = (error as? EngineExecutionException)
                            ?.output.orEmpty()
                        if (!attempt.musicMetadataRetried && musicEntries.isNotEmpty() &&
                            registry.desiredTerminalStatus[taskId] == null &&
                            (classified.kind == ErrorKind.POST_PROCESSING ||
                                "[Metadata]" in outputText ||
                                "Adding metadata" in outputText)
                        ) {
                            attempt.musicMetadataRetried = true
                            log(
                                taskId,
                                "warning",
                                "Embedding music metadata failed. " +
                                    "Retrying once without it.",
                                spec.incognito,
                            )
                            continue
                        }
                        if (DownloadRetryPolicy.shouldRetryWithoutPotProvider(
                                usedPotProvider = potProvider != null,
                                alreadyRetried = attempt.potProviderRetried,
                                mediaBytesSeen = attempt.mediaBytesSeen,
                                stopRequested = registry.desiredTerminalStatus[taskId] != null,
                                classified = classified,
                                output = (error as? EngineExecutionException)
                                    ?.output.orEmpty(),
                            )
                        ) {
                            attempt.potProviderRetried = true
                            attempt.potProviderDisabled = true
                            log(
                                taskId,
                                "warning",
                                "PO token provider failed. " +
                                    "Retrying once without it.",
                                spec.incognito,
                            )
                            continue
                        }
                        when (
                            val decision = DownloadRetryPolicy.decide(
                                classified = classified,
                                freshRetries = attempt.freshRetries,
                                engineUpdateRetried = attempt.engineUpdateRetried,
                                stopRequested = registry.desiredTerminalStatus[taskId] != null,
                            )
                        ) {
                            DownloadRetryPolicy.Decision.EngineUpdate -> {
                                attempt.engineUpdateRetried = true
                                if (queue.activeCount() > 1) throw error
                                log(
                                    taskId,
                                    "warning",
                                    "Updating the download engine and retrying once.",
                                    spec.incognito,
                                )
                                val freshness = engine.ensureFresh(
                                    settings.updateChannel,
                                    force = true,
                                )
                                persistEngineVersion(freshness)
                                if (!freshness.canRetryAfterEngineUpdate) {
                                    log(taskId, "error", freshness.message, spec.incognito)
                                    throw error
                                }
                                log(taskId, "info", freshness.message, spec.incognito)
                            }
                            is DownloadRetryPolicy.Decision.Fresh -> {
                                attempt.freshRetries = decision.retryNumber
                                log(
                                    taskId,
                                    "warning",
                                    if (decision.finalRetry) {
                                        "Media URL rejected. Re-analyzing and trying a compatible format " +
                                            "(attempt ${attempt.freshRetries} of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                                    } else {
                                        "Media URL rejected. Re-analyzing for fresh formats " +
                                            "(attempt ${attempt.freshRetries} of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                                    },
                                    spec.incognito,
                                )
                                val retryProbeLines = mutableListOf<String>()
                                val probeProcessId = "$processId-probe${attempt.freshRetries}"
                                val fresh = registry.withActiveProcess(taskId, probeProcessId) {
                                    engine.probe(
                                        url = attempt.currentSpec.url,
                                        flatPlaylist = false,
                                        options = attempt.currentSpec.options,
                                        cookieFile = cookieFile,
                                        processId = probeProcessId,
                                        potProvider = potProvider,
                                        onLog = { line -> retryProbeLines += line },
                                    )
                                }
                                logBatch(
                                    taskId,
                                    "engine",
                                    retryProbeLines,
                                    attempt.currentSpec.incognito,
                                )
                                attempt.currentSpec = DownloadRetryPolicy.refreshedSpec(
                                    current = attempt.currentSpec,
                                    fresh = fresh,
                                )
                                // Keep the fallback variant in sync
                                // with the refreshed identity instead
                                // of running the stale variant.
                                if (attempt.fallbackStages.isNotEmpty()) {
                                    attempt.fallbackSpec =
                                        ProviderFallbackPolicy.Stage.entries
                                            .filter {
                                                it in attempt.fallbackStages
                                            }
                                            .fold(attempt.currentSpec) {
                                                    spec, stage ->
                                                ProviderFallbackPolicy
                                                    .applyStage(spec, stage)
                                            }
                                }
                                val refreshed = attempt.currentSpec.scrubbedForIncognito()
                                stateStore.updateIfStatus(
                                    taskId,
                                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
                                ) {
                                    it.withIncognitoScrub(
                                        json.encodeToString(refreshed),
                                        terminal = false,
                                    ).copy(
                                        title = if (refreshed.incognito) {
                                            ""
                                        } else {
                                            refreshed.title.ifBlank { it.title }
                                        },
                                        thumbnailUrl = if (refreshed.incognito) {
                                            ""
                                        } else {
                                            refreshed.thumbnailUrl.ifBlank { it.thumbnailUrl }
                                        },
                                    )
                                }
                            }
                            DownloadRetryPolicy.Decision.Fail -> {
                                // Bounded provider fallback: one alternate
                                // player client, then one compatible
                                // format, each at most once per task and
                                // only before media bytes arrive. The
                                // variant stays in memory; the stored
                                // specification is unchanged.
                                val fallback = ProviderFallbackPolicy.next(
                                    spec = attempt.fallbackSpec
                                        ?: attempt.currentSpec,
                                    classified = classified,
                                    usedStages = attempt.fallbackStages,
                                    mediaBytesSeen = attempt.mediaBytesSeen,
                                    stopRequested =
                                        registry.desiredTerminalStatus[taskId] != null,
                                )
                                if (fallback != null) {
                                    attempt.fallbackStages += fallback.stage
                                    attempt.fallbackSpec = fallback.spec
                                    // Record stage names on the stored
                                    // spec so a restart or automatic
                                    // retry cannot spend them again.
                                    val stageNames = attempt.fallbackStages
                                        .map { it.name }
                                    stateStore.updateIfStatus(
                                        taskId,
                                        setOf(
                                            TaskStatus.RUNNING,
                                            TaskStatus.PROBING,
                                        ),
                                    ) { row ->
                                        val stored = runCatching {
                                            json.decodeFromString<DownloadSpec>(
                                                row.specJson,
                                            )
                                        }.getOrNull()
                                        if (stored == null) {
                                            row
                                        } else {
                                            row.withIncognitoScrub(
                                                json.encodeToString(
                                                    stored.copy(
                                                        fallbackStages =
                                                            stageNames,
                                                    ).scrubbedForIncognito(),
                                                ),
                                                terminal = false,
                                            )
                                        }
                                    }
                                    log(
                                        taskId,
                                        "warning",
                                        when (fallback.stage) {
                                            ProviderFallbackPolicy.Stage.CLIENT ->
                                                "Extraction was rejected. " +
                                                    "Trying an alternate player client once."
                                            ProviderFallbackPolicy.Stage.FORMAT ->
                                                "The selected format is unavailable. " +
                                                    "Trying a compatible format once."
                                        },
                                        spec.incognito,
                                    )
                                    continue
                                }
                                // The engine rolled a just-updated
                                // version back during this attempt;
                                // retry once on the bundled version
                                // instead of failing the task.
                                if (!DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                                        rolledBackVersionBefore = rolledBackVersionBefore,
                                        rolledBackVersionAfter = engine.rolledBackEngineVersion(),
                                        alreadyRetried = attempt.rollbackRetried,
                                        stopRequested = registry.desiredTerminalStatus[taskId] != null,
                                    )
                                ) {
                                    throw error
                                }
                                attempt.rollbackRetried = true
                                log(
                                    taskId,
                                    "warning",
                                    "Download engine ${engine.rolledBackEngineVersion()} " +
                                        "failed after updating and was rolled back. " +
                                        "Retrying once with the bundled engine.",
                                    spec.incognito,
                                )
                            }
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException("Download loop ended without a result.")
            } finally {
                withContext(NonCancellable) { reporter.closeAndJoin() }
            }
        }
    }

    private suspend fun publishResult(
        taskId: String,
        currentSpec: DownloadSpec,
        result: EngineResult,
        settings: AppSettings,
    ): Boolean {
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING, TaskStatus.PROBING)) {
            it.copy(
                phase = DownloadPhase.PUBLISHING.name,
                progressPercent = 100f,
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        // Capture a local frame/cover from the finished file before
        // publishing deletes the task directory. Remote social
        // thumbnail addresses expire; the local copy keeps queue,
        // history, and detail recognizable. Incognito tasks store no
        // image, matching their scrubbed title and thumbnail.
        val capturedThumbnail = if (currentSpec.incognito) {
            ""
        } else {
            withContext(Dispatchers.IO) {
                primaryMediaFile(
                    storagePublisher.taskDirectory(taskId),
                    result.outputPaths,
                )?.let { localThumbnails.capture(taskId, it) }.orEmpty()
            }
        }
        val publishedFiles = try {
            publisher.publish(taskId, currentSpec, result)
        } catch (error: Exception) {
            localThumbnails.delete(taskId)
            throw error
        }
        val primary = publishedFiles.first()
        val localThumbnailPath = capturedThumbnail.ifBlank {
            if (currentSpec.incognito) {
                ""
            } else {
                withContext(Dispatchers.IO) {
                    localThumbnails.capture(taskId, primary.uri)
                }
            }
        }
        // A published file always names the task: probe failures and
        // title-less social metadata fall back to the output file
        // name instead of leaving an untitled history entry.
        val resolvedTitle = if (currentSpec.incognito) {
            ""
        } else {
            MediaTitles.resolve(
                currentSpec.title,
                currentSpec.url,
                MediaTitles.fromOutputName(primary.name),
            )
        }
        val completedSpec = currentSpec.copy(title = resolvedTitle)
        if (registry.desiredTerminalStatus[taskId] == TaskStatus.PAUSED) {
            // Pause landed during the copy. Unlike cancel, pause wrote
            // no intermediate status, so it cannot win the commit race
            // below on its own: roll the published copies back and keep
            // the task-directory files for resume.
            withContext(NonCancellable) {
                rollbackPublishedQuietly(taskId, publishedFiles)
            }
            localThumbnails.delete(taskId)
            return false
        }
        val now = System.currentTimeMillis()
        val completed = stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
        ) {
            controls.terminalScrubbed(
                it.copy(
                    status = TaskStatus.COMPLETED.name,
                    phase = DownloadPhase.COMPLETED.name,
                    progressPercent = 100f,
                    downloadedBytes = primary.sizeBytes,
                    totalBytes = primary.sizeBytes,
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    processId = "",
                    outputUri = primary.uri.toString(),
                    publishedUris = publishedFiles.joinToString("\n") {
                        it.uri.toString()
                    },
                    outputName = primary.name,
                    outputMimeType = primary.mimeType,
                    outputSizeBytes = primary.sizeBytes,
                    sidecarBytes = publishedFiles.drop(1)
                        .sumOf { it.sizeBytes },
                    partialBytes = 0,
                    outputMissing = false,
                    outputVerifiedAtMillis = now,
                    completedAtMillis = now,
                    title = if (it.incognito) "" else resolvedTitle,
                    localThumbnailPath = if (it.incognito) {
                        ""
                    } else {
                        localThumbnailPath
                    },
                    specJson = if (it.incognito) {
                        it.specJson
                    } else {
                        json.encodeToString(completedSpec)
                    },
                ),
            )
        } ?: run {
            // Cancel and remove-with-delete roll published files back
            // so no destination is left without a task row pointing at
            // it. Other lost commits keep them for adoption.
            val desired = registry.desiredTerminalStatus[taskId]
            val currentStatus = database.downloadTasks().getById(taskId)?.status
            val rollBack = taskId !in registry.keepPublishedOnRemove &&
                (desired == TaskStatus.CANCELED ||
                    currentStatus == TaskStatus.CANCELING.name ||
                    currentStatus == null)
            if (rollBack) {
                withContext(NonCancellable) {
                    rollbackPublishedQuietly(taskId, publishedFiles)
                }
                localThumbnails.delete(taskId)
            }
            return false
        }
        // COMPLETED above is the commit point. Everything below is
        // best-effort: a failure here must not flip the task back to
        // FAILED or trigger a re-publish on retry.
        runCatchingCancellablePostCommit {
            publisher.recordAndCleanUp(taskId, completedSpec, now)
        }
        runCatchingCancellablePostCommit {
            log(
                taskId,
                "info",
                "Saved ${primary.name} (${primary.sizeBytes} bytes).",
                currentSpec.incognito,
            )
        }
        if (settings.notificationsEnabled) {
            runCatchingCancellablePostCommit {
                notifications.showCompleted(completed)
            }
        }
        return true
    }

    /**
     * Runs a post-commit step, swallowing ordinary failures (already
     * committed state stands) while still propagating cancellation and
     * programming errors.
     */
    private suspend fun runCatchingCancellablePostCommit(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.isProgrammingError()) throw error
        }
    }

    private suspend fun handleFailure(
        taskId: String,
        claimed: DownloadTaskEntity,
        spec: DownloadSpec,
        settings: AppSettings,
        attempt: Int,
        cookieProfileId: String?,
        error: Throwable,
    ) {
        if (registry.desiredTerminalStatus[taskId] != null) {
            controls.finishDesired(taskId)
            return
        }
        val engineStuck = error is EngineExecutionException &&
            "update is stuck" in error.output.lowercase()
        if (engineStuck) {
            // The engine update thread is hung; every later task would
            // fail the same way. Hold this task INTERRUPTED (resumable
            // after restart) instead of burning it as FAILED.
            val stuckMessage =
                "The download engine update is stuck. " +
                    "Restart Cassandra, then resume this download."
            stateStore.updateIfStatus(
                taskId,
                setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
            ) {
                it.copy(
                    status = TaskStatus.INTERRUPTED.name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    errorKind = ErrorKind.UNKNOWN.name,
                    errorMessage = stuckMessage,
                )
            }
            log(taskId, "warning", stuckMessage, spec.incognito)
            return
        }
        val freshSettings = try {
            currentSettings()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            settings
        }
        val classified = when {
            error.isProgrammingError() -> ClassifiedError(
                kind = ErrorKind.UNKNOWN,
                message = "The download failed. Open the task log for details.",
                technicalDetail = error.redactedMessage(2000),
            )
            error is EngineExecutionException ->
                ErrorClassifier.classify(error.output, error.exitCode)
            else -> ErrorClassifier.classifyLocal(error)
        }
        val cookieFailure = classified.kind == ErrorKind.AUTH_REQUIRED ||
            classified.kind == ErrorKind.COOKIE_INVALID
        if (classified.kind == ErrorKind.COOKIE_INVALID &&
            cookieProfileId != null
        ) {
            // Best-effort bookkeeping: a storage failure here must not
            // abort failure handling and leave the task stuck running.
            runCatchingCancellablePostCommit {
                cookieVault.markStatus(cookieProfileId, "needs-login")
            }
        }
        val effectiveClassified = if (cookieFailure) {
            classified.copy(
                message = when {
                    freshSettings.safeMode ->
                        "This media requires an account session, but Safe " +
                            "mode ignores cookie profiles. Turn off Safe " +
                            "mode to use one."
                    cookieProfileId != null ->
                        "Your saved cookie profile could not access this " +
                            "media. Test or refresh that profile, or check " +
                            "that the account can open it, then retry."
                    else ->
                        "This media requires an account session. Add a " +
                            "cookie profile for this site and retry."
                },
            )
        } else {
            classified
        }
        val shouldRetry = DownloadRetryPolicy.shouldAutoRetry(
            classified = effectiveClassified,
            attempt = attempt,
            autoRetryEnabled = freshSettings.autoRetry,
            maxAutoRetries = freshSettings.maxAutoRetries,
            stopRequested = registry.desiredTerminalStatus[taskId] != null,
        )
        if (shouldRetry) {
            val delayMillis = DownloadRetryPolicy.autoRetryDelayMillis(attempt, effectiveClassified.kind)
            val scheduled = stateStore.updateIfStatus(
                taskId,
                setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
            ) {
                it.copy(
                    status = TaskStatus.SCHEDULED.name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    errorKind = effectiveClassified.kind.name,
                    errorMessage = effectiveClassified.message,
                    scheduledAtMillis = System.currentTimeMillis() + delayMillis,
                )
            }
            if (scheduled != null) {
                log(
                    taskId,
                    "warning",
                    "${effectiveClassified.message} Automatic retry scheduled.",
                    spec.incognito,
                )
                // Persistent wakeup first: process death must not lose
                // the retry. The in-process delay below is a fast path.
                queue.refreshQueueWakeup()
                lateinit var retryJob: Job
                retryJob = scope.launch {
                    delay(delayMillis)
                    registry.retryJobs.remove(taskId, retryJob)
                    database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
                    queue.startService()
                }
                registry.retryJobs[taskId]?.cancel()
                registry.retryJobs[taskId] = retryJob
            }
            return
        }
        val latest = database.downloadTasks().getById(taskId) ?: claimed
        val latestStatus = TaskTransitions.parse(latest.status)
        if (latestStatus != null && latestStatus in TaskTransitions.terminal) {
            // Failure after the completed commit point (archive, log, or
            // notification) must not overwrite the terminal state.
            log(
                taskId,
                "warning",
                "Post-download step failed: ${error.redactedMessage()}",
                spec.incognito,
            )
            return
        }
        if (failTask(latest, effectiveClassified) && freshSettings.notificationsEnabled) {
            database.downloadTasks().getById(taskId)?.let(notifications::showFailed)
        }
    }

    /**
     * Removes provably useless resume state (empty partial or empty
     * resume-state files) before a download starts or resumes.
     * Non-empty partials are always kept for the engine to resume.
     */
    private suspend fun cleanResumeState(
        taskId: String,
        tempDirectory: File,
        incognito: Boolean,
    ) {
        val removed = withContext(Dispatchers.IO) {
            tempDirectory.walkTopDown()
                .take(MAX_RESUME_SCAN_FILES)
                ?.count { file ->
                    file.isFile &&
                        ResumeIntegrity.actionFor(file.name, file.length()) ==
                        ResumeIntegrity.Action.DELETE &&
                        file.delete()
                } ?: 0
        }
        if (removed > 0) {
            log(
                taskId,
                "warning",
                "Removed $removed empty partial file(s) before resuming.",
                incognito,
            )
        }
    }

    private suspend fun ensureEngineFresh(
        taskId: String,
        settings: AppSettings,
        incognito: Boolean,
    ) {
        val version = engine.version()
        if (!YtDlpEngine.isStale(version)) return
        if (!settings.autoCheckEngineUpdates && !settings.autoUpdateEngine) {
            log(
                taskId,
                "warning",
                "Download engine is outdated ($version) and automatic engine updates are off. " +
                    "Update it in Settings if downloads fail.",
                incognito,
            )
            return
        }
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING)) {
            it.copy(phase = DownloadPhase.PROBING.name)
        }
        log(taskId, "info", "Updating download engine ($version) before downloading.", incognito)
        val freshness = engine.ensureFresh(settings.updateChannel)
        persistEngineVersion(freshness)
        log(
            taskId,
            if (freshness.status == EngineFreshnessStatus.FAILED) "warning" else "info",
            freshness.message,
            incognito,
        )
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING)) {
            it.copy(phase = DownloadPhase.DOWNLOADING.name)
        }
    }

    private suspend fun persistEngineVersion(freshness: EngineFreshnessResult) {
        updateSettings {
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
    }

    private suspend fun rollbackPublishedQuietly(
        taskId: String,
        published: List<com.wyzro.cassandra.core.storage.PublishedFile>,
    ): Boolean = try {
        publisher.rollback(taskId, published)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        recordBackgroundError(error.redactedMessage())
        false
    }

    private suspend fun failTask(
        task: DownloadTaskEntity,
        classified: ClassifiedError,
    ): Boolean {
        val updated = stateStore.updateIfStatus(
            task.id,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.QUEUED),
        ) {
            controls.terminalScrubbed(
                it.copy(
                    status = TaskStatus.FAILED.name,
                    phase = DownloadPhase.FAILED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    errorKind = classified.kind.name,
                    errorMessage = classified.message,
                    completedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        if (updated != null && classified.technicalDetail.isNotBlank()) {
            log(task.id, "error", classified.technicalDetail, task.incognito)
        }
        return updated != null
    }

    private suspend fun log(taskId: String, level: String, message: String, incognito: Boolean) {
        logBatch(taskId, level, listOf(message), incognito)
    }

    private suspend fun logBatch(
        taskId: String,
        level: String,
        messages: List<String>,
        incognito: Boolean,
    ) {
        if (incognito) return
        val now = System.currentTimeMillis()
        val logs = messages.mapNotNull { message ->
            val clean = Redaction.redact(message.trim()).take(4000)
            if (clean.isBlank() || LogLabel.isVerboseNoise(clean)) {
                null
            } else {
                TaskLogEntity(
                    taskId = taskId,
                    level = if (level == "engine") {
                        LogLabel.classifyEngineLine(clean).encode()
                    } else {
                        LogLabel.classifyAppLine(clean, level).encode()
                    },
                    message = clean,
                    createdAtMillis = now,
                )
            }
        }
        if (logs.isEmpty()) return
        stateStore.insertLogsIfTaskExists(logs, TaskProgressReporter.LOG_CAP_PER_TASK)
    }
}
