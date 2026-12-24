package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.util.Arguments
import java.io.File

data class CommandContext(
    val outputTemplate: String,
    val cookieFile: File? = null,
    val jsRuntimePath: String = "",
    val ffmpegPath: String = "",
    val aria2cPath: String = "",
)

object CommandBuilder {
    const val PROGRESS_PREFIX = "CASSANDRA_PROGRESS:"
    const val FILE_PREFIX = "CASSANDRA_FILE:"

    fun probeArguments(
        flatPlaylist: Boolean,
        cookieFile: File? = null,
        options: DownloadOptions = DownloadOptions(),
        jsRuntimePath: String = "",
    ): List<String> {
        val arguments = mutableListOf(
            "--ignore-config",
            "--no-colors",
            "--dump-single-json",
            "--skip-download",
            "--no-warnings",
            "--socket-timeout",
            options.socketTimeoutSeconds.coerceIn(5, 300).toString(),
        )
        if (flatPlaylist) {
            arguments += "--flat-playlist"
        } else {
            arguments += "--no-playlist"
        }
        addCommonNetworkArguments(arguments, options)
        addAuthenticationArguments(arguments, options, cookieFile)
        addRuntimeArguments(arguments, options, jsRuntimePath)
        return arguments
    }

    fun downloadArguments(spec: DownloadSpec, context: CommandContext): List<String> {
        val options = spec.options
        if (options.mode == DownloadMode.CUSTOM && options.customCommand.isNotBlank()) {
            val custom = Arguments.tokenize(options.customCommand)
                .filterNot { it == "{url}" || it == spec.url }
            Arguments.validateCustomArguments(custom)?.let { throw IllegalArgumentException(it) }
            val arguments = mutableListOf(
                "--ignore-config",
                "--no-colors",
                "--newline",
                "--no-playlist",
                "--progress",
                "--progress-template",
                "download:$PROGRESS_PREFIX%(progress.downloaded_bytes)s|%(progress.total_bytes)s|" +
                    "%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s|" +
                    "%(progress.fragment_index)s|%(progress.fragment_count)s",
                "--print",
                "after_move:$FILE_PREFIX%(filepath)s",
                "--output",
                context.outputTemplate,
                "--retries",
                options.retries.coerceIn(0, 100).toString(),
                "--fragment-retries",
                options.fragmentRetries.coerceIn(0, 100).toString(),
                "--socket-timeout",
                options.socketTimeoutSeconds.coerceIn(5, 300).toString(),
            )
            if (options.continueDownload) {
                arguments += "--continue"
            } else {
                arguments += "--no-continue"
            }
            arguments += "--part"
            addAuthenticationArguments(arguments, options, context.cookieFile)
            addRuntimeArguments(arguments, options, context.jsRuntimePath)
            arguments += custom
            return arguments
        }

        val playlistActive = options.playlistReverse || options.playlistRandom ||
            options.playlistItems.isNotBlank() || options.lazyPlaylist ||
            options.writePlaylistMetafiles
        val arguments = mutableListOf(
            "--ignore-config",
            "--no-colors",
            "--newline",
            if (playlistActive) "--yes-playlist" else "--no-playlist",
            "--progress",
            "--progress-template",
            "download:$PROGRESS_PREFIX%(progress.downloaded_bytes)s|%(progress.total_bytes)s|" +
                "%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s|%(progress.fragment_index)s|" +
                "%(progress.fragment_count)s",
            "--print",
            "after_move:$FILE_PREFIX%(filepath)s",
            "--output",
            context.outputTemplate,
            "--retries",
            options.retries.coerceIn(0, 100).toString(),
            "--fragment-retries",
            options.fragmentRetries.coerceIn(0, 100).toString(),
            "--socket-timeout",
            options.socketTimeoutSeconds.coerceIn(5, 300).toString(),
            "--concurrent-fragments",
            options.concurrentFragments.coerceIn(1, 32).toString(),
        )

        if (options.continueDownload) {
            arguments += "--continue"
        } else {
            arguments += "--no-continue"
        }
        arguments += "--part"
        if (options.forceOverwrites) {
            arguments += "--force-overwrites"
        } else if (options.noOverwrites) {
            arguments += "--no-overwrites"
        }
        if (options.restrictFilenames) arguments += "--restrict-filenames"
        if (options.windowsFilenames) arguments += "--windows-filenames"
        if (options.noMtime) arguments += "--no-mtime"
        if (options.keepFragments) arguments += "--keep-fragments"
        if (options.minFileSize.isNotBlank()) {
            arguments += listOf("--min-filesize", validSize(options.minFileSize, "Minimum file size"))
        }
        if (options.maxFileSize.isNotBlank()) {
            arguments += listOf("--max-filesize", validSize(options.maxFileSize, "Maximum file size"))
        }
        if (options.trimFilenames > 0) {
            arguments += listOf("--trim-filenames", options.trimFilenames.coerceIn(20, 255).toString())
        }

        val selector = formatSelector(options)
        if (selector.isNotBlank()) {
            arguments += listOf("--format", selector)
        }
        if (options.formatSort.isNotBlank()) {
            arguments += listOf("--format-sort", options.formatSort.trim())
            if (options.formatSortForce) arguments += "--format-sort-force"
        }
        if (options.preferFreeFormats) arguments += "--prefer-free-formats"
        when (options.checkFormatsMode.trim().lowercase()) {
            "" -> Unit
            "selected" -> arguments += "--check-formats"
            "all" -> arguments += "--check-all-formats"
            else -> throw IllegalArgumentException("Check formats must be selected or all")
        }
        if (options.hlsUseMpegts) arguments += "--hls-use-mpegts"

        when (options.mode) {
            DownloadMode.VIDEO -> {
                if (options.mergeOutputFormat.isNotBlank()) {
                    arguments += listOf("--merge-output-format", options.mergeOutputFormat.trim())
                }
                if (options.remuxVideo.isNotBlank()) {
                    arguments += listOf("--remux-video", options.remuxVideo.trim())
                }
                if (options.recodeVideo.isNotBlank()) {
                    arguments += listOf("--recode-video", options.recodeVideo.trim())
                }
                if (options.audioMultistreams) arguments += "--audio-multistreams"
                if (options.videoMultistreams) arguments += "--video-multistreams"
            }
            DownloadMode.AUDIO -> {
                arguments += "--extract-audio"
                if (options.audioFormat.isNotBlank() && options.audioFormat != "best") {
                    arguments += listOf("--audio-format", options.audioFormat.trim())
                }
                if (options.audioQuality.isNotBlank()) {
                    arguments += listOf("--audio-quality", options.audioQuality.trim())
                }
                if (options.audioMultistreams) arguments += "--audio-multistreams"
                if (options.keepVideo) arguments += "--keep-video"
            }
            DownloadMode.SUBTITLES -> {
                arguments += "--skip-download"
            }
            DownloadMode.CUSTOM -> Unit
        }

        addSelectionArguments(arguments, options)
        addSubtitleArguments(arguments, options)
        addMetadataArguments(arguments, options)
        addSponsorBlockArguments(arguments, options)
        addSectionArguments(arguments, options)
        addCommonNetworkArguments(arguments, options)
        addAuthenticationArguments(arguments, options, context.cookieFile)
        addRuntimeArguments(arguments, options, context.jsRuntimePath)

        // The Room download archive is the single archive owner: dedupe
        // happens transactionally at enqueue, so yt-dlp never reads or
        // writes a shared archive file (which could skip a download
        // without producing output when the two diverged).
        if (options.matchFilters.isNotBlank()) {
            arguments += listOf("--match-filters", options.matchFilters.trim())
        }
        if (options.breakMatchFilters.isNotBlank()) {
            arguments += listOf("--break-match-filters", options.breakMatchFilters.trim())
        }
        if (options.ageLimit > 0) {
            arguments += listOf("--age-limit", options.ageLimit.toString())
        }
        if (options.liveFromStart) arguments += "--live-from-start"
        if (options.waitForVideoSeconds > 0) {
            arguments += listOf("--wait-for-video", options.waitForVideoSeconds.toString())
        }
        if (options.useAria2c) {
            arguments += listOf(
                "--downloader",
                "libaria2c.so",
                "--downloader-args",
                "aria2c:-x ${options.aria2cConnections.coerceIn(1, 16)} " +
                    "-s ${options.aria2cConnections.coerceIn(1, 16)} -k 1M --summary-interval=1",
            )
        }
        if (options.customArguments.isNotBlank()) {
            val custom = Arguments.tokenize(options.customArguments)
            Arguments.validateCustomArguments(custom)?.let { throw IllegalArgumentException(it) }
            arguments += custom
        }
        return arguments
    }

