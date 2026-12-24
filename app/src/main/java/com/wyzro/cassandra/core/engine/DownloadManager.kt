package com.wyzro.cassandra.core.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.security.withoutSecrets
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.notification.NotificationHelper
import com.wyzro.cassandra.service.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

class DownloadManager(
    context: Context,
    private val database: CassandraDatabase,
    private val settingsStore: SettingsStore,
    private val cookieVault: CookieVault,
    private val storagePublisher: StoragePublisher,
    private val engine: YtDlpEngine,
    private val notifications: NotificationHelper,
    private val json: Json,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val desiredTerminalStatus = ConcurrentHashMap<String, TaskStatus>()
    private val queueMutex = kotlinx.coroutines.sync.Mutex()

    fun enqueue(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        startService: Boolean = true,
    ) {
        scope.launch {
            enqueueNow(specs, scheduledAtMillis, wifiOnly, chargingOnly)
            if (startService && scheduledAtMillis <= System.currentTimeMillis()) {
                startService()
            }
        }
    }

    suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
    ): List<String> {
        specs.forEach { spec ->
            Arguments.validateOptions(spec.options)?.let {
                throw IllegalArgumentException(it)
            }
        }
        val settings = settingsStore.current()
        val now = System.currentTimeMillis()
        var sortOrder = database.downloadTasks().maxSortOrder()
        val ids = mutableListOf<String>()
        val entities = mutableListOf<DownloadTaskEntity>()
        specs.forEach { originalSpec ->
            val spec = originalSpec.copy(
                destinationUri = when {
                    originalSpec.destinationUri.isBlank() -> settings.destinationFor(originalSpec.options.mode)
                    originalSpec.destinationUri == settings.destinationUri -> settings.destinationFor(originalSpec.options.mode)
                    else -> originalSpec.destinationUri
                },
                incognito = originalSpec.incognito || settings.incognito,
            )
            if (!spec.incognito && spec.options.downloadArchive &&
                spec.extractor.isNotBlank() && spec.mediaId.isNotBlank()
            ) {
                if (database.downloadArchive().contains(spec.extractor, spec.mediaId)) {
                    return@forEach
                }
            }
            val persistedSpec = spec.scrubbedForIncognito()
            val specJson = json.encodeToString(persistedSpec)
            val specHash = sha256(
                json.encodeToString(
                    persistedSpec.copy(options = persistedSpec.options.withoutSecrets()),
                ),
            )
            if (!spec.incognito && spec.extractor.isNotBlank() && spec.mediaId.isNotBlank()) {
                val duplicate = database.downloadTasks().findDuplicate(spec.extractor, spec.mediaId, specHash)
                if (duplicate != null) {
                    ids += duplicate.id
                    return@forEach
                }
            }
            val id = UUID.randomUUID().toString()
            sortOrder += 1000
            ids += id
            entities += DownloadTaskEntity(
                id = id,
                parentId = persistedSpec.playlistId.takeIf { it.isNotBlank() },
                url = persistedSpec.url,
                title = if (spec.incognito) "" else spec.title.ifBlank { spec.url },
                thumbnailUrl = persistedSpec.thumbnailUrl,
                extractor = persistedSpec.extractor,
                mediaId = persistedSpec.mediaId,
                specJson = specJson,
                specHash = specHash,
                status = if (scheduledAtMillis > now) TaskStatus.SCHEDULED.name else TaskStatus.QUEUED.name,
                phase = DownloadPhase.QUEUED.name,
                scheduledAtMillis = scheduledAtMillis,
                wifiOnly = wifiOnly ?: settings.wifiOnly,
                chargingOnly = chargingOnly ?: settings.chargingOnly,
                incognito = spec.incognito,
                sortOrder = sortOrder,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        }
        if (entities.isNotEmpty()) {
            database.downloadTasks().insertAll(entities)
        }
        return ids
    }

    fun startService() {
        val intent = Intent(appContext, DownloadService::class.java)
        runCatching { ContextCompat.startForegroundService(appContext, intent) }
    }

    suspend fun processQueue() {
        if (!queueMutex.tryLock()) return
        try {
            while (true) {
                database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
                val settings = settingsStore.current()
                val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 5)
                val availableSlots = maxConcurrent - jobs.size
                if (availableSlots <= 0) {
                    delay(500)
                    continue
                }
                val queued = database.downloadTasks().getQueued(limit = 50)
                    .filter { canRun(it, settings.meteredAllowed) }
                if (queued.isEmpty()) {
                    if (jobs.isEmpty()) break
                    delay(500)
                    continue
                }
                queued.take(availableSlots).forEach { task ->
                    if (!jobs.containsKey(task.id)) {
                        jobs[task.id] = scope.launch {
                            try {
                                runTask(task.id)
                            } finally {
                                jobs.remove(task.id)
                            }
                        }
                    }
                }
                delay(300)
            }
        } finally {
            queueMutex.unlock()
        }
    }

    fun pause(taskId: String) {
        scope.launch {
            val task = database.downloadTasks().getById(taskId) ?: return@launch
            desiredTerminalStatus[taskId] = TaskStatus.PAUSED
            if (task.processId.isNotBlank()) engine.cancel(task.processId)
            if (!jobs.containsKey(taskId)) {
                updateTask(taskId) {
                    it.copy(
                        status = TaskStatus.PAUSED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
                desiredTerminalStatus.remove(taskId)
            }
        }
    }

    fun resume(taskId: String) {
        scope.launch {
            val task = database.downloadTasks().getById(taskId) ?: return@launch
            if (task.incognito && task.url.isBlank()) return@launch
            desiredTerminalStatus.remove(taskId)
            updateTask(taskId) {
                it.copy(
                    status = TaskStatus.QUEUED.name,
                    phase = DownloadPhase.QUEUED.name,
                    scheduledAtMillis = 0,
                    errorKind = ErrorKind.NONE.name,
                    errorMessage = "",
                    attemptCount = if (it.status == TaskStatus.FAILED.name) 0 else it.attemptCount,
                )
            }
            startService()
        }
    }

    fun cancel(taskId: String, deletePartialFiles: Boolean = false) {
        scope.launch {
            val task = database.downloadTasks().getById(taskId) ?: return@launch
            desiredTerminalStatus[taskId] = TaskStatus.CANCELED
            updateTask(taskId) { it.copy(status = TaskStatus.CANCELING.name) }
            if (task.processId.isNotBlank()) engine.cancel(task.processId)
            if (!jobs.containsKey(taskId)) {
                finishCanceled(taskId, deletePartialFiles)
            }
        }
    }

    fun retry(taskId: String) = resume(taskId)

    fun pauseAll() {
        scope.launch {
            database.downloadTasks().getByStatuses(
                listOf(TaskStatus.QUEUED.name, TaskStatus.RUNNING.name, TaskStatus.SCHEDULED.name),
            ).forEach { pause(it.id) }
        }
    }

    fun resumeAll() {
        scope.launch {
            database.downloadTasks().getByStatuses(
                listOf(TaskStatus.PAUSED.name, TaskStatus.INTERRUPTED.name, TaskStatus.FAILED.name),
            ).forEach { resume(it.id) }
        }
    }

    fun cancelAll() {
        scope.launch {
            database.downloadTasks().getByStatuses(
                listOf(
                    TaskStatus.QUEUED.name,
                    TaskStatus.RUNNING.name,
                    TaskStatus.SCHEDULED.name,
                    TaskStatus.PAUSED.name,
                ),
            ).forEach { cancel(it.id) }
        }
    }

    fun remove(taskId: String, deleteDownloadedFile: Boolean) {
        scope.launch {
            val task = database.downloadTasks().getById(taskId) ?: return@launch
            if (task.status == TaskStatus.RUNNING.name) {
                cancel(taskId, deletePartialFiles = true)
                delay(500)
            }
            if (deleteDownloadedFile && task.outputUri.isNotBlank()) {
                runCatching {
                    appContext.contentResolver.delete(android.net.Uri.parse(task.outputUri), null, null)
                }
            }
            storagePublisher.deleteTaskFiles(taskId)
            database.taskLogs().deleteForTask(taskId)
            database.downloadTasks().deleteById(taskId)
        }
    }

    fun reorder(taskId: String, direction: Int) {
        scope.launch {
            val tasks = database.downloadTasks().observeAll().first()
                .filter { it.status in setOf(TaskStatus.QUEUED.name, TaskStatus.SCHEDULED.name, TaskStatus.PAUSED.name) }
            val index = tasks.indexOfFirst { it.id == taskId }
            val targetIndex = index + direction
            if (index < 0 || targetIndex !in tasks.indices) return@launch
            val current = tasks[index]
            val target = tasks[targetIndex]
            database.downloadTasks().update(current.copy(sortOrder = target.sortOrder))
            database.downloadTasks().update(target.copy(sortOrder = current.sortOrder))
        }
    }

    suspend fun recoverInterrupted() {
        database.downloadTasks().markActiveInterrupted(System.currentTimeMillis())
        database.downloadTasks().clearFinishedIncognito()
    }

    suspend fun runningCount(): Int {
        return database.downloadTasks().getByStatuses(
            listOf(TaskStatus.RUNNING.name, TaskStatus.PROBING.name),
        ).size
    }

    suspend fun activeCount(): Int {
        return database.downloadTasks().getByStatuses(
            listOf(
                TaskStatus.QUEUED.name,
                TaskStatus.RUNNING.name,
                TaskStatus.PROBING.name,
                TaskStatus.CANCELING.name,
            ),
        ).size
    }

    private suspend fun runTask(taskId: String) {
        val initialTask = database.downloadTasks().getById(taskId) ?: return
        if (initialTask.status != TaskStatus.QUEUED.name) return
        val decodedSpec = runCatching { json.decodeFromString<DownloadSpec>(initialTask.specJson) }
            .getOrElse { error ->
                failTask(initialTask, ErrorClassifier.classify(error.message.orEmpty(), 1))
                return
            }
        val spec = decodedSpec.copy(incognito = initialTask.incognito || decodedSpec.incognito)
        val settings = settingsStore.current()
        val attempt = initialTask.attemptCount + 1
        val processId = "$taskId-$attempt-${System.currentTimeMillis()}"
        val tempDirectory = storagePublisher.taskDirectory(taskId)
        var cookieFile: File? = null
        var cookieProfileId: String? = null
        var lastProgressWrite = 0L
        var lastNotificationWrite = 0L

        updateTask(taskId) {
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
        }
        try {
            ensureEngineFresh(taskId, settings, spec.incognito)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: EngineCanceledException) {
            throw error
        } catch (error: Throwable) {
            log(
                taskId,
                "warning",
                "Download engine update check failed: ${error.message ?: error.javaClass.simpleName}",
                spec.incognito,
            )
        }
        if (desiredTerminalStatus[taskId] != null) {
            // Paused or canceled while the engine update was running.
            val desired = desiredTerminalStatus.remove(taskId)
            updateTask(taskId) {
                it.copy(
                    status = (desired ?: TaskStatus.PAUSED).name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                )
            }
            return
        }
        log(taskId, "info", "Download started.", spec.incognito)

        try {
            cookieProfileId = cookieVault.resolveProfileId(spec.options.cookieProfileId, spec.url)
            if (cookieProfileId != null) {
                cookieFile = cookieVault.materialize(cookieProfileId, taskId)
            }
            val outputTemplate = storagePublisher.outputTemplate(taskId, spec.options.filenameTemplate)
            var currentSpec = spec
            var freshRetries = 0
            var engineUpdateRetried = false
            val result = run {
                while (true) {
                    try {
                        return@run engine.download(
                            spec = currentSpec,
                            processId = when {
                                freshRetries > 0 -> "$processId-fresh$freshRetries"
                                engineUpdateRetried -> "$processId-engine"
                                else -> processId
                            },
                            context = CommandContext(
                                outputTemplate = outputTemplate,
                                cookieFile = cookieFile,
                                archiveFile = if (currentSpec.options.downloadArchive && !currentSpec.incognito) {
                                    storagePublisher.archiveFile()
                                } else {
                                    null
                                },
                            ),
                            onProgress = { progress ->
                                val now = System.currentTimeMillis()
                                if (now - lastProgressWrite >= 500) {
                                    lastProgressWrite = now
                                    scope.launch {
                                        updateTask(taskId) { task ->
                                            if (task.status != TaskStatus.RUNNING.name) {
                                                task
                                            } else {
                                                task.copy(
                                                    phase = progress.phase.name,
                                                    progressPercent = progress.percent,
                                                    downloadedBytes = progress.downloadedBytes,
                                                    totalBytes = progress.totalBytes,
                                                    speedBytesPerSecond = progress.speedBytesPerSecond,
                                                    etaSeconds = progress.etaSeconds,
                                                )
                                            }
                                        }
                                        if (now - lastNotificationWrite >= 1000 && settings.notificationsEnabled) {
                                            lastNotificationWrite = now
                                            notifications.showActive(database.downloadTasks().observeAll().first())
                                        }
                                    }
                                }
                            },
                            onLog = { line ->
                                if (!line.startsWith(CommandBuilder.PROGRESS_PREFIX)) {
                                    scope.launch { log(taskId, "engine", line, spec.incognito) }
                                }
                            },
                        )
                    } catch (error: EngineCanceledException) {
                        throw error
                    } catch (error: Throwable) {
                        val output = (error as? EngineExecutionException)?.output ?: error.message.orEmpty()
                        val classified = ErrorClassifier.classify(output, 1)
                        if (ErrorClassifier.shouldEngineUpdateRetry(
                                classified.kind,
                                engineUpdateRetried,
                            ) && desiredTerminalStatus[taskId] == null
                        ) {
                            engineUpdateRetried = true
                            if (activeCount() > 1) throw error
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
                            continue
                        }
                        if (!ErrorClassifier.shouldFreshRetry(classified.kind, freshRetries) ||
                            desiredTerminalStatus[taskId] != null
                        ) {
                            throw error
                        }
                        freshRetries += 1
                        val finalFreshRetry = freshRetries >= ErrorClassifier.MAX_FRESH_RETRIES
                        log(
                            taskId,
                            "warning",
                            if (finalFreshRetry) {
                                "Media URL rejected. Re-analyzing and trying a compatible format " +
                                    "(attempt $freshRetries of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                            } else {
                                "Media URL rejected. Re-analyzing for fresh formats " +
                                    "(attempt $freshRetries of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                            },
                            spec.incognito,
                        )
                        val fresh = engine.probe(
                            url = currentSpec.url,
                            flatPlaylist = false,
                            options = currentSpec.options,
                            cookieFile = cookieFile,
                            processId = "$processId-probe$freshRetries",
                        )
                        val selector = currentSpec.options.formatSelector
                        val selectorStillValid = selector.isBlank() ||
                            fresh.formats.any { it.formatId == selector } ||
                            selector.split('+').all { part ->
                                fresh.formats.any { it.formatId == part.trim() }
                            }
                        currentSpec = currentSpec.copy(
                            url = fresh.webpageUrl.ifBlank { currentSpec.url },
                            title = fresh.title.ifBlank { currentSpec.title },
                            thumbnailUrl = fresh.thumbnailUrl.ifBlank { currentSpec.thumbnailUrl },
                            extractor = fresh.extractor.ifBlank { currentSpec.extractor },
                            mediaId = fresh.id.ifBlank { currentSpec.mediaId },
                            uploader = fresh.uploader.ifBlank { currentSpec.uploader },
                            durationSeconds = if (fresh.durationSeconds > 0) {
                                fresh.durationSeconds
                            } else {
                                currentSpec.durationSeconds
                            },
                            options = when {
                                finalFreshRetry -> ErrorClassifier.saferFallback(currentSpec.options)
                                selectorStillValid -> currentSpec.options
                                else -> currentSpec.options.copy(formatSelector = "")
                            },
                        )
                        val refreshed = currentSpec.scrubbedForIncognito()
                        updateTask(taskId) {
                            it.withIncognitoScrub(json.encodeToString(refreshed), terminal = false)
                                .copy(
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
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException("Download loop ended without a result.")
            }
            updateTask(taskId) {
                it.copy(
                    phase = DownloadPhase.PUBLISHING.name,
                    progressPercent = 100f,
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                )
            }
            val published = storagePublisher.publish(taskId, result.outputPaths, currentSpec.destinationUri)
            val primary = published.first()
            val now = System.currentTimeMillis()
            updateTask(taskId) {
                terminalScrubbed(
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
                        outputName = primary.name,
                        outputMimeType = primary.mimeType,
                        outputSizeBytes = primary.sizeBytes,
                        completedAtMillis = now,
                    ),
                )
            }
            if (!currentSpec.incognito && currentSpec.extractor.isNotBlank() &&
                currentSpec.mediaId.isNotBlank()
            ) {
                database.downloadArchive().insert(
                    DownloadArchiveEntity(
                        extractor = currentSpec.extractor,
                        mediaId = currentSpec.mediaId,
                        title = currentSpec.title,
                        downloadedAtMillis = now,
                    ),
                )
            }
            log(taskId, "info", "Saved ${primary.name} (${primary.sizeBytes} bytes).", spec.incognito)
            storagePublisher.deleteTaskFiles(taskId)
            database.downloadTasks().getById(taskId)?.let { completed ->
                if (settings.notificationsEnabled) notifications.showCompleted(completed)
            }
        } catch (error: EngineCanceledException) {
            when (desiredTerminalStatus.remove(taskId)) {
                TaskStatus.PAUSED -> {
                    updateTask(taskId) {
                        it.copy(
                            status = TaskStatus.PAUSED.name,
                            phase = DownloadPhase.QUEUED.name,
                            processId = "",
                            speedBytesPerSecond = 0,
                            etaSeconds = 0,
                        )
                    }
                    log(taskId, "info", "Download paused. Partial files were kept.", spec.incognito)
                }
                TaskStatus.CANCELED -> finishCanceled(taskId, deletePartialFiles = false)
                else -> {
                    updateTask(taskId) {
                        it.copy(
                            status = TaskStatus.INTERRUPTED.name,
                            phase = DownloadPhase.QUEUED.name,
                            processId = "",
                            speedBytesPerSecond = 0,
                            etaSeconds = 0,
                        )
                    }
                }
            }
        } catch (error: Throwable) {
            val output = (error as? EngineExecutionException)?.output ?: error.message.orEmpty()
            val classified = ErrorClassifier.classify(output, 1)
            if (classified.kind == ErrorKind.COOKIE_INVALID && cookieProfileId != null) {
                cookieVault.markStatus(cookieProfileId, "needs-login")
            }
            val shouldRetry = settings.autoRetry &&
                ErrorClassifier.shouldAutoRetry(
                    kind = classified.kind,
                    retryable = classified.retryable,
                    attempt = attempt,
                    maxAutoRetries = settings.maxAutoRetries,
                ) &&
                desiredTerminalStatus[taskId] == null
            if (shouldRetry) {
                val delayMillis = (15_000 * 2.0.pow((attempt - 1).coerceAtLeast(0))).toLong()
                    .coerceAtMost(15 * 60 * 1000)
                updateTask(taskId) {
                    it.copy(
                        status = TaskStatus.SCHEDULED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                        errorKind = classified.kind.name,
                        errorMessage = classified.message,
                        scheduledAtMillis = System.currentTimeMillis() + delayMillis,
                    )
                }
                log(
                    taskId,
                    "warning",
                    "${classified.message} Automatic retry scheduled.",
                    spec.incognito,
                )
                scope.launch {
                    delay(delayMillis)
                    database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
                    startService()
                }
            } else {
                val latest = database.downloadTasks().getById(taskId) ?: initialTask
                failTask(latest, classified)
                if (settings.notificationsEnabled) {
                    database.downloadTasks().getById(taskId)?.let(notifications::showFailed)
                }
            }
        } finally {
            if (cookieProfileId != null && cookieFile != null) {
                cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
            } else {
                cookieFile?.delete()
            }
            desiredTerminalStatus.remove(taskId)
        }
    }

    private suspend fun ensureEngineFresh(
        taskId: String,
        settings: com.wyzro.cassandra.core.settings.AppSettings,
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
        updateTask(taskId) { it.copy(phase = DownloadPhase.PROBING.name) }
        log(taskId, "info", "Updating download engine ($version) before downloading.", incognito)
        val freshness = engine.ensureFresh(settings.updateChannel)
        persistEngineVersion(freshness)
        log(
            taskId,
            if (freshness.status == EngineFreshnessStatus.FAILED) "warning" else "info",
            freshness.message,
            incognito,
        )
        updateTask(taskId) {
            if (it.status == TaskStatus.RUNNING.name) {
                it.copy(phase = DownloadPhase.DOWNLOADING.name)
            } else {
                it
            }
        }
    }

    private suspend fun persistEngineVersion(freshness: EngineFreshnessResult) {
        settingsStore.update {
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

    private suspend fun finishCanceled(taskId: String, deletePartialFiles: Boolean) {
        updateTask(taskId) {
            terminalScrubbed(
                it.copy(
                    status = TaskStatus.CANCELED.name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    completedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        if (deletePartialFiles) storagePublisher.deleteTaskFiles(taskId)
        desiredTerminalStatus.remove(taskId)
    }

    private suspend fun failTask(
        task: DownloadTaskEntity,
        classified: com.wyzro.cassandra.core.model.ClassifiedError,
    ) {
        updateTask(task.id) {
            terminalScrubbed(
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
        if (classified.technicalDetail.isNotBlank()) {
            log(task.id, "error", classified.technicalDetail, task.incognito)
        }
    }

    /**
     * Terminal incognito tasks keep no URL, title, thumbnail, extractor,
     * media ID, or output name in persisted state. The downloaded file stays
     * reachable through its output URI until cleanup removes the row.
     */
    private fun terminalScrubbed(task: DownloadTaskEntity): DownloadTaskEntity {
        if (!task.incognito) return task
        val spec = runCatching { json.decodeFromString<DownloadSpec>(task.specJson) }.getOrNull()
        val scrubbedSpec = (spec?.copy(incognito = true)
            ?: DownloadSpec(url = "", incognito = true))
            .scrubbedForIncognito(terminal = true)
        return task.withIncognitoScrub(json.encodeToString(scrubbedSpec), terminal = true)
    }

    private suspend fun updateTask(
        taskId: String,
        transform: (DownloadTaskEntity) -> DownloadTaskEntity,
    ) {
        val current = database.downloadTasks().getById(taskId) ?: return
        database.downloadTasks().update(
            transform(current).copy(updatedAtMillis = System.currentTimeMillis()),
        )
    }

    private suspend fun log(taskId: String, level: String, message: String, incognito: Boolean) {
        if (incognito) return
        val clean = Redaction.redact(message.trim()).take(4000)
        if (clean.isBlank()) return
        database.taskLogs().insert(
            TaskLogEntity(
                taskId = taskId,
                level = level,
                message = clean,
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private fun canRun(task: DownloadTaskEntity, meteredAllowed: Boolean): Boolean {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (task.wifiOnly && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return false
        if (!meteredAllowed && !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            return false
        }
        if (task.chargingOnly) {
            val battery = appContext.getSystemService(BatteryManager::class.java)
            if (!battery.isCharging) return false
        }
        return true
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
