package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.PreflightException
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.withNumericRangesClamped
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Queue/history projections and task actions, behind repository seams. */
class DownloadsController(
    private val scope: CoroutineScope,
    private val tasks: TaskRepository,
    private val downloads: DownloadGateway,
    private val messages: MessageSink,
    retentionDays: Flow<Int>,
) {
    init {
        // Reconcile recorded sizes with disk, bounded per pass.
        scope.launch {
            try {
                tasks.verifyStoredOutputs()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                // Accounting refresh is best-effort.
            }
        }
    }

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

    // One shared subscription: progress ticks invalidate the task
    // table, and every extra projection collector would rerun its
    // aggregate queries on each tick.
    // Null until the first real projection: an empty placeholder
    // would flash zero totals and empty bulk-action lists.
    private val storageProjection: StateFlow<StorageProjection?> =
        tasks.storageProjection()
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    val storageInsights: StateFlow<StorageInsights> =
        combine(storageProjection.filterNotNull(), retentionDays) { projection, days ->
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

    val historyDerived: StateFlow<DownloadsDerived> = combine(
        historyTasks,
        storageProjection.filterNotNull(),
        taskListCounts,
    ) { history, projection, counts ->
        // Duplicates and saved bytes come from exact projections,
        // not the capped history list, so Downloads and Settings
        // always agree. Saved bytes cover visible history only;
        // Settings storage also counts incognito files on disk.
        val duplicates = LibraryInsights.duplicateGroups(
            projection.duplicateCandidates
                .filter { !it.incognito }
                .map { it.toSummary() },
        )
        DownloadsDerived(
            completed = history.filter { it.status == TaskStatus.COMPLETED },
            failed = history.filter {
                it.status == TaskStatus.FAILED || it.status == TaskStatus.CANCELED
            },
            duplicateRemovable = duplicates.flatMap { it.removable },
            savedBytes = counts.historySavedBytes,
            completedIds = projection.completedRows
                .filter { !it.incognito }
                .map { it.id },
            failedIds = projection.visibleFailedIds,
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), DownloadsDerived())

    fun visibleTasks(
        queue: Boolean,
        search: String,
        filter: DownloadsFilterState,
    ): Flow<List<TaskSummary>> =
        (if (queue) queueTasks else historyTasks)
            .map { DownloadsFilter.apply(it, search, filter) }
            .distinctUntilChanged()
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
                // A finished download stored by an older build may
                // carry numeric options outside today's ranges;
                // clamp them for the fresh copy instead of refusing.
                val clamped = spec.copy(
                    options = spec.options.withNumericRangesClamped(),
                )
                downloads.enqueueNow(listOf(clamped), 0, null, null)
                messages.showRes(R.string.home_queued)
            } catch (error: PreflightException) {
                messages.showRes(
                    com.wyzro.cassandra.ui.preflightMessageRes(error.reason),
                )
            } catch (_: com.wyzro.cassandra.core.util.StorageBudgetExceededException) {
                messages.showRes(R.string.msg_storage_budget_reached)
            } catch (error: IllegalArgumentException) {
                val message = error.message
                if (message.isNullOrBlank()) {
                    messages.showRes(R.string.msg_options_not_supported)
                } else {
                    messages.show(message)
                }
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
    /** Exact bulk-action ids, independent of the capped list. */
    val completedIds: List<String> = emptyList(),
    val failedIds: List<String> = emptyList(),
)

data class StorageInsights(
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val downloadedBytes: Long = 0,
    val queuedEstimateBytes: Long = 0,
    val partialBytes: Long = 0,
    val queuedUnknownCount: Int = 0,
    val missingIds: List<String> = emptyList(),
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
                partialBytes = projection.totals.partialBytes,
                queuedUnknownCount = projection.totals.queuedUnknownCount,
                missingIds = projection.missingIds,
                reclaimableBytes = groups.sumOf { it.reclaimableBytes } +
                    projection.totals.missingSidecarBytes,
                failedIds = projection.failedIds,
                retentionCandidates = LibraryInsights.retentionCandidates(
                    projection.completedRows
                        .filter { !it.outputMissing }
                        .map { it.toSummary() },
                    retentionDays,
                    nowMillis,
                ),
            )
        }
    }
}

private val specJsonParser = Json { ignoreUnknownKeys = true }

// Progress ticks re-emit storage projections; decoding the same spec
// repeatedly would waste the main savings of the projection design.
private val optionsCache =
    object : LinkedHashMap<String, com.wyzro.cassandra.core.model.DownloadOptions?>(
        64,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<
                String,
                com.wyzro.cassandra.core.model.DownloadOptions?,
                >?,
        ): Boolean = size > 256
    }

@Synchronized
private fun decodedOptions(
    specJson: String,
): com.wyzro.cassandra.core.model.DownloadOptions? {
    if (optionsCache.containsKey(specJson)) return optionsCache[specJson]
    val options = runCatching {
        specJsonParser.decodeFromString<DownloadSpec>(specJson).options
    }.getOrNull()
    optionsCache[specJson] = options
    return options
}

    internal fun StorageCompletedRow.toSummary(): TaskSummary {
        val options = specJson.takeIf { it.isNotBlank() }
            ?.let { decodedOptions(it) }
        return TaskSummary(
            id = id,
            url = url,
            title = title,
            extractor = extractor,
            mediaId = mediaId,
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            outputSizeBytes = outputSizeBytes,
            sidecarBytes = sidecarBytes,
            outputMissing = outputMissing,
            downloadMode = options?.mode?.name.orEmpty(),
            formatKey = options?.let { LibraryInsights.formatKey(it) }
                .orEmpty(),
            incognito = incognito,
            createdAtMillis = completedAtMillis,
            updatedAtMillis = completedAtMillis,
            completedAtMillis = completedAtMillis,
        )
    }