    fun formatSelector(options: DownloadOptions): String {
        if (options.formatSelector.isNotBlank()) return options.formatSelector.trim()
        return when (options.mode) {
            DownloadMode.AUDIO -> "ba/b"
            DownloadMode.SUBTITLES -> ""
            DownloadMode.CUSTOM -> ""
            DownloadMode.VIDEO -> when (options.preset) {
                QualityPreset.BEST -> "bv*+ba/b"
                QualityPreset.P2160 -> heightSelector(2160)
                QualityPreset.P1440 -> heightSelector(1440)
                QualityPreset.P1080 -> heightSelector(1080)
                QualityPreset.P720 -> heightSelector(720)
                QualityPreset.P480 -> heightSelector(480)
                QualityPreset.P360 -> heightSelector(360)
                QualityPreset.DATA_SAVER -> heightSelector(480)
                QualityPreset.COMPATIBILITY ->
                    "bv*[vcodec^=avc1][ext=mp4]+ba[acodec^=mp4a][ext=m4a]/" +
                        "bv*[vcodec^=avc1]+ba[acodec^=mp4a]/b[ext=mp4]/bv*+ba/b"
                QualityPreset.CUSTOM_FORMAT -> "bv*+ba/b"
            }
        }
    }

    private fun heightSelector(height: Int): String {
        return "bv*[height<=$height]+ba/b[height<=$height]/bv*+ba/b"
    }

