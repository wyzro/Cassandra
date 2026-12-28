package com.wyzro.cassandra.feature.options

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions

/** Expert option groups, each opened as its own submenu. */
internal enum class AdvancedCategory(val labelRes: Int) {
    FORMAT(R.string.ui_format_and_processing),
    PLAYLIST(R.string.adv_playlist_and_selection),
    METADATA(R.string.ui_subtitles_and_metadata),
    EDITING(R.string.edit_section),
    SPONSORBLOCK(R.string.ui_sponsorblock_clips_and_chapters),
    FILE(R.string.ui_files),
    NETWORK(R.string.ui_network_and_downloader),
    EXTRACTOR(R.string.ui_extractor_and_request),
    CUSTOM(R.string.ui_custom_arguments),
}

/**
 * One advanced option as the defaults page presents it: a plain label
 * first, the technical flag underneath, and a reset back to the stock
 * value. Secret values are never shown in summaries.
 */
internal class AdvancedField(
    val labelRes: Int,
    val flag: String,
    val category: AdvancedCategory,
    val value: (DownloadOptions) -> Any?,
    val copyFrom: (DownloadOptions, DownloadOptions) -> DownloadOptions,
    val secret: Boolean = false,
    val unitRes: Int? = null,
    val rangeText: String? = null,
    val zeroRes: Int? = null,
) {
    val isActive: (DownloadOptions) -> Boolean =
        { value(it) != value(DownloadOptions()) }
    val reset: (DownloadOptions) -> DownloadOptions =
        { copyFrom(DownloadOptions(), it) }
    val summary: (DownloadOptions) -> String = { options ->
        val current = value(options)
        when {
            secret -> "••••"
            current is Boolean -> if (current) flag else "$flag: off"
            current == null || current.toString().isBlank() -> flag
            else -> "$flag ${current.toString().take(48)}"
        }
    }
}

private fun advancedField(
    labelRes: Int,
    flag: String,
    category: AdvancedCategory,
    secret: Boolean = false,
    unitRes: Int? = null,
    rangeText: String? = null,
    zeroRes: Int? = null,
    value: (DownloadOptions) -> Any?,
    copyFrom: (DownloadOptions, DownloadOptions) -> DownloadOptions,
): AdvancedField = AdvancedField(
    labelRes = labelRes,
    flag = flag,
    category = category,
    value = value,
    copyFrom = copyFrom,
    secret = secret,
    unitRes = unitRes,
    rangeText = rangeText,
    zeroRes = zeroRes,
)

