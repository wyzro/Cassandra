package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.DownloadTaskDao
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogDao
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.model.TaskStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The only legal task status transitions. Same-status field updates
 * (progress, phase, sort order) are always allowed; a status change that is
 * not listed here is rejected by [TaskStateStore] instead of overwriting
 * whatever state won the race.
 */
internal object TaskTransitions {
    val terminal: Set<TaskStatus> = setOf(
        TaskStatus.COMPLETED,
        TaskStatus.CANCELED,
        TaskStatus.FAILED,
    )

    /** Statuses a user pause may act on. */
    val pausable: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.SCHEDULED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
    )

    /** Statuses a user resume/retry may requeue. */
    val resumable: Set<TaskStatus> = setOf(
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
        TaskStatus.SCHEDULED,
        TaskStatus.FAILED,
        TaskStatus.CANCELED,
        TaskStatus.READY,
    )

    /** Statuses a user cancel may act on. */
    val cancelable: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.SCHEDULED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
        TaskStatus.CANCELING,
    )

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

    fun parse(status: String): TaskStatus? =
        TaskStatus.entries.firstOrNull { it.name == status }
}

/**
 * Serializes every read-modify-write of a task row per task id and validates
 * status changes against [TaskTransitions]. Progress, log, pause, cancel,
 * completion, and removal therefore linearize instead of overwriting each
 * other, without a schema change.
 */
internal class TaskStateStore(
    private val taskDao: DownloadTaskDao,
    private val logDao: TaskLogDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class LockEntry {
        val mutex = Mutex()
        var references = 0
    }

    private val lockGuard = Any()
    private val locks = mutableMapOf<String, LockEntry>()

    private fun acquireEntry(taskId: String): LockEntry = synchronized(lockGuard) {
        locks.getOrPut(taskId) { LockEntry() }.also { it.references += 1 }
    }

    private fun releaseEntry(taskId: String, entry: LockEntry) {
        synchronized(lockGuard) {
            entry.references -= 1
            if (entry.references <= 0) locks.remove(taskId, entry)
        }
    }

    /** Runs [block] while holding the per-task lock. */
    suspend fun <T> withTaskLock(taskId: String, block: suspend () -> T): T {
        val entry = acquireEntry(taskId)
        try {
            return entry.mutex.withLock { block() }
        } finally {
            releaseEntry(taskId, entry)
        }
    }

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
        val updated = transformed.copy(updatedAtMillis = clock())
        taskDao.update(updated)
        return updated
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
     * grow the table without bound during one run.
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
                if (logDao.countForTask(taskId) > cap) {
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
}
