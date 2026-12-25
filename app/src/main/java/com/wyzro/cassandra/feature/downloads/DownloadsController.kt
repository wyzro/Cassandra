package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.feature.MessageSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Queue/history projections and task actions, behind repository seams. */
class DownloadsController(
    private val scope: CoroutineScope,
    private val tasks: TaskRepository,
    private val downloads: DownloadGateway,
    private val messages: MessageSink,
) {
    /** Projection flows: no stored specification reaches list UI. */
    val queueTasks: StateFlow<List<TaskSummary>> = tasks.queueSummaries()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyTasks: StateFlow<List<TaskSummary>> = tasks.historySummaries()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentTasks: StateFlow<List<TaskSummary>> = tasks.recentSummaries()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val storageTasks: StateFlow<List<TaskSummary>> = tasks.storageSummaries()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeCount: StateFlow<Int> = tasks.activeCount()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    fun task(taskId: String): Flow<TaskDetailUi?> = tasks.observeTask(taskId)

    fun logs(taskId: String): Flow<List<TaskLogUi>> = tasks.observeLogs(taskId)

    suspend fun provenanceJson(taskId: String): String = tasks.provenanceJson(taskId)

    fun pause(taskId: String) = downloads.pause(taskId)
    fun resume(taskId: String) = downloads.resume(taskId)
    fun cancel(taskId: String) = downloads.cancel(taskId)
    fun retry(taskId: String) = downloads.retry(taskId)
    fun remove(taskId: String, deleteFile: Boolean) = downloads.remove(taskId, deleteFile)
    fun reorder(taskId: String, direction: Int) = downloads.reorder(taskId, direction)
    fun pauseAll() = downloads.pauseAll()
    fun resumeAll() = downloads.resumeAll()
    fun cancelAll() = downloads.cancelAll()

    fun cancelQueued(taskIds: List<String>) {
        taskIds.forEach { remove(it, deleteFile = false) }
    }

    fun clearHistory() {
        scope.launch {
            tasks.clearHistory()
            messages.showRes(R.string.ui_download_history_cleared)
        }
    }

    fun clearLogs() {
        scope.launch {
            tasks.clearLogs()
            messages.showRes(R.string.ui_logs_cleared)
        }
    }

    fun clearTaskLogs(taskId: String) {
        scope.launch {
            tasks.clearTaskLogs(taskId)
            messages.showRes(R.string.ui_task_log_cleared)
        }
    }
}