internal val advancedFields: List<AdvancedField> = listOf(
    advancedField(R.string.ui_format_selector, "--format", AdvancedCategory.FORMAT, value = { it.formatSelector }, copyFrom = { source, target -> target.copy(formatSelector = source.formatSelector) }),
    advancedField(R.string.ui_format_sort, "--format-sort", AdvancedCategory.FORMAT, value = { it.formatSort }, copyFrom = { source, target -> target.copy(formatSort = source.formatSort) }),
    advancedField(R.string.ui_merge_container, "--merge-output-format", AdvancedCategory.FORMAT, value = { it.mergeOutputFormat }, copyFrom = { source, target -> target.copy(mergeOutputFormat = source.mergeOutputFormat) }),
    advancedField(R.string.ui_remux_to, "--remux-video", AdvancedCategory.FORMAT, value = { it.remuxVideo }, copyFrom = { source, target -> target.copy(remuxVideo = source.remuxVideo) }),
    advancedField(R.string.ui_recode_video_to, "--recode-video", AdvancedCategory.FORMAT, value = { it.recodeVideo }, copyFrom = { source, target -> target.copy(recodeVideo = source.recodeVideo) }),
    advancedField(R.string.ui_multiple_audio_streams, "--audio-multistreams", AdvancedCategory.FORMAT, value = { it.audioMultistreams }, copyFrom = { source, target -> target.copy(audioMultistreams = source.audioMultistreams) }),
    advancedField(R.string.adv_video_multistreams, "--video-multistreams", AdvancedCategory.FORMAT, value = { it.videoMultistreams }, copyFrom = { source, target -> target.copy(videoMultistreams = source.videoMultistreams) }),
    advancedField(R.string.adv_prefer_free, "--prefer-free-formats", AdvancedCategory.FORMAT, value = { it.preferFreeFormats }, copyFrom = { source, target -> target.copy(preferFreeFormats = source.preferFreeFormats) }),
    advancedField(R.string.adv_format_sort_force, "--format-sort-force", AdvancedCategory.FORMAT, value = { it.formatSortForce }, copyFrom = { source, target -> target.copy(formatSortForce = source.formatSortForce) }),
    advancedField(R.string.adv_check_formats, "--check-formats", AdvancedCategory.FORMAT, value = { it.checkFormatsMode }, copyFrom = { source, target -> target.copy(checkFormatsMode = source.checkFormatsMode) }),
    advancedField(R.string.adv_keep_video, "--keep-video", AdvancedCategory.FORMAT, value = { it.keepVideo }, copyFrom = { source, target -> target.copy(keepVideo = source.keepVideo) }),
    advancedField(R.string.adv_hls_mpegts, "--hls-use-mpegts", AdvancedCategory.FORMAT, value = { it.hlsUseMpegts }, copyFrom = { source, target -> target.copy(hlsUseMpegts = source.hlsUseMpegts) }),
    advancedField(R.string.adv_playlist_reverse, "--playlist-reverse", AdvancedCategory.PLAYLIST, value = { it.playlistReverse }, copyFrom = { source, target -> target.copy(playlistReverse = source.playlistReverse) }),
    advancedField(R.string.adv_playlist_random, "--playlist-random", AdvancedCategory.PLAYLIST, value = { it.playlistRandom }, copyFrom = { source, target -> target.copy(playlistRandom = source.playlistRandom) }),
    advancedField(R.string.adv_playlist_items, "--playlist-items", AdvancedCategory.PLAYLIST, value = { it.playlistItems }, copyFrom = { source, target -> target.copy(playlistItems = source.playlistItems) }),
    advancedField(R.string.adv_max_downloads, "--max-downloads", AdvancedCategory.PLAYLIST, unitRes = R.string.config_unit_downloads, rangeText = "0–10000", zeroRes = R.string.config_zero_no_limit, value = { it.maxDownloads }, copyFrom = { source, target -> target.copy(maxDownloads = source.maxDownloads) }),
    advancedField(R.string.adv_skip_after_errors, "--skip-playlist-after-errors", AdvancedCategory.PLAYLIST, unitRes = R.string.config_unit_errors, rangeText = "0–1000", zeroRes = R.string.config_zero_off, value = { it.skipPlaylistAfterErrors }, copyFrom = { source, target -> target.copy(skipPlaylistAfterErrors = source.skipPlaylistAfterErrors) }),
    advancedField(R.string.adv_date_after, "--dateafter", AdvancedCategory.PLAYLIST, value = { it.dateAfter }, copyFrom = { source, target -> target.copy(dateAfter = source.dateAfter) }),
    advancedField(R.string.adv_date_before, "--datebefore", AdvancedCategory.PLAYLIST, value = { it.dateBefore }, copyFrom = { source, target -> target.copy(dateBefore = source.dateBefore) }),
    advancedField(R.string.adv_min_views, "--min-views", AdvancedCategory.PLAYLIST, unitRes = R.string.config_unit_views, rangeText = "0–1000000000", zeroRes = R.string.config_zero_off, value = { it.minViews }, copyFrom = { source, target -> target.copy(minViews = source.minViews) }),
    advancedField(R.string.adv_max_views, "--max-views", AdvancedCategory.PLAYLIST, unitRes = R.string.config_unit_views, rangeText = "0–1000000000", zeroRes = R.string.config_zero_no_limit, value = { it.maxViews }, copyFrom = { source, target -> target.copy(maxViews = source.maxViews) }),
    advancedField(R.string.adv_match_title, "--match-title", AdvancedCategory.PLAYLIST, value = { it.matchTitle }, copyFrom = { source, target -> target.copy(matchTitle = source.matchTitle) }),
    advancedField(R.string.adv_reject_title, "--reject-title", AdvancedCategory.PLAYLIST, value = { it.rejectTitle }, copyFrom = { source, target -> target.copy(rejectTitle = source.rejectTitle) }),
    advancedField(R.string.adv_break_on_filter, "--break-on-filter", AdvancedCategory.PLAYLIST, value = { it.breakOnFilter }, copyFrom = { source, target -> target.copy(breakOnFilter = source.breakOnFilter) }),
    advancedField(R.string.adv_lazy_playlist, "--lazy-playlist", AdvancedCategory.PLAYLIST, value = { it.lazyPlaylist }, copyFrom = { source, target -> target.copy(lazyPlaylist = source.lazyPlaylist) }),
    advancedField(R.string.adv_break_on_existing, "--break-on-existing", AdvancedCategory.PLAYLIST, value = { it.breakOnExisting }, copyFrom = { source, target -> target.copy(breakOnExisting = source.breakOnExisting) }),
    advancedField(R.string.download_subtitles, "--write-subs", AdvancedCategory.METADATA, value = { it.writeSubtitles }, copyFrom = { source, target -> target.copy(writeSubtitles = source.writeSubtitles) }),
    advancedField(R.string.ui_download_automatic_captions, "--write-auto-subs", AdvancedCategory.METADATA, value = { it.writeAutoSubtitles }, copyFrom = { source, target -> target.copy(writeAutoSubtitles = source.writeAutoSubtitles) }),
    advancedField(R.string.ui_embed_subtitles, "--embed-subs", AdvancedCategory.METADATA, value = { it.embedSubtitles }, copyFrom = { source, target -> target.copy(embedSubtitles = source.embedSubtitles) }),
    advancedField(R.string.ui_subtitle_languages, "--sub-langs", AdvancedCategory.METADATA, value = { it.subtitleLanguages }, copyFrom = { source, target -> target.copy(subtitleLanguages = source.subtitleLanguages) }),
    advancedField(R.string.ui_subtitle_format, "--sub-format", AdvancedCategory.METADATA, value = { it.subtitleFormat }, copyFrom = { source, target -> target.copy(subtitleFormat = source.subtitleFormat) }),
    advancedField(R.string.ui_convert_subtitles, "--convert-subs", AdvancedCategory.METADATA, value = { it.convertSubtitles }, copyFrom = { source, target -> target.copy(convertSubtitles = source.convertSubtitles) }),
    advancedField(R.string.ui_embed_metadata, "--embed-metadata", AdvancedCategory.METADATA, value = { it.embedMetadata }, copyFrom = { source, target -> target.copy(embedMetadata = source.embedMetadata) }),
    advancedField(R.string.ui_embed_thumbnail, "--embed-thumbnail", AdvancedCategory.METADATA, value = { it.embedThumbnail }, copyFrom = { source, target -> target.copy(embedThumbnail = source.embedThumbnail) }),
    advancedField(R.string.ui_embed_chapters, "--embed-chapters", AdvancedCategory.METADATA, value = { it.embedChapters }, copyFrom = { source, target -> target.copy(embedChapters = source.embedChapters) }),
    advancedField(R.string.ui_save_thumbnail_file, "--write-thumbnail", AdvancedCategory.METADATA, value = { it.writeThumbnail }, copyFrom = { source, target -> target.copy(writeThumbnail = source.writeThumbnail) }),
    advancedField(R.string.ui_save_description, "--write-description", AdvancedCategory.METADATA, value = { it.writeDescription }, copyFrom = { source, target -> target.copy(writeDescription = source.writeDescription) }),
    advancedField(R.string.ui_save_info_json, "--write-info-json", AdvancedCategory.METADATA, value = { it.writeInfoJson }, copyFrom = { source, target -> target.copy(writeInfoJson = source.writeInfoJson) }),
    advancedField(R.string.adv_write_comments, "--write-comments", AdvancedCategory.METADATA, value = { it.writeComments }, copyFrom = { source, target -> target.copy(writeComments = source.writeComments) }),
    advancedField(R.string.adv_embed_info_json, "--embed-info-json", AdvancedCategory.METADATA, value = { it.embedInfoJson }, copyFrom = { source, target -> target.copy(embedInfoJson = source.embedInfoJson) }),
    advancedField(R.string.adv_write_playlist_metafiles, "--write-playlist-metafiles", AdvancedCategory.METADATA, value = { it.writePlaylistMetafiles }, copyFrom = { source, target -> target.copy(writePlaylistMetafiles = source.writePlaylistMetafiles) }),
    advancedField(R.string.adv_link_file, "--write-link", AdvancedCategory.METADATA, value = { it.writeLinkFormat }, copyFrom = { source, target -> target.copy(writeLinkFormat = source.writeLinkFormat) }),
    advancedField(R.string.adv_convert_thumbnails, "--convert-thumbnails", AdvancedCategory.METADATA, value = { it.convertThumbnails }, copyFrom = { source, target -> target.copy(convertThumbnails = source.convertThumbnails) }),
    advancedField(R.string.adv_fixup, "--fixup", AdvancedCategory.METADATA, value = { it.fixupPolicy }, copyFrom = { source, target -> target.copy(fixupPolicy = source.fixupPolicy) }),
    advancedField(R.string.adv_mark_watched, "--mark-watched", AdvancedCategory.METADATA, value = { it.markWatchedMode }, copyFrom = { source, target -> target.copy(markWatchedMode = source.markWatchedMode) }),
    advancedField(R.string.adv_parse_metadata, "--parse-metadata", AdvancedCategory.METADATA, value = { it.parseMetadata }, copyFrom = { source, target -> target.copy(parseMetadata = source.parseMetadata) }),
    advancedField(R.string.adv_replace_metadata_fields, "--replace-in-metadata", AdvancedCategory.METADATA, value = { it.replaceMetadataFields }, copyFrom = { source, target -> target.copy(replaceMetadataFields = source.replaceMetadataFields) }),
    advancedField(R.string.adv_replace_metadata_regex, "--replace-in-metadata", AdvancedCategory.METADATA, value = { it.replaceMetadataRegex }, copyFrom = { source, target -> target.copy(replaceMetadataRegex = source.replaceMetadataRegex) }),
    advancedField(R.string.adv_replace_metadata_with, "--replace-in-metadata", AdvancedCategory.METADATA, value = { it.replaceMetadataReplacement }, copyFrom = { source, target -> target.copy(replaceMetadataReplacement = source.replaceMetadataReplacement) }),
    advancedField(R.string.music_lyrics, "lyrics", AdvancedCategory.METADATA, value = { it.lyricsMode }, copyFrom = { source, target -> target.copy(lyricsMode = source.lyricsMode) }),
    advancedField(R.string.music_album, "album", AdvancedCategory.METADATA, value = { it.metadataAlbum }, copyFrom = { source, target -> target.copy(metadataAlbum = source.metadataAlbum) }),
    advancedField(R.string.music_cover_url, "cover art", AdvancedCategory.METADATA, secret = true, value = { it.coverArtUrl }, copyFrom = { source, target -> target.copy(coverArtUrl = source.coverArtUrl) }),
    advancedField(R.string.edit_crop, "crop", AdvancedCategory.EDITING, value = { it.cropAspect }, copyFrom = { source, target -> target.copy(cropAspect = source.cropAspect) }),
    advancedField(R.string.edit_trim_ranges, "--download-sections", AdvancedCategory.EDITING, value = { it.downloadSections }, copyFrom = { source, target -> target.copy(downloadSections = source.downloadSections) }),
    advancedField(R.string.ui_force_keyframes_at_cuts, "--force-keyframes-at-cuts", AdvancedCategory.EDITING, value = { it.forceKeyframesAtCuts }, copyFrom = { source, target -> target.copy(forceKeyframesAtCuts = source.forceKeyframesAtCuts) }),
    advancedField(R.string.edit_burn_subtitles, "burn subtitles", AdvancedCategory.EDITING, value = { it.burnSubtitles }, copyFrom = { source, target -> target.copy(burnSubtitles = source.burnSubtitles) }),
    advancedField(R.string.edit_preview_segments, "segment preview", AdvancedCategory.EDITING, value = { it.previewSegments }, copyFrom = { source, target -> target.copy(previewSegments = source.previewSegments) }),
    advancedField(R.string.edit_dearrow, "community title", AdvancedCategory.EDITING, value = { it.deArrow }, copyFrom = { source, target -> target.copy(deArrow = source.deArrow) }),
    advancedField(R.string.ui_sponsorblock, "--sponsorblock-remove", AdvancedCategory.SPONSORBLOCK, value = { it.sponsorBlockMode }, copyFrom = { source, target -> target.copy(sponsorBlockMode = source.sponsorBlockMode) }),
    advancedField(R.string.ui_sponsorblock_categories, "--sponsorblock-remove", AdvancedCategory.SPONSORBLOCK, value = { it.sponsorBlockCategories }, copyFrom = { source, target -> target.copy(sponsorBlockCategories = source.sponsorBlockCategories) }),
    advancedField(R.string.ui_sponsorblock_api, "--sponsorblock-api", AdvancedCategory.SPONSORBLOCK, secret = true, value = { it.sponsorBlockApi }, copyFrom = { source, target -> target.copy(sponsorBlockApi = source.sponsorBlockApi) }),
    advancedField(R.string.adv_sponsorblock_chapter_title, "--sponsorblock-chapter-title", AdvancedCategory.SPONSORBLOCK, value = { it.sponsorBlockChapterTitle }, copyFrom = { source, target -> target.copy(sponsorBlockChapterTitle = source.sponsorBlockChapterTitle) }),
    advancedField(R.string.ui_split_by_chapters, "--split-chapters", AdvancedCategory.SPONSORBLOCK, value = { it.splitChapters }, copyFrom = { source, target -> target.copy(splitChapters = source.splitChapters) }),
    advancedField(R.string.ui_remove_chapters, "--remove-chapters", AdvancedCategory.SPONSORBLOCK, value = { it.removeChapters }, copyFrom = { source, target -> target.copy(removeChapters = source.removeChapters) }),
    advancedField(R.string.ui_filename_template, "--output", AdvancedCategory.FILE, value = { it.filenameTemplate }, copyFrom = { source, target -> target.copy(filenameTemplate = source.filenameTemplate) }),
    advancedField(R.string.ui_restrict_filenames_to_ascii, "--restrict-filenames", AdvancedCategory.FILE, value = { it.restrictFilenames }, copyFrom = { source, target -> target.copy(restrictFilenames = source.restrictFilenames) }),
    advancedField(R.string.ui_trim_filename_length, "--trim-filenames", AdvancedCategory.FILE, unitRes = R.string.config_unit_characters, rangeText = "0–255", zeroRes = R.string.config_zero_off, value = { it.trimFilenames }, copyFrom = { source, target -> target.copy(trimFilenames = source.trimFilenames) }),
    advancedField(R.string.ui_use_download_archive, "--download-archive", AdvancedCategory.FILE, value = { it.downloadArchive }, copyFrom = { source, target -> target.copy(downloadArchive = source.downloadArchive) }),
    advancedField(R.string.ui_do_not_overwrite_files, "--no-overwrites", AdvancedCategory.FILE, value = { it.noOverwrites }, copyFrom = { source, target -> target.copy(noOverwrites = source.noOverwrites) }),
    advancedField(R.string.ui_resume_partial_files, "--continue", AdvancedCategory.FILE, value = { it.continueDownload }, copyFrom = { source, target -> target.copy(continueDownload = source.continueDownload) }),
    advancedField(R.string.adv_force_overwrites, "--force-overwrites", AdvancedCategory.FILE, value = { it.forceOverwrites }, copyFrom = { source, target -> target.copy(forceOverwrites = source.forceOverwrites) }),
    advancedField(R.string.adv_windows_filenames, "--windows-filenames", AdvancedCategory.FILE, value = { it.windowsFilenames }, copyFrom = { source, target -> target.copy(windowsFilenames = source.windowsFilenames) }),
    advancedField(R.string.adv_no_mtime, "--no-mtime", AdvancedCategory.FILE, value = { it.noMtime }, copyFrom = { source, target -> target.copy(noMtime = source.noMtime) }),
    advancedField(R.string.adv_keep_fragments, "--keep-fragments", AdvancedCategory.FILE, value = { it.keepFragments }, copyFrom = { source, target -> target.copy(keepFragments = source.keepFragments) }),
    advancedField(R.string.adv_min_file_size, "--min-filesize", AdvancedCategory.FILE, value = { it.minFileSize }, copyFrom = { source, target -> target.copy(minFileSize = source.minFileSize) }),
    advancedField(R.string.adv_max_file_size, "--max-filesize", AdvancedCategory.FILE, value = { it.maxFileSize }, copyFrom = { source, target -> target.copy(maxFileSize = source.maxFileSize) }),
    advancedField(R.string.ui_use_aria2c, "--downloader aria2c", AdvancedCategory.NETWORK, value = { it.useAria2c }, copyFrom = { source, target -> target.copy(useAria2c = source.useAria2c) }),
    advancedField(R.string.ui_aria2c_connections, "--downloader-args", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_connections, rangeText = "1–16", value = { it.aria2cConnections }, copyFrom = { source, target -> target.copy(aria2cConnections = source.aria2cConnections) }),
    advancedField(R.string.ui_concurrent_fragments, "--concurrent-fragments", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_fragments, rangeText = "1–16", value = { it.concurrentFragments }, copyFrom = { source, target -> target.copy(concurrentFragments = source.concurrentFragments) }),
    advancedField(R.string.ui_rate_limit, "--limit-rate", AdvancedCategory.NETWORK, value = { it.rateLimit }, copyFrom = { source, target -> target.copy(rateLimit = source.rateLimit) }),
    advancedField(R.string.ui_throttled_rate, "--throttled-rate", AdvancedCategory.NETWORK, value = { it.throttledRate }, copyFrom = { source, target -> target.copy(throttledRate = source.throttledRate) }),
    advancedField(R.string.ui_proxy, "--proxy", AdvancedCategory.NETWORK, secret = true, value = { it.proxy }, copyFrom = { source, target -> target.copy(proxy = source.proxy) }),
    advancedField(R.string.ui_force_ipv4, "--force-ipv4", AdvancedCategory.NETWORK, value = { it.forceIpv4 }, copyFrom = { source, target -> target.copy(forceIpv4 = source.forceIpv4) }),
    advancedField(R.string.ui_force_ipv6, "--force-ipv6", AdvancedCategory.NETWORK, value = { it.forceIpv6 }, copyFrom = { source, target -> target.copy(forceIpv6 = source.forceIpv6) }),
    advancedField(R.string.ui_socket_timeout, "--socket-timeout", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_seconds, rangeText = "1–600", value = { it.socketTimeoutSeconds }, copyFrom = { source, target -> target.copy(socketTimeoutSeconds = source.socketTimeoutSeconds) }),
    advancedField(R.string.ui_retries, "--retries", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_retries, rangeText = "0–100", value = { it.retries }, copyFrom = { source, target -> target.copy(retries = source.retries) }),
    advancedField(R.string.ui_fragment_retries, "--fragment-retries", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_retries, rangeText = "0–100", value = { it.fragmentRetries }, copyFrom = { source, target -> target.copy(fragmentRetries = source.fragmentRetries) }),
    advancedField(R.string.ui_sleep_requests, "--sleep-requests", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_seconds, rangeText = "0–3600", zeroRes = R.string.config_zero_off, value = { it.sleepRequestsSeconds }, copyFrom = { source, target -> target.copy(sleepRequestsSeconds = source.sleepRequestsSeconds) }),
    advancedField(R.string.ui_sleep_interval, "--sleep-interval", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_seconds, rangeText = "0–3600", zeroRes = R.string.config_zero_off, value = { it.sleepIntervalSeconds }, copyFrom = { source, target -> target.copy(sleepIntervalSeconds = source.sleepIntervalSeconds) }),
    advancedField(R.string.ui_max_sleep, "--max-sleep-interval", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_seconds, rangeText = "0–3600", zeroRes = R.string.config_zero_off, value = { it.maxSleepIntervalSeconds }, copyFrom = { source, target -> target.copy(maxSleepIntervalSeconds = source.maxSleepIntervalSeconds) }),
    advancedField(R.string.adv_extractor_retries, "--extractor-retries", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_retries, rangeText = "0–100", value = { it.extractorRetries }, copyFrom = { source, target -> target.copy(extractorRetries = source.extractorRetries) }),
    advancedField(R.string.adv_file_access_retries, "--file-access-retries", AdvancedCategory.NETWORK, unitRes = R.string.config_unit_retries, rangeText = "0–100", value = { it.fileAccessRetries }, copyFrom = { source, target -> target.copy(fileAccessRetries = source.fileAccessRetries) }),
    advancedField(R.string.adv_retry_sleep, "--retry-sleep", AdvancedCategory.NETWORK, value = { it.retrySleep }, copyFrom = { source, target -> target.copy(retrySleep = source.retrySleep) }),
    advancedField(R.string.adv_http_chunk_size, "--http-chunk-size", AdvancedCategory.NETWORK, value = { it.httpChunkSize }, copyFrom = { source, target -> target.copy(httpChunkSize = source.httpChunkSize) }),
    advancedField(R.string.adv_source_address, "--source-address", AdvancedCategory.NETWORK, secret = true, value = { it.sourceAddress }, copyFrom = { source, target -> target.copy(sourceAddress = source.sourceAddress) }),
    advancedField(R.string.adv_abort_unavailable_fragments, "--abort-on-unavailable-fragments", AdvancedCategory.NETWORK, value = { it.abortOnUnavailableFragments }, copyFrom = { source, target -> target.copy(abortOnUnavailableFragments = source.abortOnUnavailableFragments) }),
    advancedField(R.string.adv_no_check_certificates, "--no-check-certificates", AdvancedCategory.NETWORK, value = { it.noCheckCertificates }, copyFrom = { source, target -> target.copy(noCheckCertificates = source.noCheckCertificates) }),
    advancedField(R.string.ui_match_filters, "--match-filters", AdvancedCategory.EXTRACTOR, secret = true, value = { it.matchFilters }, copyFrom = { source, target -> target.copy(matchFilters = source.matchFilters) }),
    advancedField(R.string.ui_break_match_filters, "--break-match-filters", AdvancedCategory.EXTRACTOR, secret = true, value = { it.breakMatchFilters }, copyFrom = { source, target -> target.copy(breakMatchFilters = source.breakMatchFilters) }),
    advancedField(R.string.ui_extractor_arguments, "--extractor-args", AdvancedCategory.EXTRACTOR, secret = true, value = { it.extractorArguments }, copyFrom = { source, target -> target.copy(extractorArguments = source.extractorArguments) }),
    advancedField(R.string.ui_po_token, "po_token", AdvancedCategory.EXTRACTOR, secret = true, value = { it.poToken }, copyFrom = { source, target -> target.copy(poToken = source.poToken) }),
    advancedField(R.string.ui_javascript_runtime, "--js-runtimes", AdvancedCategory.EXTRACTOR, value = { it.jsRuntime }, copyFrom = { source, target -> target.copy(jsRuntime = source.jsRuntime) }),
    advancedField(R.string.ui_tls_impersonation_target, "--impersonate", AdvancedCategory.EXTRACTOR, value = { it.impersonate }, copyFrom = { source, target -> target.copy(impersonate = source.impersonate) }),
    advancedField(R.string.ui_user_agent, "--user-agent", AdvancedCategory.EXTRACTOR, secret = true, value = { it.userAgent }, copyFrom = { source, target -> target.copy(userAgent = source.userAgent) }),
    advancedField(R.string.ui_referer, "--referer", AdvancedCategory.EXTRACTOR, secret = true, value = { it.referer }, copyFrom = { source, target -> target.copy(referer = source.referer) }),
    advancedField(R.string.ui_http_headers, "--add-header", AdvancedCategory.EXTRACTOR, secret = true, value = { it.httpHeaders }, copyFrom = { source, target -> target.copy(httpHeaders = source.httpHeaders) }),
    advancedField(R.string.ui_geo_bypass_country, "--geo-bypass-country", AdvancedCategory.EXTRACTOR, value = { it.geoBypassCountry }, copyFrom = { source, target -> target.copy(geoBypassCountry = source.geoBypassCountry) }),
    advancedField(R.string.ui_age_limit, "--age-limit", AdvancedCategory.EXTRACTOR, unitRes = R.string.config_unit_years, rangeText = "0–99", zeroRes = R.string.config_zero_off, value = { it.ageLimit }, copyFrom = { source, target -> target.copy(ageLimit = source.ageLimit) }),
    advancedField(R.string.ui_live_from_start, "--live-from-start", AdvancedCategory.EXTRACTOR, value = { it.liveFromStart }, copyFrom = { source, target -> target.copy(liveFromStart = source.liveFromStart) }),
    advancedField(R.string.ui_wait_for_video_seconds, "--wait-for-video", AdvancedCategory.EXTRACTOR, unitRes = R.string.config_unit_seconds, rangeText = "0–86400", zeroRes = R.string.config_zero_off, value = { it.waitForVideoSeconds }, copyFrom = { source, target -> target.copy(waitForVideoSeconds = source.waitForVideoSeconds) }),
    advancedField(R.string.ui_additional_yt_dlp_arguments, "yt-dlp arguments", AdvancedCategory.CUSTOM, secret = true, value = { it.customArguments }, copyFrom = { source, target -> target.copy(customArguments = source.customArguments) }),
    advancedField(R.string.ui_custom_command_arguments, "custom command", AdvancedCategory.CUSTOM, secret = true, value = { it.customCommand }, copyFrom = { source, target -> target.copy(customCommand = source.customCommand) }),
)
