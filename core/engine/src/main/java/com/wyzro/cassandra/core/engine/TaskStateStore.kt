package com.wyzro.cassandra.core.engine

import android.database.sqlite.SQLiteConstraintException
import com.wyzro.cassandra.core.data.DownloadTaskDao
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogDao
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withActiveKey
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.util.KeyedMutex

/**
 * The only legal task status transitions. Same-status field updates
 * (progress, phase, sort order) are always allowed; a status change that is
 * not listed here is rejected by [TaskStateStore] instead of overwriting
 * whatever state won the race.
 */
object TaskTransitions {
    val terminal: Set<TaskStatus> get() = TaskStatuses.terminal

    /** Statuses a user pause may act on. */
    val pausable: Set<TaskStatus> get() = TaskStatuses.pausable

    /** Statuses a user resume/retry may requeue. */
    val resumable: Set<TaskStatus> get() = TaskStatuses.resumable

    /** Statuses a user cancel may act on. */
    val cancelable: Set<TaskStatus> get() = TaskStatuses.cancelable

    private val valid: Map<TaskStatus, Set<TaskStatus>> = mapOf(
        TaskStatus.DRAFT to setOf(
            TaskStatus.QUEUED,
            TaskStatus.SCHEDULED,
            TaskStatus.CANCELED,
        ),
        TaskStatus.READY to setOf(
            TaskStatus.QUEUED,
            TaskStatus.SCHEDULED,
            TaskStatus.CANCELED,
        ),
        TaskStatus.QUEUED to setOf(
            TaskStatus.RUNNING,
            TaskStatus.PAUSED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
            TaskStatus.FAILED,
        ),
        TaskStatus.SCHEDULED to setOf(
            TaskStatus.QUEUED,
            TaskStatus.PAUSED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
        ),
        TaskStatus.RUNNING to setOf(
            TaskStatus.PAUSED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
            TaskStatus.COMPLETED,
            TaskStatus.FAILED,
            TaskStatus.SCHEDULED,
            TaskStatus.INTERRUPTED,
        ),
        TaskStatus.PROBING to setOf(
            TaskStatus.RUNNING,
            TaskStatus.PAUSED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
            TaskStatus.COMPLETED,
            TaskStatus.FAILED,
            TaskStatus.SCHEDULED,
            TaskStatus.INTERRUPTED,
        ),
        TaskStatus.PAUSED to setOf(
            TaskStatus.QUEUED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
        ),
        TaskStatus.CANCELING to setOf(
            TaskStatus.CANCELED,
            TaskStatus.INTERRUPTED,
        ),
        TaskStatus.INTERRUPTED to setOf(
            TaskStatus.QUEUED,
            TaskStatus.PAUSED,
            TaskStatus.CANCELING,
            TaskStatus.CANCELED,
        ),
        TaskStatus.FAILED to setOf(TaskStatus.QUEUED),
        TaskStatus.CANCELED to setOf(TaskStatus.QUEUED),
        TaskStatus.COMPLETED to emptySet(),
    )

    fun canTransition(from: TaskStatus, to: TaskStatus): Boolean =
        from == to || valid[from]?.contains(to) == true

    fun parse(status: String): TaskStatus? = TaskStatuses.parse(status)
}

/**
 * Serializes every read-modify-write of a task row per task id and validates
 * status changes against [TaskTransitions]. Progress, log, pause, cancel,
 * completion, and removal therefore linearize instead of overwriting each
 * other, without a schema change.
 */
