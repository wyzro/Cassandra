package com.wyzro.cassandra.core.model

/**
 * Source, stage, and severity for one task log line, encoded in the
 * existing level column as `source|stage|severity` so old rows stay
 * readable without a schema change.
 */
data class LogLabel(
    val source: String,
    val stage: String,
    val severity: String,
) {
    fun encode(): String = "$source|$stage|$severity"

    companion object {
        fun parse(level: String, message: String = ""): LogLabel {
            val parts = level.lowercase().split("|")
            if (parts.size == 3 && parts.all { it.isNotBlank() }) {
                return LogLabel(parts[0], parts[1], parts[2])
            }
            return when (level.lowercase()) {
                "engine" -> classifyEngineLine(message)
                "error" -> LogLabel("app", "download", "error")
                "warning" -> LogLabel("app", "download", "warning")
                else -> LogLabel("app", "download", "info")
            }
        }

        fun app(stage: String, severity: String = "info"): LogLabel =
            LogLabel("app", stage, severity)

        /** Classifies one raw yt-dlp/ffmpeg/aria2c output line. */
        fun classifyEngineLine(line: String): LogLabel {
            val lower = line.lowercase()
            val severity = when {
                "error" in lower || "failed" in lower || "traceback" in lower -> "error"
                "warning" in lower || "warn" in lower -> "warning"
                else -> "info"
            }
            val source = when {
                "[ffmpeg]" in lower || "merging formats" in lower ||
                    "ffmpeg" in lower -> "ffmpeg"
                "aria2" in lower || "[#".let { it in line } -> "aria2c"
                else -> "yt-dlp"
            }
            val stage = when {
                "merging" in lower || "post-process" in lower ||
                    "postprocess" in lower || "[ffmpeg]" in lower ||
                    "converting" in lower || "embedding" in lower ||
                    "adding metadata" in lower || "fixup" in lower -> "post"
                "[download]" in lower || "downloading" in lower ||
                    "%" in line || "eta" in lower -> "download"
                "extracting" in lower || "extractor" in lower ||
                    "webpage" in lower || "player" in lower ||
                    "formats" in lower -> "probe"
                "sponsorblock" in lower || "subtitle" in lower ||
                    "thumbnail" in lower || "chapter" in lower -> "post"
                else -> "download"
            }
            return LogLabel(source, stage, severity)
        }
    }
}