    private fun addSubtitleArguments(arguments: MutableList<String>, options: DownloadOptions) {
        val wantsSubtitles = options.mode == DownloadMode.SUBTITLES ||
            options.writeSubtitles ||
            options.writeAutoSubtitles ||
            options.embedSubtitles
        if (!wantsSubtitles) return
        if (options.writeSubtitles || options.mode == DownloadMode.SUBTITLES) {
            arguments += "--write-subs"
        }
        if (options.writeAutoSubtitles) {
            arguments += "--write-auto-subs"
        }
        if (options.subtitleLanguages.isNotBlank()) {
            arguments += listOf("--sub-langs", options.subtitleLanguages.trim())
        }
        if (options.subtitleFormat.isNotBlank()) {
            arguments += listOf("--sub-format", options.subtitleFormat.trim())
        }
        if (options.convertSubtitles.isNotBlank()) {
            arguments += listOf("--convert-subs", options.convertSubtitles.trim())
        }
        if (options.embedSubtitles && options.mode != DownloadMode.SUBTITLES) {
            arguments += "--embed-subs"
        }
    }

    private fun addMetadataArguments(arguments: MutableList<String>, options: DownloadOptions) {
        if (options.embedMetadata) arguments += "--embed-metadata"
        if (options.embedThumbnail && options.mode != DownloadMode.SUBTITLES) {
            arguments += "--embed-thumbnail"
        }
        if (options.embedChapters && options.mode == DownloadMode.VIDEO) {
            arguments += "--embed-chapters"
        }
        if (options.writeThumbnail) arguments += "--write-thumbnail"
        if (options.writeDescription) arguments += "--write-description"
        if (options.writeInfoJson || options.writeComments) arguments += "--write-info-json"
        if (options.writeComments) arguments += "--write-comments"
        if (options.embedInfoJson && options.mode == DownloadMode.VIDEO) {
            arguments += "--embed-info-json"
        }
        if (options.writePlaylistMetafiles) arguments += "--write-playlist-metafiles"
        when (options.writeLinkFormat.trim().lowercase()) {
            "" -> Unit
            "url" -> arguments += "--write-url-link"
            "webloc" -> arguments += "--write-webloc-link"
            "desktop" -> arguments += "--write-desktop-link"
            "link" -> arguments += "--write-link"
            else -> throw IllegalArgumentException("Link file format is not supported")
        }
        when (options.convertThumbnails.trim().lowercase()) {
            "" -> Unit
            "jpg", "png", "webp", "none" ->
                arguments += listOf("--convert-thumbnails", options.convertThumbnails.trim().lowercase())
            else -> throw IllegalArgumentException("Thumbnail format must be jpg, png, webp, or none")
        }
        when (options.fixupPolicy.trim().lowercase()) {
            "" -> Unit
            "never", "warn", "detect_or_warn", "force" ->
                arguments += listOf("--fixup", options.fixupPolicy.trim().lowercase())
            else -> throw IllegalArgumentException("Fixup policy is not supported")
        }
        when (options.markWatchedMode.trim().lowercase()) {
            "" -> Unit
            "mark" -> arguments += "--mark-watched"
            "no" -> arguments += "--no-mark-watched"
            else -> throw IllegalArgumentException("Mark watched must be mark or no")
        }
        if (options.parseMetadata.isNotBlank()) {
            val value = options.parseMetadata.trim()
            require(value.contains(':') && !value.contains('\n')) {
                "Parse metadata must use FROM:TO syntax"
            }
            arguments += listOf("--parse-metadata", value)
        }
        val replaceFields = options.replaceMetadataFields.trim()
        val replaceRegex = options.replaceMetadataRegex
        val replaceWith = options.replaceMetadataReplacement
        if (replaceFields.isNotBlank() || replaceRegex.isNotBlank() || replaceWith.isNotBlank()) {
            require(replaceFields.matches(Regex("[a-z][a-z0-9_,]*")) && replaceRegex.isNotBlank()) {
                "Replace metadata needs fields and a regex"
            }
            arguments += listOf("--replace-in-metadata", replaceFields, replaceRegex, replaceWith)
        }
    }

