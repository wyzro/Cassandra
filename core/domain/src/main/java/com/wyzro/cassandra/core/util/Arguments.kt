package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions

/**
 * Validation for user-supplied yt-dlp arguments.
 *
 * Custom arguments are checked against an allowlist of options with a typed
 * value schema. Anything not listed here is rejected, including options that
 * run commands, load configuration or plugins, choose downloaders or
 * postprocessors, read credentials, or write outside the download directory
 * Cassandra manages. Long options must match exactly, so abbreviations are
 * rejected as well, and short options are parsed the way yt-dlp parses them:
 * flag clusters (`-ixk`), attached values (`-fbest`), `=` values
 * (`--format=best`, `-f=best`), and separate values (`--format best`).
 */
object Arguments {
    private const val MAX_TOKENS = 128
    private const val MAX_TOKEN_LENGTH = 2_000
    private const val MAX_VALUE_LENGTH = 1_000

    fun tokenize(value: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var hasToken = false

        value.forEach { character ->
            when {
                escaped -> {
                    current.append(character)
                    escaped = false
                    hasToken = true
                }
                character == '\\' && quote != '\'' -> escaped = true
                quote != null && character == quote -> quote = null
                quote == null && (character == '\'' || character == '"') -> {
                    quote = character
                    hasToken = true
                }
                quote == null && character.isWhitespace() -> {
                    if (hasToken || current.isNotEmpty()) {
                        result += current.toString()
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(character)
                    hasToken = true
                }
            }
        }
        if (escaped) current.append('\\')
        if (hasToken || current.isNotEmpty()) result += current.toString()
        return result
    }

    /**
     * Returns an error message when [arguments] contains anything outside the
     * allowlist, or null when every argument is supported. When
     * [allowUrlPlaceholder] is set, a standalone `{url}` token is accepted as
     * the position where Cassandra inserts the download link.
     */
    fun validateCustomArguments(
        arguments: List<String>,
        allowUrlPlaceholder: Boolean = false,
    ): String? {
        if (arguments.size > MAX_TOKENS) {
            return "Custom arguments are limited to $MAX_TOKENS entries."
        }
        var index = 0
        while (index < arguments.size) {
            val token = arguments[index]
            if (token.length > MAX_TOKEN_LENGTH || token.any { it.isISOControl() }) {
                return "Custom arguments contain an entry that is too long or has control characters."
            }
            when {
                allowUrlPlaceholder && token == "{url}" -> index++
                token == "--" ->
                    return "Custom arguments cannot use \"--\"; Cassandra adds the link itself."
                token.startsWith("--") -> {
                    val equals = token.indexOf('=')
                    val name = if (equals >= 0) token.substring(0, equals) else token
                    val spec = longOptions[name]
                        ?: return unsupported(name)
                    if (spec.values.isEmpty()) {
                        if (equals >= 0) return "$name does not take a value."
                        index++
                    } else {
                        val attached = if (equals >= 0) token.substring(equals + 1) else null
                        val consumed = consumeValues(name, spec, attached, arguments, index)
                        if (consumed.error != null) return consumed.error
                        index += consumed.tokens
                    }
                }
                token.length > 1 && token.startsWith("-") -> {
                    var position = 1
                    var consumedTokens = 1
                    var error: String? = null
                    while (position < token.length && error == null) {
                        val short = token[position]
                        val name = shortOptions[short]
                        if (name == null) {
                            error = unsupported("-$short")
                            break
                        }
                        val spec = longOptions.getValue(name)
                        if (spec.values.isEmpty()) {
                            position++
                        } else {
                            val rest = token.substring(position + 1)
                                .removePrefix("=")
                            val attached = rest.ifEmpty { null }
                            val consumed = consumeValues(name, spec, attached, arguments, index)
                            error = consumed.error
                            consumedTokens = consumed.tokens
                            position = token.length
                        }
                    }
                    if (error != null) return error
                    index += consumedTokens
                }
                else ->
                    return "Custom arguments cannot include links or file paths. " +
                        "Cassandra adds the link itself."
            }
        }
        return null
    }


    fun validateNumericRanges(options: DownloadOptions): String? {
        fun range(
            label: String,
            value: Long,
            min: Long,
            max: Long,
            unit: String,
        ): String? = if (value in min..max) {
            null
        } else {
            "$label must be from $min to $max $unit."
        }
        return range(
            "aria2c connections",
            options.aria2cConnections.toLong(),
            1,
            16,
            "connections",
        ) ?: range(
            "Concurrent fragments",
            options.concurrentFragments.toLong(),
            1,
            16,
            "fragments",
        ) ?: range(
            "Socket timeout",
            options.socketTimeoutSeconds.toLong(),
            1,
            600,
            "seconds",
        ) ?: range("Retries", options.retries.toLong(), 0, 100, "retries")
            ?: range(
                "Fragment retries",
                options.fragmentRetries.toLong(),
                0,
                100,
                "retries",
            )
            ?: range(
                "Extractor retries",
                options.extractorRetries.toLong(),
                0,
                100,
                "retries",
            )
            ?: range(
                "File access retries",
                options.fileAccessRetries.toLong(),
                0,
                100,
                "retries",
            )
            ?: range(
                "Sleep requests",
                options.sleepRequestsSeconds.toLong(),
                0,
                3600,
                "seconds",
            )
            ?: range(
                "Sleep interval",
                options.sleepIntervalSeconds.toLong(),
                0,
                3600,
                "seconds",
            )
            ?: range(
                "Max sleep interval",
                options.maxSleepIntervalSeconds.toLong(),
                0,
                3600,
                "seconds",
            )
            ?: range(
                "Trim filename length",
                options.trimFilenames.toLong(),
                0,
                255,
                "characters",
            )
            ?: range(
                "Max downloads",
                options.maxDownloads.toLong(),
                0,
                10000,
                "downloads",
            )
            ?: range(
                "Skip after errors",
                options.skipPlaylistAfterErrors.toLong(),
                0,
                1000,
                "errors",
            )
            ?: range("Min views", options.minViews, 0, 1000000000, "views")
            ?: range("Max views", options.maxViews, 0, 1000000000, "views")
            ?: range("Age limit", options.ageLimit.toLong(), 0, 99, "years")
            ?: range(
                "Wait for video",
                options.waitForVideoSeconds.toLong(),
                0,
                86400,
                "seconds",
            )
            ?: if (
                options.maxSleepIntervalSeconds > 0 &&
                options.maxSleepIntervalSeconds < options.sleepIntervalSeconds
            ) {
                "Max sleep interval must be at least the sleep interval."
            } else if (
                options.maxViews > 0 && options.maxViews < options.minViews
            ) {
                "Max views must be at least min views."
            } else {
                null
            }
    }

    /** Form validation: numeric ranges plus stored-option safety rules. */
    fun validateFormOptions(options: DownloadOptions): String? =
        validateNumericRanges(options) ?: validateOptions(options)

    fun validateCustomArgumentText(
        text: String,
        allowUrlPlaceholder: Boolean = false,
    ): String? {
        if (text.isBlank()) return null
        return validateCustomArguments(tokenize(text), allowUrlPlaceholder)
    }

    /**
     * Validates every free-text option that reaches the yt-dlp command line,
     * so stored settings, templates, observed sources, and imported backups
     * are held to the same rules as freshly typed custom arguments.
     */
    fun validateOptions(options: DownloadOptions): String? {
        validateCustomArgumentText(options.customArguments)?.let { return it }
        validateCustomArgumentText(options.customCommand, allowUrlPlaceholder = true)
            ?.let { return it }
        validateExtractorArguments(options.extractorArguments)?.let { return it }
        validateJsRuntime(options.jsRuntime)?.let { return it }
        validateFilenameTemplate(options.filenameTemplate)?.let { return it }
        validatePoToken(options.poToken)?.let { return it }
        val musicFields = listOf(
            "Title" to options.metadataTitle,
            "Artist" to options.metadataArtist,
            "Album" to options.metadataAlbum,
        )
        for ((label, value) in musicFields) {
            if (value.length > 300 || value.any { it.isISOControl() }) {
                return "$label must be a single line of at most 300 characters."
            }
        }
        if (options.coverArtUrl.isNotBlank() &&
            !Urls.isValidCoverArtUrl(options.coverArtUrl)
        ) {
            return "Cover art must be an HTTPS image address without credentials."
        }
        DownloadSections.validationError(options.downloadSections)?.let { return it }
        if (options.burnSubtitles && options.mode != DownloadMode.VIDEO) {
            return "Burning subtitles is only available for video downloads."
        }
        if (options.burnSubtitles && options.subtitleLanguages.isBlank()) {
            return "Choose a subtitle language to burn into the video."
        }
        if (options.cropAspect != CropAspect.OFF &&
            options.mode != DownloadMode.VIDEO
        ) {
            return "Crop is only available for video downloads."
        }
        if (options.poToken.isNotBlank() &&
            (extractorTextSetsPoToken(options.extractorArguments) ||
                extractorTextSetsPoToken(options.customArguments) ||
                extractorTextSetsPoToken(options.customCommand))
        ) {
            return "Set the PO token either in the PO token field or in " +
                "extractor arguments, not both."
        }
        return null
    }

    /**
     * True when free-text extractor arguments already decide how PO
     * tokens are obtained (`youtube:po_token=...` or
     * `youtube:fetch_pot=...`), so no other source may be layered on.
     */
    fun extractorTextSetsPoToken(text: String): Boolean =
        PO_TOKEN_EXTRACTOR_ARG.containsMatchIn(text)

    /**
     * Manual PO tokens use yt-dlp's `CLIENT.CONTEXT+TOKEN` form, with
     * comma-separated entries for several clients. A legacy bare token
     * is accepted and normalized to `mweb.gvs+TOKEN` at command build
     * time. Clients and contexts are allowlisted, entries are length
     * bounded, and a client/context pair may appear only once.
     */
    fun validatePoToken(value: String): String? =
        if (value.isBlank() || normalizePoToken(value) != null) {
            null
        } else {
            "PO token must look like mweb.gvs+TOKEN, optionally " +
                "comma-separated for several clients."
        }

    /** Canonical `youtube:po_token` value, or null when blank/invalid. */
    fun normalizePoToken(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_PO_TOKEN_LENGTH) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
        val entries = trimmed.split(',')
        if (entries.size > MAX_PO_TOKEN_ENTRIES) return null
        if (entries.size == 1 && !isStructuredPoTokenEntry(entries.single())) {
            val raw = entries.single()
            return if (isPoTokenValue(raw)) "mweb.gvs+$raw" else null
        }
        val seen = mutableSetOf<String>()
        val normalized = mutableListOf<String>()
        for (entry in entries) {
            val plus = entry.indexOf('+')
            if (plus <= 0) return null
            val scope = entry.substring(0, plus).lowercase()
            val token = entry.substring(plus + 1)
            val parts = scope.split('.')
            if (parts.size != 2) return null
            if (parts[0] !in PO_TOKEN_CLIENTS || parts[1] !in PO_TOKEN_CONTEXTS) {
                return null
            }
            if (!seen.add(scope) || !isPoTokenValue(token)) return null
            normalized += "$scope+$token"
        }
        return normalized.joinToString(",")
    }

