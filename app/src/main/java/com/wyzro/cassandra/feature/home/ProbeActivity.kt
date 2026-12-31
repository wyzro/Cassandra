package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.ProbeActivity
import com.wyzro.cassandra.feature.ProbeActivityKind

/**
 * Maps one raw yt-dlp probe output line to a displayable stage, or
 * null when the line is not a stage worth showing. This is an
 * allowlist: recognized lines contribute only a stage kind plus
 * validated tokens (extractor, host, count, language, runtime).
 * Raw text, file paths, signed URLs, headers, cookie and proxy
 * values, and tokens are never copied into the result, so a hostile
 * or verbose process line cannot leak through the ticker.
 */
internal object ProbeActivityParser {
    private const val MAX_PARSE_CHARS = 2_048

    private val ansiPattern = Regex("\u001B\\[[0-9;]*[A-Za-z]")
    private val bracketPattern = Regex("""^\[([A-Za-z0-9_.:-]+)]\s*(.*)$""")
    private val extractorPattern = Regex("""[A-Za-z][A-Za-z0-9_.-]{0,31}""")
    private val hostPattern = Regex("""[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?""")
    private val secretPattern = Regex(
        """(?i)cookie|authorization|proxy|password|passwd|secret|api[_-]?key|""" +
            """po[_-]?token|visitor[_-]?data|add-header|extractor-args|""" +
            """access[_-]?token|auth[_-]?token|bearer\s+\S+""",
    )
    private val retryPattern = Regex(
        """(?i)retrying(?:\s+in\s+[\d.]+\s*seconds?)?\s*(?:\((\d+)(?:\s*/\s*(\d+))?\))?""",
    )
    private val formatsPattern = Regex("""(?i)downloading\s+(\d+)\s+format""")
    private val playlistItemPattern = Regex(
        """(?i)downloading\s+item\s+(\d+)\s+of\s+(\d+)""",
    )
    private val playlistCountPattern = Regex(
        """(?i)downloading\s+(\d+)\s+(?:items|entries|videos)""",
    )
    private val subtitleLanguagePattern = Regex(
        """(?i)subtitles?\s*:\s*([a-z]{2,3}(?:-[A-Za-z0-9]{2,8})?)\b""",
    )
    private val searchPrefixPattern = Regex(
        """(?i)^(ytsearch|ytmusicsearch|scsearch|ytsearchdate)\d*:""",
    )

