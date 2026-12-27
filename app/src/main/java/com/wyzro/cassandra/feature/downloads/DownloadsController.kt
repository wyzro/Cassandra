package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.DuplicateGroup
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.MessageSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Queue/history projections and task actions, behind repository seams. */
class DownloadsController(
    private val scope: CoroutineScope,
    private val tasks: TaskRepository,
    private val downloads: DownloadGateway,
    private val messages: MessageSink,
    retentionDays: Flow<Int>,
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

    val taskListCounts: StateFlow<TaskListCounts> = tasks.taskListCounts()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), TaskListCounts())

    val storageInsights: StateFlow<StorageInsights> =
        combine(tasks.storageProjection(), retentionDays) { projection, days ->
            StorageInsights.from(projection, days, System.currentTimeMillis())
        }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), StorageInsights())

    val activeCount: StateFlow<Int> = tasks.activeCount()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    val activeQueueTasks: StateFlow<List<TaskSummary>> =
        tasks.activeQueueSummaries()
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyDerived: StateFlow<DownloadsDerived> = historyTasks
        .map { history ->
            val duplicates = LibraryInsights.duplicateGroups(history)
            DownloadsDerived(
                completed = history.filter { it.status == TaskStatus.COMPLETED },
                failed = history.filter {
                    it.status == TaskStatus.FAILED || it.status == TaskStatus.CANCELED
                },
                duplicateRemovable = duplicates.flatMap { it.removable },
                savedBytes = LibraryInsights.downloadedBytes(history),
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), DownloadsDerived())

    fun visibleTasks(
        queue: Boolean,
        search: String,
        filter: DownloadsFilterState,
    ): Flow<List<TaskSummary>> =
        (if (queue) queueTasks else historyTasks)
            .map { DownloadsFilter.apply(it, search, filter) }
            .flowOn(Dispatchers.Default)

    fun task(taskId: String): Flow<TaskDetailUi?> = tasks.observeTask(taskId)

    fun logs(taskId: String): Flow<List<TaskLogUi>> = tasks.observeLogs(taskId)

    suspend fun provenanceJson(taskId: String): String = tasks.provenanceJson(taskId)

    fun pause(taskId: String) = downloads.pause(taskId)
    fun resume(taskId: String) = downloads.resume(taskId)
    fun cancel(taskId: String) = downloads.cancel(taskId)
    fun retry(taskId: String) = downloads.retry(taskId)

    /** Queues a fresh copy of a finished download with the same spec. */
    fun downloadAgain(taskId: String) {
        scope.launch {
            val spec = tasks.observeTask(taskId).first()?.spec
            if (spec == null || spec.url.isBlank()) {
                messages.showRes(R.string.ui_no_supported_links_were_found)
                return@launch
            }
            try {
                downloads.enqueueNow(listOf(spec), 0, null, null)
                messages.showRes(R.string.home_queued)
            } catch (_: com.wyzro.cassandra.core.util.StorageBudgetExceededException) {
                messages.showRes(R.string.msg_storage_budget_reached)
            }
        }
    }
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

data class DownloadsDerived(
    val completed: List<TaskSummary> = emptyList(),
    val failed: List<TaskSummary> = emptyList(),
    val duplicateRemovable: List<TaskSummary> = emptyList(),
    val savedBytes: Long = 0,
)

data class StorageInsights(
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val downloadedBytes: Long = 0,
    val queuedEstimateBytes: Long = 0,
    val reclaimableBytes: Long = 0,
    val failedIds: List<String> = emptyList(),
    val retentionCandidates: List<TaskSummary> = emptyList(),
) {
    companion object {
        fun from(
            projection: StorageProjection,
            retentionDays: Int,
            nowMillis: Long,
        ): StorageInsights {
            val groups = LibraryInsights.duplicateGroups(
                projection.duplicateCandidates.map { it.toSummary() },
            )
            return StorageInsights(
                duplicateGroups = groups,
                downloadedBytes = projection.totals.downloadedBytes,
                queuedEstimateBytes = projection.totals.queuedEstimateBytes,
                reclaimableBytes = groups.sumOf { it.reclaimableBytes },
                failedIds = projection.failedIds,
                retentionCandidates = LibraryInsights.retentionCandidates(
                    projection.completedRows.map { it.toSummary() },
                    retentionDays,
                    nowMillis,
                ),
            )
        }

        private fun StorageCompletedRow.toSummary(): TaskSummary = TaskSummary(
            id = id,
            url = url,
            title = title,
            extractor = extractor,
            mediaId = mediaId,
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            outputSizeBytes = outputSizeBytes,
            createdAtMillis = completedAtMillis,
            updatedAtMillis = completedAtMillis,
            completedAtMillis = completedAtMillis,
        )
    }
}