    private fun isStructuredPoTokenEntry(entry: String): Boolean {
        val plus = entry.indexOf('+')
        if (plus <= 0) return false
        return entry.substring(0, plus)
            .matches(Regex("[A-Za-z][A-Za-z0-9_]*\\.[A-Za-z]+"))
    }

    private fun isPoTokenValue(token: String): Boolean =
        token.length in MIN_PO_TOKEN_VALUE_LENGTH..MAX_PO_TOKEN_VALUE_LENGTH &&
            token.matches(PO_TOKEN_VALUE)

    fun validateExtractorArguments(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.length > MAX_VALUE_LENGTH || !trimmed.matches(EXTRACTOR_ARGUMENTS)) {
            return "Extractor arguments must look like youtube:player_client=default."
        }
        return null
    }

    fun validateJsRuntime(value: String): String? {
        val runtime = value.trim().lowercase()
        if (runtime.isEmpty() || runtime in JS_RUNTIMES) return null
        return "JavaScript runtime must be one of: ${JS_RUNTIMES.joinToString(", ")}."
    }

    fun validateFilenameTemplate(value: String): String? {
        val template = value.trim()
        if (template.isEmpty()) return null
        val invalid = template.length > MAX_VALUE_LENGTH ||
            template.any { it.isISOControl() } ||
            template.startsWith("/") ||
            template.startsWith("\\") ||
            template.contains('\\') ||
            template.split('/').any { it == ".." }
        return if (invalid) {
            "Filename template must stay inside the download folder."
        } else {
            null
        }
    }

    private fun unsupported(name: String): String =
        "Custom argument is not supported: $name. " +
            "Remove it or use the matching Cassandra option."

    private class Consumed(val tokens: Int, val error: String?)

    private fun consumeValues(
        name: String,
        spec: OptionSpec,
        attached: String?,
        arguments: List<String>,
        index: Int,
    ): Consumed {
        val values = mutableListOf<String>()
        var tokens = 1
        if (attached != null) values += attached
        while (values.size < spec.values.size) {
            val next = arguments.getOrNull(index + tokens)
            if (next == null || next == "{url}") {
                return Consumed(tokens, "$name needs a value: ${spec.values[values.size].description}.")
            }
            if (next.length > MAX_TOKEN_LENGTH || next.any { it.isISOControl() }) {
                return Consumed(
                    tokens,
                    "Custom arguments contain an entry that is too long or has control characters.",
                )
            }
            values += next
            tokens++
        }
        values.forEachIndexed { position, value ->
            val valueSpec = spec.values[position]
            if (!valueSpec.accepts(value)) {
                return Consumed(tokens, "Invalid value for $name: expected ${valueSpec.description}.")
            }
        }
        return Consumed(tokens, null)
    }

    private class ValueSpec(
        val description: String,
        val accepts: (String) -> Boolean,
    )

    private class OptionSpec(val values: List<ValueSpec>)

    private fun flag() = OptionSpec(emptyList())

    private fun option(value: ValueSpec) = OptionSpec(listOf(value))

    private fun text(description: String = "text", maxLength: Int = MAX_VALUE_LENGTH) =
        ValueSpec(description) { it.isNotBlank() && it.length <= maxLength }

    private fun intRange(min: Long, max: Long) =
        ValueSpec("a whole number from $min to $max") { value ->
            value.toLongOrNull()?.let { it in min..max } == true
        }

    private fun secondsRange(max: Double) =
        ValueSpec("seconds from 0 to ${max.toInt()}, or a range such as 1-5") { value ->
            val parts = value.split('-')
            parts.size in 1..2 && parts.all { part ->
                part.toDoubleOrNull()?.let { it in 0.0..max } == true
            }
        }

    private fun enumOf(vararg values: String): ValueSpec {
        val allowed = values.toSet()
        return ValueSpec("one of: ${values.joinToString(", ")}") {
            it.lowercase() in allowed
        }
    }

    private fun pattern(description: String, regex: Regex, allowEmpty: Boolean = false) =
        ValueSpec(description) { value ->
            (allowEmpty && value.isEmpty()) ||
                (value.length <= MAX_VALUE_LENGTH && value.matches(regex))
        }

    private val sizeValue = pattern(
        "a size such as 50K, 44.6M, or 10M",
        Regex("\\d+(\\.\\d+)?[KMGT]?(i?B)?", RegexOption.IGNORE_CASE),
    )

    private val date = ValueSpec("a date such as 20260131 or today-2weeks") { value ->
        val absolute = value.matches(Regex("\\d{8}")) &&
            value.substring(4, 6).toInt() in 1..12 &&
            value.substring(6, 8).toInt() in 1..31
        absolute || value.matches(
            Regex("(now|today|yesterday)(-\\d+(day|week|month|year)s?)?"),
        )
    }

    private val containers = enumOf(
        "mp4", "mkv", "webm", "flv", "ogg", "avi", "mov", "wmv",
        "aac", "aiff", "alac", "flac", "m4a", "m4b", "mka", "mp3",
        "oga", "opus", "vorbis", "wav",
    )

    private val sponsorCategories = pattern(
        "SponsorBlock categories such as sponsor,intro or all",
        Regex(
            "-?(all|default|sponsor|intro|outro|selfpromo|preview|interaction|" +
                "music_offtopic|poi_highlight|filler|chapter)" +
                "(,-?(all|default|sponsor|intro|outro|selfpromo|preview|interaction|" +
                "music_offtopic|poi_highlight|filler|chapter))*",
        ),
    )

    private val JS_RUNTIMES = listOf("quickjs", "deno", "node", "bun")

    private const val MAX_PO_TOKEN_LENGTH = 8_192
    private const val MAX_PO_TOKEN_ENTRIES = 8
    private const val MIN_PO_TOKEN_VALUE_LENGTH = 8
    private const val MAX_PO_TOKEN_VALUE_LENGTH = 4_096

    private val PO_TOKEN_VALUE = Regex("[A-Za-z0-9._~%\\-+/=]+")

    private val PO_TOKEN_EXTRACTOR_ARG =
        Regex("(?i)(^|[;:,\\s\"'])(po_token|fetch_pot)\\s*=")

    private val PO_TOKEN_CLIENTS = setOf(
        "web", "web_safari", "web_music", "web_creator", "web_embedded",
        "mweb", "android", "android_music", "android_embedded",
        "android_vr", "ios", "ios_music", "tv", "tv_embedded", "tv_music",
    )

    private val PO_TOKEN_CONTEXTS = setOf("gvs", "player", "subs")

    private val EXTRACTOR_ARGUMENTS = Regex(
        "[A-Za-z0-9_]+:[A-Za-z0-9_]+=[A-Za-z0-9_.,+\\-]+" +
            "([;,][A-Za-z0-9_]+=[A-Za-z0-9_.,+\\-]+)*",
    )

    private val longOptions: Map<String, OptionSpec> = buildMap {
        // Format selection and conversion.
        put("--format", option(text("a format selector such as bv*+ba/b")))
        put("--format-sort", option(text("format sort fields such as res:720,fps")))
        put("--format-sort-force", flag())
        put("--prefer-free-formats", flag())
        put("--check-formats", flag())
        put("--check-all-formats", flag())
        put("--no-check-formats", flag())
        put("--merge-output-format", option(containers))
        put("--remux-video", option(containers))
        put("--recode-video", option(containers))
        put("--extract-audio", flag())
        put(
            "--audio-format",
            option(enumOf("best", "aac", "alac", "flac", "m4a", "mp3", "opus", "vorbis", "wav")),
        )
        put(
            "--audio-quality",
            option(
                pattern(
                    "a quality from 0 to 10 or a bitrate such as 192K",
                    Regex("([0-9]|10)|\\d+[kKmM]"),
                ),
            ),
        )
        put("--keep-video", flag())
        put("--audio-multistreams", flag())
        put("--no-audio-multistreams", flag())
        put("--video-multistreams", flag())
        put("--no-video-multistreams", flag())
        put("--hls-use-mpegts", flag())
        put("--hls-prefer-native", flag())
        put("--hls-prefer-ffmpeg", flag())
        put("--fixup", option(enumOf("never", "warn", "detect_or_warn", "force")))
        put("--preset-alias", option(enumOf("mp3", "aac", "mp4", "mkv", "sleep")))

        // Subtitles, metadata, thumbnails, and sidecar files Cassandra publishes.
        put("--write-subs", flag())
        put("--no-write-subs", flag())
        put("--write-auto-subs", flag())
        put("--no-write-auto-subs", flag())
        put(
            "--sub-langs",
            option(pattern("subtitle languages such as en.*,ja", Regex("[A-Za-z0-9.*_,-]+"))),
        )
        put(
            "--sub-format",
            option(pattern("a subtitle format such as srt/best", Regex("[A-Za-z0-9/_+.-]+"))),
        )
        put("--convert-subs", option(enumOf("ass", "srt", "vtt", "lrc")))
        put("--embed-subs", flag())
        put("--no-embed-subs", flag())
        put("--write-thumbnail", flag())
        put("--write-all-thumbnails", flag())
        put("--embed-thumbnail", flag())
        put("--no-embed-thumbnail", flag())
        put("--convert-thumbnails", option(enumOf("jpg", "png", "webp", "none")))
        put("--write-description", flag())
        put("--write-info-json", flag())
        put("--clean-info-json", flag())
        put("--no-clean-info-json", flag())
        put("--write-comments", flag())
        put("--embed-info-json", flag())
        put("--embed-metadata", flag())
        put("--no-embed-metadata", flag())
        put("--embed-chapters", flag())
        put("--no-embed-chapters", flag())
        put("--write-playlist-metafiles", flag())
        put("--write-link", flag())
        put("--write-webloc-link", flag())
        put("--write-desktop-link", flag())
        put("--write-url-link", flag())
        put(
            "--parse-metadata",
            option(pattern("FROM:TO metadata syntax", Regex("[^:\\s][^:]*:.+"))),
        )
        put(
            "--replace-in-metadata",
            OptionSpec(
                listOf(
                    pattern("metadata fields such as title,uploader", Regex("[a-z][a-z0-9_,]*")),
                    text("a regular expression"),
                    ValueSpec("replacement text") { it.length <= MAX_VALUE_LENGTH },
                ),
            ),
        )
        put("--mark-watched", flag())
        put("--no-mark-watched", flag())

        // SponsorBlock and chapter handling.
        put("--sponsorblock-mark", option(sponsorCategories))
        put("--sponsorblock-remove", option(sponsorCategories))
        put("--no-sponsorblock", flag())
        put(
            "--sponsorblock-api",
            option(pattern("an https URL", Regex("https://[^\\s]+"))),
        )
        put("--sponsorblock-chapter-title", option(text("a chapter title template")))
        put("--split-chapters", flag())
        put("--remove-chapters", option(text("a chapter title regular expression")))
        put("--download-sections", option(text("a section such as *10:00-20:00")))
        put("--force-keyframes-at-cuts", flag())

        // Selection and filtering.
        put("--playlist-items", option(pattern(
            "a playlist selection such as 1:3,7,-5::2",
            Regex("-?\\d+(:-?\\d*){0,2}(,-?\\d+(:-?\\d*){0,2})*"),
        )))
        put("--playlist-start", option(intRange(-100_000, 100_000)))
        put("--playlist-end", option(intRange(-100_000, 100_000)))
        put("--playlist-reverse", flag())
        put("--playlist-random", flag())
        put("--lazy-playlist", flag())
        put("--max-downloads", option(intRange(1, 100_000)))
        put("--skip-playlist-after-errors", option(intRange(0, 1_000)))
        put("--date", option(date))
        put("--datebefore", option(date))
        put("--dateafter", option(date))
        put("--min-views", option(intRange(0, 1_000_000_000_000)))
        put("--max-views", option(intRange(0, 1_000_000_000_000)))
        put("--age-limit", option(intRange(0, 100)))
        put("--match-title", option(text("a title regular expression")))
        put("--reject-title", option(text("a title regular expression")))
        put("--match-filters", option(text("a match filter such as duration > 60")))
        put("--break-match-filters", option(text("a match filter such as duration > 60")))
        put("--break-on-existing", flag())
        put("--live-from-start", flag())
        put(
            "--wait-for-video",
            option(pattern("seconds, or a range such as 60-300", Regex("\\d{1,6}(-\\d{1,6})?"))),
        )

        // Network behavior.
        put(
            "--proxy",
            option(
                pattern(
                    "a proxy URL such as socks5://127.0.0.1:1080, or empty for no proxy",
                    Regex("(https?|socks4|socks5h?|socks5)://[^\\s]+"),
                    allowEmpty = true,
                ),
            ),
        )
        put("--force-ipv4", flag())
        put("--force-ipv6", flag())
        put("--limit-rate", option(sizeValue))
        put("--throttled-rate", option(sizeValue))
        put("--socket-timeout", option(intRange(1, 300)))
        put(
            "--source-address",
            option(pattern("an IP address", Regex("[0-9a-fA-F:.]+"))),
        )
        put("--user-agent", option(text("a user agent string")))
        put(
            "--referer",
            option(pattern("an http or https URL", Regex("https?://[^\\s]+"))),
        )
        put(
            "--add-header",
            option(pattern("a header such as Accept-Language: en-US", Regex("[A-Za-z0-9-]+:\\s*.+"))),
        )
        put("--geo-bypass", flag())
        put("--no-geo-bypass", flag())
        put(
            "--xff",
            option(
                pattern(
                    "a country code or IP range such as ID or 203.0.113.0/24",
                    Regex("[A-Za-z]{2}|[0-9a-fA-F:.]+(/\\d{1,3})?"),
                ),
            ),
        )
        put(
            "--impersonate",
            option(pattern("a target such as chrome", Regex("[A-Za-z0-9._-]+(:[A-Za-z0-9._-]+)?"))),
        )
        put("--http-chunk-size", option(sizeValue))
        put("--buffer-size", option(sizeValue))
        put("--resize-buffer", flag())
        put("--no-resize-buffer", flag())
        put("--concurrent-fragments", option(intRange(1, 32)))
        put("--abort-on-unavailable-fragments", flag())
        put("--no-abort-on-unavailable-fragments", flag())
        put(
            "--extractor-args",
            option(
                pattern(
                    "extractor arguments such as youtube:player_client=default",
                    EXTRACTOR_ARGUMENTS,
                ),
            ),
        )

        // Retries and pacing.
        put("--retries", option(intRange(0, 100)))
        put("--fragment-retries", option(intRange(0, 100)))
        put("--extractor-retries", option(intRange(0, 100)))
        put("--file-access-retries", option(intRange(0, 100)))
        put(
            "--retry-sleep",
            option(
                pattern(
                    "seconds, linear=START[:END[:STEP]], or exp=START[:END[:BASE]]",
                    Regex(
                        "((http|fragment|file_access|extractor):)?" +
                            "(\\d+(\\.\\d+)?|(linear|exp)=\\d+(:\\d+){0,2})",
                    ),
                ),
            ),
        )
        put("--sleep-requests", option(secondsRange(3_600.0)))
        put("--sleep-interval", option(secondsRange(3_600.0)))
        put("--max-sleep-interval", option(secondsRange(3_600.0)))
        put("--sleep-subtitles", option(secondsRange(3_600.0)))

        // File handling inside the directory Cassandra manages.
        put("--continue", flag())
        put("--no-continue", flag())
        put("--part", flag())
        put("--no-overwrites", flag())
        put("--force-overwrites", flag())
        put("--no-force-overwrites", flag())
        put("--restrict-filenames", flag())
        put("--no-restrict-filenames", flag())
        put("--windows-filenames", flag())
        put("--no-windows-filenames", flag())
        put("--trim-filenames", option(intRange(0, 255)))
        put("--no-mtime", flag())
        put("--keep-fragments", flag())
        put("--min-filesize", option(sizeValue))
        put("--max-filesize", option(sizeValue))

        // Reporting and error handling that cannot redirect output.
        put("--quiet", flag())
        put("--no-quiet", flag())
        put("--no-warnings", flag())
        put("--ignore-errors", flag())
        put("--abort-on-error", flag())
        put("--no-abort-on-error", flag())
        put("--no-netrc", flag())
    }

    private val shortOptions: Map<Char, String> = mapOf(
        'f' to "--format",
        'S' to "--format-sort",
        'x' to "--extract-audio",
        'k' to "--keep-video",
        'r' to "--limit-rate",
        'R' to "--retries",
        'N' to "--concurrent-fragments",
        'i' to "--ignore-errors",
        'w' to "--no-overwrites",
        'c' to "--continue",
        'q' to "--quiet",
        '4' to "--force-ipv4",
        '6' to "--force-ipv6",
        't' to "--preset-alias",
    )

}
