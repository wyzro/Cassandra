package com.wyzro.cassandra.core.util

/**
 * Parsing and validation for yt-dlp `--download-sections` values.
 *
 * The stored form is one section per entry, separated by semicolons or
 * newlines. An entry starting with `*` is a time range such as
 * `*00:01:00-00:02:30`, `*90-120`, `*1:30-inf`, or `*-60-inf` (negative
 * timestamps count back from the end). Any other entry is a chapter
 * title pattern and is passed through unchanged.
 *
 * yt-dlp writes one file per section; it does not merge sections into a
 * single file. The command builder adds the section times to the output
 * name when several sections are requested so they cannot overwrite or
 * skip each other.
 */
object DownloadSections {
    data class TimeRange(
        val startSeconds: Double?,
        val endSeconds: Double?,
        val raw: String,
    )

    fun entries(value: String): List<String> = value
        .split(';', '\n')
        .map { it.trim() }
        .filter { it.isNotBlank() }

    /** Parsed time ranges; chapter patterns are skipped. */
    fun timeRanges(value: String): List<TimeRange> = entries(value)
        .filter { it.startsWith("*") }
        .mapNotNull { parseTimeRange(it) }

    fun validationError(value: String): String? {
        for (entry in entries(value)) {
            if (!entry.startsWith("*")) continue
            val range = parseTimeRange(entry)
                ?: return "Trim ranges must look like *00:01:00-00:02:30, " +
                    "separated by semicolons."
            val start = range.startSeconds
            val end = range.endSeconds
            if (start != null && end != null && start >= 0 && end >= 0 && end <= start) {
                return "Each trim range must end after it starts."
            }
        }
        return null
    }

    private fun parseTimeRange(entry: String): TimeRange? {
        val body = entry.removePrefix("*").trim()
        if (body == "from-url") return TimeRange(null, null, entry)
        // Split on the range dash, keeping a leading minus for
        // timestamps counted back from the end (for example *-60-inf).
        val dash = body.indexOf('-', startIndex = 1)
        if (dash <= 0) return null
        val start = parseTimestamp(body.substring(0, dash).trim()) ?: return null
        val endText = body.substring(dash + 1).trim()
        val end = if (endText.equals("inf", ignoreCase = true)) {
            null
        } else {
            parseTimestamp(endText) ?: return null
        }
        if (start.isInfinite()) return null
        return TimeRange(startSeconds = start, endSeconds = end, raw = entry)
    }

    /** Seconds for `90`, `1:30`, `01:02:03`, optionally negative. */
    fun parseTimestamp(value: String): Double? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val negative = text.startsWith("-")
        val parts = text.removePrefix("-").split(':')
        if (parts.size > 3) return null
        var total = 0.0
        for ((index, part) in parts.withIndex()) {
            val number = part.toDoubleOrNull() ?: return null
            if (number < 0) return null
            if (index > 0 && number >= 60) return null
            total = total * 60 + number
        }
        return if (negative) -total else total
    }
}
