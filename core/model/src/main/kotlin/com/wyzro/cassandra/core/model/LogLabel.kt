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
                "error", "warning" ->
                    classifyAppLine(message, level.lowercase())
                else -> classifyAppLine(message)
            }
        }

        fun app(stage: String, severity: String = "info"): LogLabel =
            LogLabel("app", stage, severity)

        /** Classifies one app-written log line. */
        fun classifyAppLine(
            line: String,
            severity: String = "info",
        ): LogLabel = LogLabel("app", stageFor(line, severity), severity)

        /**
         * Verbose engine diagnostics with no user value. The encoding
         * banner mentions the error stream by name, so without this it
         * also classified as an error. Kept out of stored and shown
         * logs; real errors and warnings are never matched.
         */
        fun isVerboseNoise(line: String): Boolean {
            val lower = line.trim().lowercase()
            return lower.startsWith("[debug]") &&
                "encodings:" in lower
        }

        /** Classifies one raw yt-dlp/ffmpeg/aria2c output line. */
        fun classifyEngineLine(line: String): LogLabel {
            val lower = line.lowercase()
            val severity = when {
                lower.trimStart().startsWith("[debug]") -> "debug"
                "error" in lower || "failed" in lower || "traceback" in lower -> "error"
                "warning" in lower || "warn" in lower -> "warning"
                else -> "info"
            }
            val source = when {
                "[ffmpeg]" in lower || "merging formats" in lower ||
                    "ffmpeg" in lower -> "ffmpeg"
                "aria2" in lower || "[#" in line -> "aria2c"
                else -> "yt-dlp"
            }
            return LogLabel(source, stageFor(line, severity), severity)
        }

        /**
         * Stage for a log line. Post-processing wins over the probe
         * keywords it mentions ("Merging formats" is post, not probe),
         * probe wins over download ("Downloading webpage" is probe),
         * and setup lines such as cookie loading are not progress.
         * Unrecognized info lines are setup; unrecognized errors and
         * warnings keep the download stage of legacy rows.
         */
        private fun stageFor(line: String, severity: String): String {
            val lower = line.lowercase()
            return when {
                severity == "debug" -> "setup"
                "cookie" in lower -> "setup"
                "merging" in lower || "post-process" in lower ||
                    "postprocess" in lower || "[ffmpeg]" in lower ||
                    "converting" in lower || "embedding" in lower ||
                    "adding metadata" in lower || "fixup" in lower ||
                    "sponsorblock" in lower || "subtitle" in lower ||
                    "thumbnail" in lower || "chapter" in lower ||
                    "lyrics" in lower -> "post"
                "engine" in lower && "updat" in lower -> "engine"
                "publish" in lower || "saved" in lower ||
                    "completed" in lower -> "publish"
                "retry" in lower -> "retry"
                "probe" in lower || "metadata" in lower ||
                    "extracting" in lower || "extractor" in lower ||
                    "webpage" in lower || "player" in lower ||
                    "formats" in lower -> "probe"
                "download" in lower || "%" in line ||
                    "eta" in lower -> "download"
                severity == "error" || severity == "warning" -> "download"
                else -> "setup"
            }
        }
    }
}
