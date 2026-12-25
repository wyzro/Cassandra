package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary

enum class DownloadStatusFilter { ALL, ACTIVE, PAUSED, COMPLETED, FAILED }
enum class DownloadTypeFilter { ALL, VIDEO, AUDIO, SUBTITLES, OTHER }
enum class DownloadSort { NEWEST, OLDEST, NAME, SIZE }

data class DownloadsFilterState(
    val status: DownloadStatusFilter = DownloadStatusFilter.ALL,
    val type: DownloadTypeFilter = DownloadTypeFilter.ALL,
    val source: String = "",
    val sort: DownloadSort = DownloadSort.NEWEST,
) {
    val isActive: Boolean
        get() = status != DownloadStatusFilter.ALL ||
            type != DownloadTypeFilter.ALL ||
            source.isNotBlank() ||
            sort != DownloadSort.NEWEST
}

object DownloadsFilter {
    fun sources(tasks: List<TaskSummary>): List<String> =
        tasks.map { it.extractor.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()

    fun typeOf(task: TaskSummary): DownloadTypeFilter {
        val mime = task.outputMimeType.lowercase()
        val name = task.outputName.lowercase()
        return when {
            mime.startsWith("video/") || name.endsWithAny(".mp4", ".mkv", ".webm", ".mov") ->
                DownloadTypeFilter.VIDEO
            mime.startsWith("audio/") || name.endsWithAny(".mp3", ".m4a", ".opus", ".ogg", ".flac", ".wav") ->
                DownloadTypeFilter.AUDIO
            mime.contains("subtitle") || name.endsWithAny(".srt", ".vtt", ".ass") ->
                DownloadTypeFilter.SUBTITLES
            task.phase.name.contains("AUDIO") -> DownloadTypeFilter.AUDIO
            task.phase.name.contains("VIDEO") -> DownloadTypeFilter.VIDEO
            else -> DownloadTypeFilter.OTHER
        }
    }

    fun apply(
        tasks: List<TaskSummary>,
        query: String,
        filter: DownloadsFilterState,
    ): List<TaskSummary> {
        val cleanQuery = query.trim()
        val filtered = tasks.filter { task ->
            (cleanQuery.isBlank() ||
                task.title.contains(cleanQuery, ignoreCase = true) ||
                task.url.contains(cleanQuery, ignoreCase = true) ||
                task.extractor.contains(cleanQuery, ignoreCase = true)) &&
                statusMatches(task, filter.status) &&
                (filter.type == DownloadTypeFilter.ALL || typeOf(task) == filter.type) &&
                (filter.source.isBlank() ||
                    task.extractor.equals(filter.source, ignoreCase = true))
        }
        return when (filter.sort) {
            DownloadSort.NEWEST -> filtered.sortedWith(
                compareByDescending<TaskSummary> { it.updatedAtMillis }
                    .thenByDescending { it.createdAtMillis },
            )
            DownloadSort.OLDEST -> filtered.sortedWith(
                compareBy<TaskSummary> { it.createdAtMillis }
                    .thenBy { it.updatedAtMillis },
            )
            DownloadSort.NAME -> filtered.sortedBy { it.title.lowercase() }
            DownloadSort.SIZE -> filtered.sortedByDescending {
                maxOf(it.outputSizeBytes, it.totalBytes, it.downloadedBytes)
            }
        }
    }

    private fun statusMatches(task: TaskSummary, filter: DownloadStatusFilter): Boolean =
        when (filter) {
            DownloadStatusFilter.ALL -> true
            DownloadStatusFilter.ACTIVE -> task.status in setOf(
                TaskStatus.QUEUED,
                TaskStatus.SCHEDULED,
                TaskStatus.RUNNING,
                TaskStatus.PROBING,
                TaskStatus.CANCELING,
            )
            DownloadStatusFilter.PAUSED -> task.status in setOf(
                TaskStatus.PAUSED,
                TaskStatus.INTERRUPTED,
            )
            DownloadStatusFilter.COMPLETED -> task.status == TaskStatus.COMPLETED
            DownloadStatusFilter.FAILED -> task.status in setOf(
                TaskStatus.FAILED,
                TaskStatus.CANCELED,
            )
        }

    private fun String.endsWithAny(vararg suffixes: String): Boolean =
        suffixes.any { endsWith(it) }
}