    private fun addSponsorBlockArguments(arguments: MutableList<String>, options: DownloadOptions) {
        when (options.sponsorBlockMode) {
            SponsorBlockMode.OFF -> Unit
            SponsorBlockMode.MARK -> {
                arguments += listOf("--sponsorblock-mark", options.sponsorBlockCategories.ifBlank { "all" })
            }
            SponsorBlockMode.REMOVE -> {
                arguments += listOf("--sponsorblock-remove", options.sponsorBlockCategories.ifBlank { "all" })
            }
        }
        if (options.sponsorBlockMode != SponsorBlockMode.OFF && options.sponsorBlockApi.isNotBlank()) {
            arguments += listOf("--sponsorblock-api", options.sponsorBlockApi.trim())
        }
        if (options.sponsorBlockMode == SponsorBlockMode.MARK &&
            options.sponsorBlockChapterTitle.isNotBlank()
        ) {
            arguments += listOf(
                "--sponsorblock-chapter-title",
                options.sponsorBlockChapterTitle.trim(),
            )
        }
    }

    private fun addSectionArguments(arguments: MutableList<String>, options: DownloadOptions) {
        if (options.downloadSections.isNotBlank()) {
            options.downloadSections
                .split(';', '\n')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { section ->
                    arguments += listOf("--download-sections", section)
                }
        }
        if (options.forceKeyframesAtCuts) arguments += "--force-keyframes-at-cuts"
        if (options.splitChapters) arguments += "--split-chapters"
        if (options.removeChapters.isNotBlank()) {
            arguments += listOf("--remove-chapters", options.removeChapters.trim())
        }
    }

