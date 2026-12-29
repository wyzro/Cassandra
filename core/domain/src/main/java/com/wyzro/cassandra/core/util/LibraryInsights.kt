package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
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
            compareBy<TaskSummary> { it.outputSizeBytes + it.sidecarBytes }
                .thenBy { it.completedAtMillis },
        ) ?: tasks.first()

    val removable: List<TaskSummary>
        get() = tasks.filter { it.id != keep.id }

    val reclaimableBytes: Long
        get() = removable.sumOf { it.outputSizeBytes + it.sidecarBytes }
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
        // Same media in a different mode or format is a different
        // download the user asked for, not a duplicate copy.
        val variant = listOf(task.downloadMode, task.formatKey)
            .filter { it.isNotBlank() }
            .joinToString("|")
        val identity = if (task.extractor.isNotBlank() && task.mediaId.isNotBlank()) {
            "${task.extractor.lowercase()}:${task.mediaId}"
        } else {
            normalizedUrlKey(task.url)
        }
        if (identity.isBlank()) return ""
        return if (variant.isBlank()) identity else "$identity|$variant"
    }

    /** Host, path, and meaningful query; tracking parameters dropped. */
    fun normalizedUrlKey(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return ""
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val path = uri.path.orEmpty().trimEnd('/')
        if (host.isBlank() || (path.isBlank() && uri.query.isNullOrBlank())) return ""
        val query = uri.query.orEmpty().split('&')
            .mapNotNull { part ->
                val name = part.substringBefore('=').lowercase()
                if (name.isBlank() || name in TRACKING_PARAMS ||
                    name.startsWith("utm_")
                ) {
                    null
                } else {
                    part
                }
            }
            .sorted()
            .joinToString("&")
        return if (query.isBlank()) "$host$path" else "$host$path?$query"
    }

    /**
     * Stable variant key for duplicate grouping. Every option that
     * changes the produced files belongs here, so a trimmed or
     * subtitled variant is never grouped with the plain download.
     */
    fun formatKey(options: DownloadOptions): String {
        val base = when {
            options.formatSelector.isNotBlank() ->
                "fmt:${options.formatSelector}"
            options.mode == DownloadMode.AUDIO ->
                "audio:${options.audioFormat.lowercase()}:" +
                    options.audioQuality
            options.mode == DownloadMode.VIDEO ->
                "video:${options.preset.name}:" +
                    options.mergeOutputFormat.lowercase()
            else -> options.mode.name.lowercase()
        }
        val variant = listOf(
            options.downloadSections,
            options.splitChapters.toString(),
            options.sponsorBlockMode.name,
            if (options.sponsorBlockMode.name == "OFF") {
                ""
            } else {
                options.sponsorBlockCategories
            },
            options.writeSubtitles.toString(),
            options.writeAutoSubtitles.toString(),
            options.embedSubtitles.toString(),
            options.burnSubtitles.toString(),
            if (options.writeSubtitles || options.embedSubtitles ||
                options.burnSubtitles
            ) {
                options.subtitleLanguages + ":" + options.subtitleFormat
            } else {
                ""
            },
            options.recodeVideo.lowercase(),
            options.remuxVideo.lowercase(),
            options.cropAspect.name,
            options.lyricsMode.name,
            options.customArguments,
        ).joinToString("|")
        return "$base|$variant"
    }

    private val TRACKING_PARAMS = setOf(
        "si", "feature", "fbclid", "gclid", "igshid", "ref", "spm",
    )

    fun downloadedBytes(tasks: List<TaskSummary>): Long {
        return tasks
            .filter { it.status == TaskStatus.COMPLETED && !it.outputMissing }
            .sumOf { it.outputSizeBytes + it.sidecarBytes }
    }

    fun queuedEstimateBytes(tasks: List<TaskSummary>): Long {
        return tasks
            .filter {
                it.status in setOf(
                    TaskStatus.QUEUED,
                    TaskStatus.RUNNING,
                    TaskStatus.PROBING,
                    TaskStatus.SCHEDULED,
                    TaskStatus.PAUSED,
                    TaskStatus.INTERRUPTED,
                )
            }
            .sumOf { task ->
                val expected = task.totalBytes.takeIf { it > 0 }
                    ?: task.estimatedBytes
                val onDisk = maxOf(task.downloadedBytes, task.partialBytes)
                (expected - onDisk).coerceAtLeast(0)
            }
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

    /** Preview estimate for one download; 0 when it cannot be known. */
    fun estimateDownloadBytes(
        metadata: MediaMetadata,
        options: DownloadOptions,
    ): Long = when {
        options.formatSelector.isNotBlank() -> {
            val selectedId = options.formatSelector
                .substringBefore('+').substringBefore('/')
            val selected = metadata.formats
                .firstOrNull { it.formatId == selectedId }
            when {
                selected == null -> 0L
                selected.isVideo && !selected.isAudio -> {
                    val audioId = options.formatSelector
                        .substringAfter('+', "")
                        .substringBefore('/')
                    val audio = metadata.formats
                        .firstOrNull { it.formatId == audioId }
                        ?: metadata.formats
                            .filter { it.isAudio && !it.isVideo }
                            .maxByOrNull { it.audioBitrateKbps }
                    selected.estimatedSizeBytes +
                        (audio?.estimatedSizeBytes ?: 0L)
                }
                else -> selected.estimatedSizeBytes
            }
        }
        options.mode == DownloadMode.VIDEO ->
            estimatePresetBytes(metadata.formats, options.preset)
        options.mode == DownloadMode.AUDIO -> estimateAudioBytes(
            metadata.formats,
            metadata.durationSeconds,
            options.audioFormat,
            options.audioQuality,
        )
        else -> 0L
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
        // yt-dlp audio quality is a VBR level from 0 (best) to 10
        // (worst), or an explicit bitrate such as 128K. A bare 0-10
        // value is a VBR level, never a bitrate in kbps.
        if (quality.endsWith("k")) {
            quality.removeSuffix("k").toLongOrNull()
                ?.let { return it.coerceIn(8, 1411) }
        }
        val numeric = quality.toLongOrNull()
        if (numeric != null && numeric > 10) {
            return numeric.coerceIn(8, 1411)
        }
        val vbr = (numeric ?: 0).toInt().coerceIn(0, 10)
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
