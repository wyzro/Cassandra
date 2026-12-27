package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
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

/** Thrown when a new enqueue would pass the storage budget. */
class StorageBudgetExceededException :
    IllegalStateException("Storage budget reached")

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

    /**
     * Honest audio output estimate. The download selector prefers a
     * source stream already in the requested container, so no
     * re-encode inflates the file; when conversion is unavoidable the
     * estimate follows the target quality instead of the source size.
     */
    fun estimateAudioBytes(
        formats: List<MediaFormat>,
        durationSeconds: Long,
        audioFormat: String,
        audioQuality: String,
    ): Long {
        val audioOnly = formats.filter { it.isAudio && !it.isVideo }
        val target = audioFormat.trim().lowercase()
        if (target.isBlank() || target == "best") {
            return audioOnly.maxByOrNull { it.audioBitrateKbps }
                ?.estimatedSizeBytes ?: 0
        }
        val matching = audioOnly
            .filter {
                it.extension.equals(target, ignoreCase = true) ||
                    (target == "opus" &&
                        it.audioCodec.contains("opus", ignoreCase = true))
            }
            .maxByOrNull { it.audioBitrateKbps }
        if (matching != null) {
            // No re-encode happens, so never quote a conversion
            // estimate; fall back to the source size when the
            // matching stream size is unknown.
            if (matching.estimatedSizeBytes > 0) {
                return matching.estimatedSizeBytes
            }
            if (matching.audioBitrateKbps > 0 && durationSeconds > 0) {
                return (durationSeconds * matching.audioBitrateKbps * 1000 / 8)
                    .toLong()
            }
            return audioOnly.maxByOrNull { it.audioBitrateKbps }
                ?.estimatedSizeBytes ?: 0
        }
        val source = audioOnly.maxByOrNull { it.audioBitrateKbps }
        val duration = durationSeconds.takeIf { it > 0 }
            ?: source?.let {
                if (it.audioBitrateKbps > 0 && it.estimatedSizeBytes > 0) {
                    (it.estimatedSizeBytes * 8 / (it.audioBitrateKbps * 1000)).toLong()
                } else {
                    0
                }
            } ?: 0
        if (duration <= 0) return source?.estimatedSizeBytes ?: 0
        val targetKbps = audioTargetKbps(target, audioQuality)
        return duration * targetKbps * 1000 / 8
    }

    private fun audioTargetKbps(audioFormat: String, audioQuality: String): Long {
        val quality = audioQuality.trim().lowercase()
        quality.removeSuffix("k").toLongOrNull()?.let { return it.coerceIn(8, 1411) }
        val vbr = quality.toIntOrNull()?.coerceIn(0, 10) ?: 0
        return when (audioFormat) {
            // Native AAC VBR quality 0 is far above typical source
            // bitrates; the estimate must say so instead of quoting
            // the smaller source stream.
            "m4a", "aac" -> listOf(448L, 384, 320, 256, 224, 192, 160, 128, 112, 96, 64)[vbr]
            "mp3" -> listOf(245L, 225, 190, 175, 165, 130, 115, 100, 85, 65, 45)[vbr]
            "opus" ->
                listOf(192L, 176, 160, 144, 128, 112, 96, 80, 64, 56, 48)[vbr]
            "ogg", "vorbis" ->
                listOf(224L, 192, 160, 144, 128, 112, 96, 80, 64, 56, 48)[vbr]
            // FLAC is lossless but compressed; WAV/ALAC near raw.
            "flac" -> 900
            "wav", "alac" -> 1411
            else -> 192
        }
    }

    /**
     * Storage budget decision for a new enqueue. The budget is a cap
     * on finished downloads plus the queued estimate; once reached,
     * new downloads are blocked and the queue already accepted keeps
     * running. Raising or turning off the budget is the override.
     */
    fun storageBudgetExceeded(
        budgetGb: Int,
        downloadedBytes: Long,
        queuedEstimateBytes: Long,
    ): Boolean {
        if (budgetGb <= 0) return false
        val budgetBytes = budgetGb.toLong() * 1024L * 1024L * 1024L
        return downloadedBytes + queuedEstimateBytes >= budgetBytes
    }
}
