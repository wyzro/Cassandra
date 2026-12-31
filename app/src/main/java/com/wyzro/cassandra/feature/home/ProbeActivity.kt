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
    private val solverTokenPattern = Regex("""\b(?:jsc|ejs)\b""")
    private val searchPrefixPattern = Regex(
        """(?i)^(ytsearch|ytmusicsearch|scsearch|ytsearchdate|bilisearch|nicosearch)\d*:""",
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

        // Cookie, PO token, and gate lines are evidence stages;
        // only the kind is kept, never a value from the line.
        evidenceActivity(line)?.let { return it }
        if (secretPattern.containsMatchIn(line)) return null

        resolvedActivity(line)?.let { return it }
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

    /**
     * Only an explicit solved/resolved line counts as evidence;
     * the resolved stage is never inferred or timed. A captcha is
     * only named when the line itself says captcha; a JavaScript
     * challenge is not a captcha.
     */
    private fun evidenceActivity(line: String): ProbeActivity? {
        val lower = line.lowercase()
        val cookie = "cookie" in lower
        val rejected = ("cookies are no longer valid" in lower) ||
            (cookie && listOf("invalid", "expired", "rejected")
                .any { it in lower })
        val poToken = listOf("po token", "po_token", "potoken")
            .any { it in lower } &&
            listOf("fetch", "generat", "request", "provider")
                .any { it in lower }
        val rateLimit = listOf(
            "rate limit",
            "too many requests",
            "http error 429",
        ).any { it in lower }
        val ageGate = listOf(
            "age-restricted",
            "age restricted",
            "confirm your age",
        ).any { it in lower }
        val loginGate = listOf(
            "sign in to confirm",
            "login required",
            "log in required",
            "authentication required",
        ).any { it in lower }
        return when {
            rejected -> ProbeActivity(ProbeActivityKind.COOKIE_REJECTED)
            cookie && ("valid" in lower || "accepted" in lower) ->
                ProbeActivity(ProbeActivityKind.COOKIE_VALID)
            poToken -> ProbeActivity(ProbeActivityKind.PO_TOKEN)
            rateLimit -> ProbeActivity(ProbeActivityKind.RATE_LIMIT)
            ageGate -> ProbeActivity(ProbeActivityKind.AGE_GATE)
            loginGate -> ProbeActivity(ProbeActivityKind.LOGIN_GATE)
            else -> null
        }
    }

    private fun resolvedActivity(line: String): ProbeActivity? {
        val lower = line.lowercase()
        val solved = "solved" in lower || "resolved" in lower ||
            "passed" in lower
        if (!solved) return null
        return when {
            "captcha" in lower ->
                ProbeActivity(ProbeActivityKind.CAPTCHA_RESOLVED)
            "challenge" in lower || solverTokenPattern.containsMatchIn(lower) ||
                "n-sig" in lower || "nsig" in lower ->
                ProbeActivity(ProbeActivityKind.CHALLENGE_RESOLVED)
            else -> null
        }
    }

    private fun challengeActivity(line: String): ProbeActivity? {
        val lower = line.lowercase()
        if ("captcha" in lower) {
            return ProbeActivity(ProbeActivityKind.CAPTCHA)
        }
        val runtime = when {
            "quickjs" in lower -> "QuickJS"
            "deno" in lower -> "Deno"
            "bun" in lower -> "Bun"
            "node" in lower -> "Node"
            else -> ""
        }
        val isChallenge = solverTokenPattern.containsMatchIn(lower) ||
            "js challenge" in lower ||
            "javascript challenge" in lower ||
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
 * The single current stage. Only the latest displayable stage is
 * kept; stages that read as the same human phrase collapse so the
 * line never restarts its transition for an equivalent update, and
 * engine or cookie stages are never shown. Every field is
 * sanitized before it can be displayed.
 */
internal object ProbeActivityLog {
    const val MAX_LINES = 1
    const val MAX_FIELD_CHARS = 64
    private const val MAX_SANITIZE_CHARS = 512

    private val ansiPattern = Regex("\u001B\\[[0-9;]*[A-Za-z]")
    private val urlPattern = Regex("""(?i)\b(?:https?|socks4a?|socks5h?|ftp)://[^\s]+""")
    private val longTokenPattern = Regex("""[A-Za-z0-9_+/=-]{40,}""")

    /** Stages that read as one phrase share a group. */
    private fun displayGroup(kind: ProbeActivityKind): ProbeActivityKind =
        kind

    fun append(
        existing: List<ProbeActivity>,
        activity: ProbeActivity,
    ): List<ProbeActivity> {
        if (activity.kind == ProbeActivityKind.ENGINE) {
            return existing
        }
        // Validated technical tokens only: extractor, host, count,
        // language, profile label. Sanitized before display.
        val clean = ProbeActivity(
            kind = activity.kind,
            primary = sanitizeField(activity.primary),
            secondary = sanitizeField(activity.secondary),
        )
        val current = existing.lastOrNull()
        if (current != null &&
            displayGroup(current.kind) == displayGroup(clean.kind) &&
            current.primary == clean.primary &&
            current.secondary == clean.secondary
        ) {
            return existing
        }
        return listOf(clean)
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

    /** Opening stage for a link being resolved. */
    fun resolving(url: String): ProbeActivity? {
        val host = sanitizeField(Urls.displayHost(url))
        if (host.isBlank()) return null
        return ProbeActivity(ProbeActivityKind.RESOLVING, primary = host)
    }
}
