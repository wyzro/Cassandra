package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.EngineProgress

object ProgressParser {
    private val percentPattern = Regex("""(\d+(?:\.\d+)?)%""")

    fun parse(line: String, previous: EngineProgress): EngineProgress? {
        val trimmed = line.trim()
        if (trimmed.startsWith(CommandBuilder.PROGRESS_PREFIX)) {
            val values = trimmed.removePrefix(CommandBuilder.PROGRESS_PREFIX).split('|')
            val downloaded = values.getOrNull(0)?.toLongOrNull() ?: previous.downloadedBytes
            // A new stream restarts the byte counter; the previous
            // stream's total no longer describes progress.
            val streamSwitched = downloaded < previous.downloadedBytes
            val total = values.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 }
                ?: values.getOrNull(2)?.toLongOrNull()?.takeIf { it > 0 }
                ?: if (streamSwitched) 0 else previous.totalBytes
            // NA means yt-dlp currently has no speed/ETA sample; showing
            // the previous stream's values would be stale.
            val speed = values.getOrNull(3)?.toDoubleOrNull()?.toLong() ?: 0
            val eta = values.getOrNull(4)?.toLongOrNull() ?: 0
            val fragmentIndex = values.getOrNull(5)?.toLongOrNull() ?: 0
            val fragmentCount = values.getOrNull(6)?.toLongOrNull() ?: 0
            val percent = when {
                total > 0 ->
                    (downloaded.toDouble() / total.toDouble() * 100.0).toFloat()
                fragmentCount > 0 ->
                    (fragmentIndex.toDouble() / fragmentCount.toDouble() * 100.0).toFloat()
                streamSwitched -> 0f
                else -> previous.percent
            }.let { computed ->
                // Within one stream progress never moves backwards;
                // a stale library callback must not rewind the UI.
                if (streamSwitched) computed else maxOf(computed, previous.percent)
            }
            return previous.copy(
                phase = DownloadPhase.DOWNLOADING,
                percent = percent.coerceIn(0f, 100f),
                downloadedBytes = downloaded,
                totalBytes = total,
                speedBytesPerSecond = speed,
                etaSeconds = eta,
                message = "Downloading",
            )
        }

        val lower = trimmed.lowercase()
        val phase = when {
            "merging formats" in lower ||
                ("merging" in lower && "ffmpeg" in lower) -> DownloadPhase.MERGING
            "extracting audio" in lower || "extractaudio" in lower -> DownloadPhase.EXTRACTING_AUDIO
            "embedding" in lower || "embedthumbnail" in lower || "embedsubtitle" in lower -> DownloadPhase.EMBEDDING
            "post-process" in lower || "postprocess" in lower || "[ffmpeg]" in lower -> DownloadPhase.POST_PROCESSING
            "downloading video" in lower -> DownloadPhase.DOWNLOADING_VIDEO
            "downloading audio" in lower -> DownloadPhase.DOWNLOADING_AUDIO
            "downloading fragment" in lower -> DownloadPhase.DOWNLOADING_FRAGMENTS
            "[download]" in lower -> DownloadPhase.DOWNLOADING
            else -> null
        } ?: return null

        val percent = percentPattern.find(trimmed)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        return previous.copy(
            phase = phase,
            percent = percent?.coerceIn(0f, 100f)
                ?.let { maxOf(it, previous.percent) } ?: previous.percent,
            message = when (phase) {
                DownloadPhase.MERGING -> "Merging streams"
                DownloadPhase.EXTRACTING_AUDIO -> "Extracting audio"
                DownloadPhase.EMBEDDING -> "Embedding metadata"
                DownloadPhase.POST_PROCESSING -> "Post-processing"
                DownloadPhase.DOWNLOADING_VIDEO -> "Downloading video"
                DownloadPhase.DOWNLOADING_AUDIO -> "Downloading audio"
                DownloadPhase.DOWNLOADING_FRAGMENTS -> "Downloading fragments"
                else -> "Downloading"
            },
        )
    }
}
