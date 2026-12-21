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
    val archiveFile: File? = null,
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

        val arguments = mutableListOf(
            "--ignore-config",
            "--no-colors",
            "--newline",
            "--no-playlist",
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
        if (options.noOverwrites) arguments += "--no-overwrites"
        if (options.restrictFilenames) arguments += "--restrict-filenames"
        if (options.trimFilenames > 0) {
            arguments += listOf("--trim-filenames", options.trimFilenames.coerceIn(20, 255).toString())
        }

        val selector = formatSelector(options)
        if (selector.isNotBlank()) {
            arguments += listOf("--format", selector)
        }
        if (options.formatSort.isNotBlank()) {
            arguments += listOf("--format-sort", options.formatSort.trim())
        }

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
            }
            DownloadMode.SUBTITLES -> {
                arguments += "--skip-download"
            }
            DownloadMode.CUSTOM -> Unit
        }

        addSubtitleArguments(arguments, options)
        addMetadataArguments(arguments, options)
        addSponsorBlockArguments(arguments, options)
        addSectionArguments(arguments, options)
        addCommonNetworkArguments(arguments, options)
        addAuthenticationArguments(arguments, options, context.cookieFile)
        addRuntimeArguments(arguments, options, context.jsRuntimePath)

        if (options.downloadArchive && context.archiveFile != null) {
            arguments += listOf("--download-archive", context.archiveFile.absolutePath)
        }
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
        if (options.writeInfoJson) arguments += "--write-info-json"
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
    }

    private fun addAuthenticationArguments(
        arguments: MutableList<String>,
        options: DownloadOptions,
        cookieFile: File?,
    ) {
        if (cookieFile != null) {
            arguments += listOf("--cookies", cookieFile.absolutePath)
        }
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
        val runtime = options.jsRuntime.trim()
        if (runtime.isBlank() || runtime.equals("quickjs", ignoreCase = true)) return
        val value = if (jsRuntimePath.isNotBlank() && !runtime.contains(':')) {
            "$runtime:$jsRuntimePath"
        } else {
            runtime
        }
        arguments += listOf("--js-runtimes", value)
    }
}