    fun parse(rawLine: String): ProbeActivity? {
        val line = ansiPattern.replace(rawLine.take(MAX_PARSE_CHARS), "")
            .trim()
        if (line.isEmpty() || line.startsWith("{") || line.startsWith("[{")) {
            return null
        }
        // Debug output can carry request headers and extractor
        // arguments; the probe never asks for it and it is never shown.
        if (line.startsWith("[debug]", ignoreCase = true)) return null

        val bracket = bracketPattern.matchEntire(line)
        val prefix = bracket?.groupValues?.get(1).orEmpty()
        val extractor = prefix.substringBefore(':')
            .takeIf { extractorPattern.matches(it) }
            .orEmpty()
        val rest = bracket?.groupValues?.get(2) ?: line
        val lower = rest.lowercase()

        // Resolving lines are handled before the secret guard: only
        // the validated extractor and host are kept, so a signed
        // query string on the target cannot leak through them.
        if (lower.startsWith("extracting url:")) {
            val target = rest.substringAfter(':').trim()
            return if (searchPrefixPattern.containsMatchIn(target) ||
                ":search" in prefix.lowercase()
            ) {
                ProbeActivity(ProbeActivityKind.SEARCH, primary = extractor)
            } else {
                ProbeActivity(
                    ProbeActivityKind.RESOLVING,
                    primary = extractor,
                    secondary = hostOf(target),
                )
            }
        }

        if (secretPattern.containsMatchIn(line)) return null

        challengeActivity(line)?.let { return it }

        retryPattern.find(line)?.let { match ->
            if ("retry" in line.lowercase()) {
                return ProbeActivity(
                    ProbeActivityKind.RETRY,
                    primary = match.groupValues[1],
                    secondary = match.groupValues[2],
                )
            }
        }

        formatsPattern.find(rest)?.let { match ->
            return ProbeActivity(
                ProbeActivityKind.FORMATS,
                primary = match.groupValues[1],
            )
        }
        playlistItemPattern.find(rest)?.let { match ->
            return ProbeActivity(
                ProbeActivityKind.PLAYLIST,
                primary = match.groupValues[1],
                secondary = match.groupValues[2],
            )
        }
        if ("downloading playlist" in lower) {
            return ProbeActivity(ProbeActivityKind.PLAYLIST)
        }
        playlistCountPattern.find(rest)?.let { match ->
            return ProbeActivity(
                ProbeActivityKind.PLAYLIST,
                secondary = match.groupValues[1],
            )
        }
        if ("search result" in lower || "search page" in lower) {
            return ProbeActivity(ProbeActivityKind.SEARCH, primary = extractor)
        }
        if (("subtitle" in lower || "caption" in lower) &&
            ("download" in lower || "writing" in lower || "fetching" in lower)
        ) {
            val language = subtitleLanguagePattern.find(rest)
                ?.groupValues?.get(1)
                ?.takeIf { it.lowercase() !in setOf("to", "for") }
                .orEmpty()
            return ProbeActivity(ProbeActivityKind.SUBTITLES, primary = language)
        }
        if ("chapter" in lower &&
            ("download" in lower || "writing" in lower || "fetching" in lower)
        ) {
            return ProbeActivity(ProbeActivityKind.CHAPTERS)
        }
        if ("thumbnail" in lower &&
            ("download" in lower || "writing" in lower || "fetching" in lower)
        ) {
            return ProbeActivity(ProbeActivityKind.THUMBNAIL)
        }
        if ("player" in lower || "client config" in lower ||
            "m3u8" in lower || "signature" in lower
        ) {
            if ("download" in lower || "fetching" in lower) {
                return ProbeActivity(ProbeActivityKind.PLAYER, primary = extractor)
            }
        }
        if ("webpage" in lower && "download" in lower) {
            return ProbeActivity(ProbeActivityKind.WEBPAGE, primary = extractor)
        }
        if (("metadata" in lower || "api json" in lower ||
                "extracting information" in lower) &&
            ("download" in lower || "fetching" in lower ||
                "extracting" in lower)
        ) {
            return ProbeActivity(ProbeActivityKind.METADATA, primary = extractor)
        }
        if (lower.startsWith("extracting") && extractor.isNotEmpty()) {
            return ProbeActivity(ProbeActivityKind.EXTRACTOR, primary = extractor)
        }
        return null
    }

    private fun challengeActivity(line: String): ProbeActivity? {
        val lower = line.lowercase()
        val runtime = when {
            "quickjs" in lower -> "QuickJS"
            "deno" in lower -> "Deno"
            "bun" in lower -> "Bun"
            "node" in lower -> "Node"
            else -> ""
        }
        val isChallenge = "jsc" in lower || "js challenge" in lower ||
            "javascript challenge" in lower || "ejs" in lower ||
            "n-sig" in lower || "nsig" in lower ||
            ("challenge" in lower && runtime.isNotEmpty()) ||
            ("solving" in lower && runtime.isNotEmpty())
        if (!isChallenge) return null
        return ProbeActivity(ProbeActivityKind.CHALLENGE, primary = runtime)
    }

    private fun hostOf(target: String): String {
        val host = Urls.displayHost(target)
            .substringBefore(':')
            .trim()
            .trimEnd('.')
        return host.takeIf {
            it.length in 3..253 && hostPattern.matches(it) && '.' in it
        }.orEmpty()
    }
}

/**
 * Bounded ticker history. Every field is sanitized before it can be
 * displayed, consecutive duplicates collapse, fast-moving counters
 * (playlist position, retry attempt) update their line in place, and
 * only the latest [MAX_LINES] stages are kept.
 */
internal object ProbeActivityLog {
    const val MAX_LINES = 6
    const val MAX_FIELD_CHARS = 64
    private const val MAX_SANITIZE_CHARS = 512

    private val ansiPattern = Regex("\u001B\\[[0-9;]*[A-Za-z]")
    private val urlPattern = Regex("""(?i)\b(?:https?|socks4a?|socks5h?|ftp)://[^\s]+""")
    private val longTokenPattern = Regex("""[A-Za-z0-9_+/=-]{40,}""")
    private val versionPattern = Regex("""[0-9][0-9A-Za-z.-]{0,31}""")