class TaskStateStore(
    private val taskDao: DownloadTaskDao,
    private val logDao: TaskLogDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val locks = KeyedMutex()

    suspend fun requeueInterrupted(): Int = taskDao.requeueInterrupted(clock())

    /** Runs [block] while holding the per-task lock. */
    suspend fun <T> withTaskLock(taskId: String, block: suspend () -> T): T =
        locks.withLock(taskId, block)

    /**
     * Applies [transform] to the current row under the per-task lock.
     * Returns the updated row, or null when the row is gone, the transform
     * made no change, or the status change is not a legal transition.
     */
    suspend fun update(
        taskId: String,
        transform: (DownloadTaskEntity) -> DownloadTaskEntity,
    ): DownloadTaskEntity? = withTaskLock(taskId) {
        updateLocked(taskId, allowedFrom = null, transform)
    }

    /**
     * Like [update], but only applies when the current status is in
     * [allowedFrom]. This is the compare-and-set used for claiming a queued
     * task, progress writes, and terminal transitions racing pause/cancel.
     */
    suspend fun updateIfStatus(
        taskId: String,
        allowedFrom: Set<TaskStatus>,
        transform: (DownloadTaskEntity) -> DownloadTaskEntity,
    ): DownloadTaskEntity? = withTaskLock(taskId) {
        updateLocked(taskId, allowedFrom, transform)
    }

    private suspend fun updateLocked(
        taskId: String,
        allowedFrom: Set<TaskStatus>?,
        transform: (DownloadTaskEntity) -> DownloadTaskEntity,
    ): DownloadTaskEntity? {
        val current = taskDao.getById(taskId) ?: return null
        val from = TaskTransitions.parse(current.status) ?: return null
        if (allowedFrom != null && from !in allowedFrom) return null
        val transformed = transform(current)
        if (transformed == current) return null
        val to = TaskTransitions.parse(transformed.status) ?: return null
        if (!TaskTransitions.canTransition(from, to)) return null
        val updated = transformed.copy(updatedAtMillis = clock()).withActiveKey()
        return try {
            taskDao.update(updated)
            updated
        } catch (_: SQLiteConstraintException) {
            // Another active task already holds this identity (for example
            // resuming a failed task while its duplicate is queued). The
            // transition is rejected instead of crashing the caller.
            null
        }
    }

    /**
     * Writes volatile progress fields with a targeted update, without
     * loading or rewriting the whole row. Only a running task accepts
     * progress, so a pause or cancel that landed first wins.
     */
    suspend fun updateProgress(
        taskId: String,
        phase: String,
        progressPercent: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSecond: Long,
        etaSeconds: Long,
    ): Boolean = withTaskLock(taskId) {
        taskDao.updateProgress(
            id = taskId,
            phase = phase,
            progressPercent = progressPercent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSecond = speedBytesPerSecond,
            etaSeconds = etaSeconds,
            now = clock(),
        ) > 0
    }

    /**
     * Inserts a log row only while the task row still exists, under the same
     * per-task lock removal uses, so logs never outlive their task.
     */
    suspend fun insertLogIfTaskExists(log: TaskLogEntity): Boolean =
        withTaskLock(log.taskId) {
            if (taskDao.getById(log.taskId) == null) {
                false
            } else {
                logDao.insert(log)
                true
            }
        }

    /**
     * Inserts a batch of log rows while the task exists, then trims the
     * task's log to the newest [cap] rows so a verbose extractor cannot
     * grow the table without bound during one run. The trim runs only
     * once the log passes [cap] by [LOG_TRIM_SLACK] rows: trimming on
     * every batch would rescan the kept rows to drop a handful, while
     * the slack bounds the table at cap + slack + one batch.
     */
    suspend fun insertLogsIfTaskExists(
        logs: List<TaskLogEntity>,
        cap: Int,
    ): Boolean {
        if (logs.isEmpty()) return false
        val taskId = logs.first().taskId
        return withTaskLock(taskId) {
            if (taskDao.getById(taskId) == null) {
                false
            } else {
                logDao.insertAll(logs)
                if (logDao.countForTask(taskId) > cap + LOG_TRIM_SLACK) {
                    logDao.trimForTask(taskId, cap)
                }
                true
            }
        }
    }

    /** Deletes logs and the task row atomically with respect to writers. */
    suspend fun deleteTask(taskId: String) {
        withTaskLock(taskId) {
            logDao.deleteForTask(taskId)
            taskDao.deleteById(taskId)
        }
    }

    companion object {
        /** Rows past the cap tolerated before a trim runs. */
        const val LOG_TRIM_SLACK = 512
    }
}
