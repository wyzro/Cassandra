package com.wyzro.cassandra.core.engine

import androidx.room.withTransaction
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.redactedMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * User controls over queued and running tasks: pause, resume, cancel,
 * remove, reorder, and the bulk variants, plus settling a pause/cancel
 * request that execution observes. Each operation is serialized per task
 * through the registry control locks.
 */
internal class TaskControlOperations(
    private val database: CassandraDatabase,
    private val registry: TaskRuntimeRegistry,
    private val stateStore: TaskStateStore,
    private val scope: CoroutineScope,
    private val storagePublisher: StoragePublisher,
    private val localThumbnails: LocalThumbnailStore,
    private val json: Json,
    private val queue: QueueOwnership,
    private val recoveryGate: RecoveryGate,
    private val recordBackgroundError: (String?) -> Unit,
) {
    fun pause(taskId: String) {
        scope.launch { pauseNow(taskId) }
    }

    suspend fun pauseNow(taskId: String) {
        recoveryGate.ensureRecovered()
        registry.controlLocks.withLock(taskId) { pauseLocked(taskId) }
    }

    private suspend fun pauseLocked(taskId: String) {
        try {
            pauseLockedInner(taskId)
        } finally {
            if (registry.jobs[taskId]?.isActive != true) {
                registry.desiredTerminalStatus.remove(taskId, TaskStatus.PAUSED)
            }
        }
    }

    private suspend fun pauseLockedInner(taskId: String) {
        val task = database.downloadTasks().getById(taskId) ?: return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status !in TaskTransitions.pausable) return
        registry.retryJobs.remove(taskId)?.cancel()
        registry.desiredTerminalStatus[taskId] = TaskStatus.PAUSED
        // Queued/scheduled tasks pause immediately; the conditional update
        // loses cleanly if the queue claimed the task in the meantime, in
        // which case destroying the process and joining the job below is
        // what lands the pause.
        stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.QUEUED, TaskStatus.SCHEDULED),
        ) {
            it.copy(
                status = TaskStatus.PAUSED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        registry.destroyActiveProcesses(taskId, task.processId)
        awaitJobStop(taskId, task.processId)
        stateStore.updateIfStatus(
            taskId,
            setOf(
                TaskStatus.RUNNING,
                TaskStatus.PROBING,
                TaskStatus.QUEUED,
                TaskStatus.SCHEDULED,
            ),
        ) {
            it.copy(
                status = TaskStatus.PAUSED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        registry.desiredTerminalStatus.remove(taskId, TaskStatus.PAUSED)
        queue.notifyQueueChanged()
        queue.refreshQueueWakeup()
    }

    fun resume(taskId: String) {
        scope.launch { resumeNow(taskId) }
    }

    suspend fun resumeNow(taskId: String) {
        recoveryGate.ensureRecovered()
        registry.controlLocks.withLock(taskId) { resumeLocked(taskId) }
    }

    private suspend fun resumeLocked(taskId: String) {
        val task = database.downloadTasks().getById(taskId) ?: return
        if (task.incognito && task.url.isBlank()) return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status == TaskStatus.QUEUED) {
            queue.markUrgent(taskId)
            queue.startService()
            return
        }
        if (status !in TaskTransitions.resumable) return
        registry.desiredTerminalStatus.remove(taskId)
        registry.deletePartialRequests.remove(taskId)
        registry.retryJobs.remove(taskId)?.cancel()
        val updated = stateStore.updateIfStatus(taskId, TaskTransitions.resumable) { row ->
            // A manual resume also starts a fresh provider-fallback
            // budget; automatic retries keep the recorded stages.
            val clearedSpecJson = runCatching {
                val stored = json.decodeFromString<DownloadSpec>(row.specJson)
                json.encodeToString(
                    stored.copy(fallbackStages = emptyList())
                        .scrubbedForIncognito(),
                )
            }.getOrDefault(row.specJson)
            row.copy(
                status = TaskStatus.QUEUED.name,
                phase = DownloadPhase.QUEUED.name,
                scheduledAtMillis = 0,
                errorKind = ErrorKind.NONE.name,
                errorMessage = "",
                specJson = clearedSpecJson,
                // A manual resume starts a fresh retry budget; claim
                // increments alone must not consume it across pauses.
                attemptCount = 0,
            )
        }
        if (updated != null) {
            queue.markUrgent(taskId)
            queue.refreshQueueWakeup()
            queue.startService()
        }
    }

    fun cancel(taskId: String, deletePartialFiles: Boolean = false) {
        scope.launch { cancelNow(taskId, deletePartialFiles) }
    }

    suspend fun cancelNow(taskId: String, deletePartialFiles: Boolean = false) {
        recoveryGate.ensureRecovered()
        registry.controlLocks.withLock(taskId) { cancelLocked(taskId, deletePartialFiles) }
    }

    private suspend fun cancelLocked(taskId: String, deletePartialFiles: Boolean) {
        try {
            cancelLockedInner(taskId, deletePartialFiles)
        } finally {
            if (registry.jobs[taskId]?.isActive != true) {
                registry.desiredTerminalStatus.remove(taskId, TaskStatus.CANCELED)
                registry.deletePartialRequests.remove(taskId)
            }
        }
    }

    private suspend fun cancelLockedInner(
        taskId: String,
        deletePartialFiles: Boolean,
    ) {
        val task = database.downloadTasks().getById(taskId) ?: return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status !in TaskTransitions.cancelable) return
        registry.retryJobs.remove(taskId)?.cancel()
        registry.desiredTerminalStatus[taskId] = TaskStatus.CANCELED
        registry.deletePartialRequests.merge(taskId, deletePartialFiles) { current, next ->
            current || next
        }
        stateStore.updateIfStatus(
            taskId,
            TaskTransitions.cancelable - TaskStatus.CANCELING,
        ) {
            it.copy(status = TaskStatus.CANCELING.name)
        }
        registry.destroyActiveProcesses(taskId, task.processId)
        awaitJobStop(taskId, task.processId)
        finishCanceled(taskId, deletePartialFiles)
        registry.desiredTerminalStatus.remove(taskId, TaskStatus.CANCELED)
        queue.notifyQueueChanged()
        queue.refreshQueueWakeup()
    }

    /**
     * Watchdog requeue of one interrupted task. Unlike a manual resume
     * the attempt count is preserved, so repeated interruptions cannot
     * loop forever; the watchdog pauses the task once its budget ends.
     */
    suspend fun requeueInterrupted(taskId: String): Boolean {
        recoveryGate.ensureRecovered()
        if (registry.jobs[taskId]?.isActive == true) return false
        val task = database.downloadTasks().getById(taskId) ?: return false
        if (task.incognito) return false
        val updated = stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.INTERRUPTED),
        ) {
            it.copy(
                status = TaskStatus.QUEUED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                scheduledAtMillis = 0,
                errorKind = ErrorKind.NONE.name,
                errorMessage = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        if (updated == null) return false
        queue.notifyQueueChanged()
        queue.refreshQueueWakeup()
        return true
    }

    /** Settles one interrupted task to paused, keeping partial files. */
    suspend fun pauseInterrupted(taskId: String): Boolean {
        recoveryGate.ensureRecovered()
        if (registry.jobs[taskId]?.isActive == true) return false
        val updated = stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.INTERRUPTED),
        ) {
            it.copy(
                status = TaskStatus.PAUSED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        if (updated == null) return false
        queue.notifyQueueChanged()
        queue.refreshQueueWakeup()
        return true
    }

    fun retry(taskId: String) = resume(taskId)

    fun pauseAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(TaskStatus.QUEUED.name, TaskStatus.RUNNING.name, TaskStatus.SCHEDULED.name),
            ).forEach { pause(it) }
        }
    }

    fun resumeAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(TaskStatus.PAUSED.name, TaskStatus.INTERRUPTED.name, TaskStatus.FAILED.name),
            ).forEach { resume(it) }
        }
    }

    fun cancelAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(
                    TaskStatus.QUEUED.name,
                    TaskStatus.RUNNING.name,
                    TaskStatus.SCHEDULED.name,
                    TaskStatus.PAUSED.name,
                ),
            ).forEach { cancel(it) }
        }
    }

    fun remove(taskId: String, deleteDownloadedFile: Boolean) {
        scope.launch { removeNow(taskId, deleteDownloadedFile) }
    }

    suspend fun removeNow(taskId: String, deleteDownloadedFile: Boolean) {
        recoveryGate.ensureRecovered()
        registry.controlLocks.withLock(taskId) { removeLocked(taskId, deleteDownloadedFile) }
    }

    private suspend fun removeLocked(taskId: String, deleteDownloadedFile: Boolean) {
        try {
            removeLockedInner(taskId, deleteDownloadedFile)
        } finally {
            registry.keepPublishedOnRemove -= taskId
        }
    }

    private suspend fun removeLockedInner(
        taskId: String,
        deleteDownloadedFile: Boolean,
    ) {
        val task = database.downloadTasks().getById(taskId) ?: return
        if (!deleteDownloadedFile) {
            registry.keepPublishedOnRemove += taskId
        }
        registry.retryJobs.remove(taskId)?.cancel()
        val status = TaskTransitions.parse(task.status)
        if (status != null && status in TaskTransitions.cancelable) {
            // Cancels the engine process and joins the job and its
            // progress/log writers before any file or row is deleted.
            cancelLocked(taskId, deletePartialFiles = true)
        } else {
            awaitJobStop(taskId, task.processId)
        }
        val fresh = database.downloadTasks().getById(taskId)
        if (fresh == null) {
            registry.keepPublishedOnRemove -= taskId
            return
        }
        if (deleteDownloadedFile) {
            // Published-but-uncommitted destinations are only in the
            // manifest; the committed primary is in outputUri. Keep the
            // row and manifest when rollback fails so removal can retry
            // instead of losing track of a destination.
            if (!rollbackManifestQuietly(taskId)) return
        }
        if (deleteDownloadedFile) {
            val publishedUris = (fresh.publishedUris.split('\n') + fresh.outputUri)
                .filter { it.isNotBlank() }
                .distinct()
                .map { android.net.Uri.parse(it) }
            // Keep the row when a published file cannot be deleted
            // (revoked folder access, provider refusal): deleting the
            // row would orphan the file with no record left to retry
            // from. Removing without deleting files stays available.
            if (!storagePublisher.deletePublishedFiles(publishedUris)) {
                log(
                    taskId,
                    "error",
                    "A downloaded file could not be deleted, so this " +
                        "download was kept. Remove it again to retry, " +
                        "or remove it without deleting files.",
                    fresh.incognito,
                )
                return
            }
        }
        storagePublisher.deleteTaskFiles(taskId)
        localThumbnails.delete(taskId)
        registry.keepPublishedOnRemove -= taskId
        stateStore.deleteTask(taskId)
        registry.desiredTerminalStatus.remove(taskId)
        registry.deletePartialRequests.remove(taskId)
        registry.activeProcessIds.remove(taskId)
        queue.notifyQueueChanged()
        queue.refreshQueueWakeup()
    }

    fun reorder(taskId: String, direction: Int) {
        scope.launch {
            val tasks = database.downloadTasks().getReorderCandidates()
            val index = tasks.indexOfFirst { it.id == taskId }
            val targetIndex = index + direction
            if (index < 0 || targetIndex !in tasks.indices) return@launch
            val current = tasks[index]
            val target = tasks[targetIndex]
            database.withTransaction {
                stateStore.update(current.id) { it.copy(sortOrder = target.sortOrder) }
                stateStore.update(target.id) { it.copy(sortOrder = current.sortOrder) }
            }
            queue.notifyQueueChanged()
        }
    }

    suspend fun handleEngineCanceled(taskId: String, incognito: Boolean) {
        when (registry.desiredTerminalStatus.remove(taskId)) {
            TaskStatus.PAUSED -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(
                        TaskStatus.RUNNING,
                        TaskStatus.PROBING,
                        TaskStatus.QUEUED,
                        TaskStatus.SCHEDULED,
                    ),
                ) {
                    it.copy(
                        status = TaskStatus.PAUSED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
                log(taskId, "info", "Download paused. Partial files were kept.", incognito)
            }
            TaskStatus.CANCELED -> finishCanceled(taskId)
            else -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.CANCELING),
                ) {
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
    }

    /** Settles a pause/cancel request that arrived outside engine execution. */
    suspend fun finishDesired(taskId: String) {
        when (registry.desiredTerminalStatus.remove(taskId)) {
            TaskStatus.PAUSED -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(
                        TaskStatus.RUNNING,
                        TaskStatus.PROBING,
                        TaskStatus.QUEUED,
                        TaskStatus.SCHEDULED,
                    ),
                ) {
                    it.copy(
                        status = TaskStatus.PAUSED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
            }
            TaskStatus.CANCELED -> finishCanceled(taskId)
            else -> Unit
        }
    }

    suspend fun rollbackManifestQuietly(taskId: String): Boolean =
        try {
            storagePublisher.rollbackManifest(taskId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            recordBackgroundError(error.redactedMessage())
            false
        }

    suspend fun finishCanceled(
        taskId: String,
        deletePartialFiles: Boolean? = null,
    ) {
        val deletePartial = (registry.deletePartialRequests.remove(taskId) ?: false) ||
            (deletePartialFiles ?: false)
        val updated = stateStore.updateIfStatus(taskId, TaskTransitions.cancelable) {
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
        val status = updated?.status
            ?: database.downloadTasks().getById(taskId)?.status
        var rolledBack = true
        if (status == TaskStatus.CANCELED.name &&
            taskId !in registry.keepPublishedOnRemove
        ) {
            // Covers cancellation that interrupted publish itself, where
            // adopted destinations from an earlier attempt may remain.
            rolledBack = withContext(NonCancellable) {
                rollbackManifestQuietly(taskId)
            }
        }
        if (deletePartial && status == TaskStatus.CANCELED.name && rolledBack) {
            storagePublisher.deleteTaskFiles(taskId)
        }
    }

    /**
     * Terminal incognito tasks keep no URL, title, thumbnail, extractor,
     * media ID, or output name in persisted state. The downloaded file stays
     * reachable through its output URI until cleanup removes the row.
     */
    fun terminalScrubbed(task: DownloadTaskEntity): DownloadTaskEntity {
        if (!task.incognito) return task
        val spec = runCatching { json.decodeFromString<DownloadSpec>(task.specJson) }.getOrNull()
        val scrubbedSpec = (spec?.copy(incognito = true)
            ?: DownloadSpec(url = "", incognito = true))
            .scrubbedForIncognito(terminal = true)
        return task.withIncognitoScrub(json.encodeToString(scrubbedSpec), terminal = true)
    }

    private suspend fun log(taskId: String, level: String, message: String, incognito: Boolean) {
        if (incognito) return
        val clean = Redaction.redact(message.trim()).take(4000)
        if (clean.isBlank()) return
        stateStore.insertLogsIfTaskExists(
            listOf(
                TaskLogEntity(
                    taskId = taskId,
                    level = com.wyzro.cassandra.core.model.LogLabel
                        .classifyAppLine(clean, level).encode(),
                    message = clean,
                    createdAtMillis = System.currentTimeMillis(),
                ),
            ),
            TaskProgressReporter.LOG_CAP_PER_TASK,
        )
    }

    /**
     * Joins the task job after its engine process was destroyed. Phases
     * without a registered process (engine update gate, music
     * preparation, subtitle burn) cannot be interrupted by
     * destroying a process, so a job still running after the grace
     * period is canceled and the process destroy is repeated; execution
     * rethrows cancellation and the caller here settles the final
     * state. The grace period keeps the normal destroy path, including
     * its paused/canceled logging, unchanged.
     */
    private suspend fun awaitJobStop(taskId: String, processId: String) {
        val job = registry.jobs[taskId]?.takeIf { it.isActive } ?: return
        val stopped = withTimeoutOrNull(STOP_GRACE_MILLIS) { job.join() }
        if (stopped == null && job.isActive) {
            job.cancel()
            registry.destroyActiveProcesses(taskId, processId)
            job.join()
        }
    }

    private companion object {
        const val STOP_GRACE_MILLIS = 2_000L
    }
}