    private fun addCommonNetworkArguments(arguments: MutableList<String>, options: DownloadOptions) {
        if (options.proxy.isNotBlank()) {
            arguments += listOf("--proxy", options.proxy.trim())
        }
        if (options.forceIpv4) arguments += "--force-ipv4"
        if (options.forceIpv6) arguments += "--force-ipv6"
        if (options.rateLimit.isNotBlank()) {
            arguments += listOf("--limit-rate", options.rateLimit.trim())
        }
        if (options.throttledRate.isNotBlank()) {
            arguments += listOf("--throttled-rate", options.throttledRate.trim())
        }
        if (options.sleepRequestsSeconds > 0) {
            arguments += listOf("--sleep-requests", options.sleepRequestsSeconds.toString())
        }
        if (options.sleepIntervalSeconds > 0) {
            arguments += listOf("--sleep-interval", options.sleepIntervalSeconds.toString())
        }
        if (options.maxSleepIntervalSeconds > 0) {
            arguments += listOf("--max-sleep-interval", options.maxSleepIntervalSeconds.toString())
        }
        if (options.userAgent.isNotBlank()) {
            arguments += listOf("--user-agent", options.userAgent.trim())
        }
        if (options.referer.isNotBlank()) {
            arguments += listOf("--referer", options.referer.trim())
        }
        options.httpHeaders
            .lineSequence()
            .map { it.trim() }
            .filter { it.contains(':') }
            .forEach { header ->
                arguments += listOf("--add-header", header)
            }
        if (options.geoBypassCountry.isNotBlank()) {
            arguments += listOf("--xff", options.geoBypassCountry.trim().uppercase())
        }
        if (options.impersonate.isNotBlank()) {
            arguments += listOf("--impersonate", options.impersonate.trim())
        }
        arguments += listOf(
            "--extractor-retries",
            options.extractorRetries.coerceIn(0, 100).toString(),
        )
        arguments += listOf(
            "--file-access-retries",
            options.fileAccessRetries.coerceIn(0, 100).toString(),
        )
        if (options.retrySleep.isNotBlank()) {
            val value = options.retrySleep.trim()
            require(
                value.matches(
                    Regex(
                        "((http|fragment|file_access|extractor):)?" +
                            "(\\d+(\\.\\d+)?|(linear|exp)=\\d+(:\\d+){0,2})",
                    ),
                ),
            ) { "Retry sleep must be seconds, linear=START[:END[:STEP]], or exp=START[:END[:BASE]]" }
            arguments += listOf("--retry-sleep", value)
        }
        if (options.httpChunkSize.isNotBlank()) {
            arguments += listOf("--http-chunk-size", validSize(options.httpChunkSize, "HTTP chunk size"))
        }
        if (options.abortOnUnavailableFragments) {
            arguments += "--abort-on-unavailable-fragments"
        }
        if (options.noCheckCertificates) arguments += "--no-check-certificates"
        if (options.sourceAddress.isNotBlank()) {
            val value = options.sourceAddress.trim()
            require(value.matches(Regex("[0-9a-fA-F:.]+"))) {
                "Source address must be an IP address"
            }
            arguments += listOf("--source-address", value)
        }
    }

