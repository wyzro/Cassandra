package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.QualityPreset
import java.net.URI

data class DuplicateGroup(
    val key: String,
    val tasks: List<TaskSummary>,
) {
    val keep: TaskSummary
        get() = tasks.maxWithOrNull(
            compareBy<TaskSummary> { it.outputSizeBytes }
                .thenBy { it.completedAtMillis },
        ) ?: tasks.first()

    val removable: List<TaskSummary>
        get() = tasks.filter { it.id != keep.id }

    val reclaimableBytes: Long
        get() = removable.sumOf { it.outputSizeBytes }
}

object LibraryInsights {
    fun duplicateGroups(tasks: List<TaskSummary>): List<DuplicateGroup> {
        return tasks
            .filter { it.status == TaskStatus.COMPLETED }
            .groupBy { duplicateKey(it) }
            .filterKeys { it.isNotBlank() }
            .map { (key, group) -> DuplicateGroup(key, group) }
            .filter { it.tasks.size > 1 }
            .sortedByDescending { it.reclaimableBytes }
    }

    fun duplicateKey(task: TaskSummary): String {
        if (task.extractor.isNotBlank() && task.mediaId.isNotBlank()) {
            return "${task.extractor.lowercase()}:${task.mediaId}"
        }
        val uri = runCatching { URI(task.url) }.getOrNull() ?: return ""
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val path = uri.path.orEmpty().trimEnd('/')
        if (host.isBlank() || path.isBlank()) return ""
        return "$host$path"
    }

    fun downloadedBytes(tasks: List<TaskSummary>): Long {
        return tasks.filter { it.status == TaskStatus.COMPLETED }.sumOf { it.outputSizeBytes }
    }

    fun queuedEstimateBytes(tasks: List<TaskSummary>): Long {
        return tasks
            .filter { it.status in setOf(TaskStatus.QUEUED, TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.SCHEDULED, TaskStatus.PAUSED) }
            .sumOf { task -> (task.totalBytes - task.downloadedBytes).coerceAtLeast(0) }
    }

    fun retentionCandidates(
        tasks: List<TaskSummary>,
        retentionDays: Int,
        nowMillis: Long,
    ): List<TaskSummary> {
        if (retentionDays <= 0) return emptyList()
        val cutoff = nowMillis - retentionDays * 24L * 60L * 60L * 1000L
        return tasks.filter {
            it.status == TaskStatus.COMPLETED &&
                it.completedAtMillis in 1 until cutoff
        }
    }

    fun estimatePresetBytes(formats: List<MediaFormat>, preset: QualityPreset): Long {
        val heightCap = when (preset) {
            QualityPreset.P2160 -> 2160
            QualityPreset.P1440 -> 1440
            QualityPreset.P1080 -> 1080
            QualityPreset.P720 -> 720
            QualityPreset.P480, QualityPreset.DATA_SAVER -> 480
            QualityPreset.P360 -> 360
            else -> Int.MAX_VALUE
        }
        val video = formats
            .filter { it.isVideo && it.height in 1..heightCap && it.estimatedSizeBytes > 0 }
            .maxWithOrNull(
                compareBy<MediaFormat> { it.height }.thenBy { it.totalBitrateKbps },
            )
        val combined = formats
            .filter {
                it.isVideo && it.isAudio && it.height in 1..heightCap &&
                    it.estimatedSizeBytes > 0
            }
            .maxWithOrNull(
                compareBy<MediaFormat> { it.height }.thenBy { it.totalBitrateKbps },
            )
        if (video == null) return combined?.estimatedSizeBytes ?: 0
        if (video.isAudio) return video.estimatedSizeBytes
        val audio = formats
            .filter { it.isAudio && !it.isVideo && it.estimatedSizeBytes > 0 }
            .maxByOrNull { it.audioBitrateKbps }
        return video.estimatedSizeBytes + (audio?.estimatedSizeBytes ?: 0)
    }
}