    fun append(
        existing: List<ProbeActivity>,
        activity: ProbeActivity,
    ): List<ProbeActivity> {
        val clean = activity.copy(
            primary = sanitizeField(activity.primary),
            secondary = sanitizeField(activity.secondary),
        )
        if (existing.lastOrNull() == clean) return existing
        val last = existing.lastOrNull()
        if (last != null && last.kind == clean.kind &&
            clean.kind in setOf(
                ProbeActivityKind.PLAYLIST,
                ProbeActivityKind.RETRY,
            )
        ) {
            return existing.dropLast(1) + clean
        }
        // The controller opens with the host it is resolving; the
        // process then names the extractor for the same host, possibly
        // after a cookie line. Merge them into one enriched line in
        // place instead of showing both.
        if (clean.kind == ProbeActivityKind.RESOLVING) {
            val index = existing.indexOfFirst { line ->
                line.kind == ProbeActivityKind.RESOLVING &&
                    (line.secondary == clean.secondary ||
                        line.secondary.isBlank() || clean.secondary.isBlank())
            }
            if (index >= 0) {
                val previous = existing[index]
                val merged = ProbeActivity(
                    ProbeActivityKind.RESOLVING,
                    primary = clean.primary.ifBlank { previous.primary },
                    secondary = clean.secondary.ifBlank { previous.secondary },
                )
                if (merged == previous) return existing
                return existing.toMutableList().also { it[index] = merged }
            }
        }
        // A bare process search line adds nothing over the source and
        // query line the controller already opened with.
        if (clean.kind == ProbeActivityKind.SEARCH &&
            clean.secondary.isBlank() &&
            existing.any {
                it.kind == ProbeActivityKind.SEARCH && it.secondary.isNotBlank()
            }
        ) {
            return existing
        }
        if (clean.kind == ProbeActivityKind.ENGINE ||
            clean.kind == ProbeActivityKind.COOKIE_PROFILE
        ) {
            val index = existing.indexOfFirst { it.kind == clean.kind }
            if (index >= 0) {
                if (existing[index] == clean) return existing
                return existing.toMutableList()
                    .also { it[index] = clean }
            }
        }
        return (existing + clean).takeLast(MAX_LINES)
    }

    fun appendAll(
        existing: List<ProbeActivity>,
        activities: Iterable<ProbeActivity>,
    ): List<ProbeActivity> =
        activities.fold(existing) { lines, activity -> append(lines, activity) }

    /**
     * One display field, safe to render: single line, no control or
     * ANSI sequences, URLs reduced to their host, secrets redacted
     * (a field that needed redaction is dropped entirely rather than
     * shown half-masked), long token-like runs dropped, and length
     * bounded with an ellipsis.
     */
    fun sanitizeField(value: String): String {
        var result = ansiPattern.replace(value.take(MAX_SANITIZE_CHARS), "")
            .map { if (it.isISOControl()) ' ' else it }
            .joinToString("")
        result = urlPattern.replace(result) { match ->
            Urls.displayHost(match.value)
        }
        result = Redaction.redact(result)
        if ("[redacted]" in result) return ""
        result = result.replace(Regex("""\s+"""), " ").trim()
        if (longTokenPattern.containsMatchIn(result)) return ""
        if (result.length > MAX_FIELD_CHARS) {
            result = result.take(MAX_FIELD_CHARS - 1).trimEnd() + "…"
        }
        return result
    }

    /** Engine stage from the version and JS runtime actually in use. */
    fun engine(version: String, jsRuntime: String): ProbeActivity =
        ProbeActivity(
            ProbeActivityKind.ENGINE,
            primary = version.trim().removePrefix("v")
                .takeIf { versionPattern.matches(it) }
                .orEmpty(),
            secondary = runtimeLabel(jsRuntime),
        )

    /** Bundled QuickJS is the default; other runtimes by name only. */
    fun runtimeLabel(jsRuntime: String): String =
        when (jsRuntime.trim().lowercase()) {
            "", "quickjs" -> "QuickJS"
            "deno" -> "Deno"
            "node" -> "Node"
            "bun" -> "Bun"
            else -> ""
        }

    fun resolving(url: String): ProbeActivity? {
        val host = sanitizeField(Urls.displayHost(url))
        if (host.isBlank()) return null
        return ProbeActivity(ProbeActivityKind.RESOLVING, secondary = host)
    }

    /** Profile name and site only; cookie values never enter here. */
    fun cookieProfile(label: String, siteKey: String): ProbeActivity =
        ProbeActivity(
            ProbeActivityKind.COOKIE_PROFILE,
            primary = label,
            secondary = siteKey,
        )
}