    private fun addSelectionArguments(arguments: MutableList<String>, options: DownloadOptions) {
        if (options.playlistReverse) arguments += "--playlist-reverse"
        if (options.playlistRandom) arguments += "--playlist-random"
        if (options.playlistItems.isNotBlank()) {
            val value = options.playlistItems.trim()
            require(value.matches(Regex("-?\\d+(:-?\\d*){0,2}(,-?\\d+(:-?\\d*){0,2})*"))) {
                "Playlist items must look like 1:3,7,-5::2"
            }
            arguments += listOf("--playlist-items", value)
        }
        if (options.lazyPlaylist) arguments += "--lazy-playlist"
        if (options.maxDownloads > 0) {
            arguments += listOf("--max-downloads", options.maxDownloads.coerceAtMost(100000).toString())
        }
        if (options.skipPlaylistAfterErrors > 0) {
            arguments += listOf(
                "--skip-playlist-after-errors",
                options.skipPlaylistAfterErrors.coerceAtMost(1000).toString(),
            )
        }
        if (options.dateAfter.isNotBlank()) {
            arguments += listOf("--dateafter", validDate(options.dateAfter, "Date after"))
        }
        if (options.dateBefore.isNotBlank()) {
            arguments += listOf("--datebefore", validDate(options.dateBefore, "Date before"))
        }
        // breakOnExisting is honored by the Room archive check at
        // enqueue; there is no yt-dlp archive file to break on.
        val conditions = buildList {
            if (options.minViews > 0) add("view_count>=${options.minViews}")
            if (options.maxViews > 0) add("view_count<=${options.maxViews}")
            if (options.matchTitle.isNotBlank()) {
                add("title~='${escapeFilterRegex(options.matchTitle.trim())}'")
            }
            if (options.rejectTitle.isNotBlank()) {
                add("title!~='${escapeFilterRegex(options.rejectTitle.trim())}'")
            }
        }
        if (conditions.isNotEmpty()) {
            val flag = if (options.breakOnFilter) "--break-match-filters" else "--match-filters"
            arguments += listOf(flag, conditions.joinToString(" & "))
        }
    }

    private fun escapeFilterRegex(value: String): String {
        return value.replace("'", "\\'").replace("&", "\\&")
    }

    private fun validSize(value: String, label: String): String {
        val trimmed = value.trim()
        require(trimmed.matches(Regex("\\d+(\\.\\d+)?[KMGT]?(i?B)?", RegexOption.IGNORE_CASE))) {
            "$label must look like 50k, 44.6M, or 10M"
        }
        return trimmed
    }

    private fun validDate(value: String, label: String): String {
        val trimmed = value.trim()
        val absolute = trimmed.matches(Regex("\\d{8}")) &&
            trimmed.substring(4, 6).toInt() in 1..12 &&
            trimmed.substring(6, 8).toInt() in 1..31
        val relative = trimmed.matches(
            Regex("(now|today|yesterday)(-\\d+(day|week|month|year)s?)?"),
        )
        require(absolute || relative) {
            "$label must be YYYYMMDD or a relative date like today-2weeks"
        }
        return trimmed
    }

    private fun addAuthenticationArguments(
        arguments: MutableList<String>,
        options: DownloadOptions,
        cookieFile: File?,
    ) {
        if (cookieFile != null) {
            arguments += listOf("--cookies", cookieFile.absolutePath)
        }
        Arguments.validateExtractorArguments(options.extractorArguments)
            ?.let { throw IllegalArgumentException(it) }
        Arguments.validatePoToken(options.poToken)
            ?.let { throw IllegalArgumentException(it) }
        val extractorArguments = buildList {
            if (options.extractorArguments.isNotBlank()) add(options.extractorArguments.trim())
            if (options.poToken.isNotBlank()) add("youtube:po_token=${options.poToken.trim()}")
        }
        extractorArguments.forEach { value ->
            arguments += listOf("--extractor-args", value)
        }
    }

    private fun addRuntimeArguments(
        arguments: MutableList<String>,
        options: DownloadOptions,
        jsRuntimePath: String,
    ) {
        // The Android library is a third-party yt-dlp build, so allow yt-dlp to
        // fetch its matching EJS challenge solver scripts from the official
        // yt-dlp GitHub releases when the bundled scripts are outdated.
        arguments += listOf("--remote-components", "ejs:github")
        Arguments.validateJsRuntime(options.jsRuntime)
            ?.let { throw IllegalArgumentException(it) }
        val runtime = options.jsRuntime.trim().lowercase()
        if (runtime.isBlank() || runtime.equals("quickjs", ignoreCase = true)) return
        val value = if (jsRuntimePath.isNotBlank()) {
            "$runtime:$jsRuntimePath"
        } else {
            runtime
        }
        arguments += listOf("--js-runtimes", value)
    }
}
