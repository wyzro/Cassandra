package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.KeyedMutex
import kotlinx.coroutines.Job
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Mutable in-process state shared by queue ownership, task controls, task
 * execution, and recovery. One instance per [DownloadManager]; persisted
 * state stays in Room through [TaskStateStore].
 */
internal class TaskRuntimeRegistry(
    private val cancelProcess: (String) -> Unit,
) {
    val jobs = ConcurrentHashMap<String, Job>()
    val retryJobs = ConcurrentHashMap<String, Job>()
    val desiredTerminalStatus = ConcurrentHashMap<String, TaskStatus>()
    val deletePartialRequests = ConcurrentHashMap<String, Boolean>()
    val activeProcessIds = ConcurrentHashMap<String, MutableSet<String>>()
    val keepPublishedOnRemove: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val controlLocks = KeyedMutex()

    /** Registers [processId] as destroyable while [block] runs. */
    suspend fun <T> withActiveProcess(
        taskId: String,
        processId: String,
        block: suspend () -> T,
    ): T {
        val processes = activeProcessIds.computeIfAbsent(taskId) {
            Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        }
        processes.add(processId)
        try {
            return block()
        } finally {
            processes.remove(processId)
        }
    }

    fun cancelActiveProcesses(taskId: String) {
        activeProcessIds[taskId]?.toList()?.forEach { cancelProcess(it) }
    }

    fun destroyActiveProcesses(taskId: String, databaseProcessId: String) {
        val processIds = activeProcessIds[taskId]?.toList().orEmpty().toMutableSet()
        if (databaseProcessId.isNotBlank()) processIds += databaseProcessId
        processIds.forEach { cancelProcess(it) }
    }
}
