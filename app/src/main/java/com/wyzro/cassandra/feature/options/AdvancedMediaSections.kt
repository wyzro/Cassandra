package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField

@Composable
internal fun AdvancedFormatSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    exactFormatContent: (@Composable () -> Unit)?,
    group: Int = -1,
) {
    val offLabel = stringResource(R.string.adv_off)
    val checkSelectedLabel = stringResource(R.string.adv_check_selected)
    val checkAllLabel = stringResource(R.string.adv_check_all)
    AdvancedGroup(
        title = stringResource(R.string.ui_format_and_processing),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            exactFormatContent?.invoke()
            OptionTextField(
                label = stringResource(R.string.ui_format_selector),
                value = options.formatSelector,
                onValueChange = { onOptionsChange(options.copy(formatSelector = it)) },
                placeholder = "bv*+ba/b",
                supportingText = stringResource(R.string.ui_leave_empty_to_use_the_selected_preset),
            )
            OptionTextField(
                label = stringResource(R.string.ui_format_sort),
                value = options.formatSort,
                onValueChange = { onOptionsChange(options.copy(formatSort = it)) },
                placeholder = "res,fps,codec:h264",
            )
        }
        if (group < 0 || group == 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DropdownField(
                    label = stringResource(R.string.ui_merge_container),
                    value = options.mergeOutputFormat,
                    options = listOf("mp4", "mkv", "webm", "mov"),
                    optionLabel = { it.uppercase() },
                    onValueChange = { onOptionsChange(options.copy(mergeOutputFormat = it)) },
                    modifier = Modifier.weight(1f),
                )
                DropdownField(
                    label = stringResource(R.string.ui_remux_to),
                    value = options.remuxVideo,
                    options = listOf("", "mp4", "mkv", "webm", "mov"),
                    optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
                    onValueChange = { onOptionsChange(options.copy(remuxVideo = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            DropdownField(
                label = stringResource(R.string.ui_recode_video_to),
                value = options.recodeVideo,
                options = listOf("", "mp4", "mkv", "webm", "mov"),
                optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
                onValueChange = { onOptionsChange(options.copy(recodeVideo = it)) },
            )
        }
        if (group < 0 || group == 2) {
            SwitchOption(
                title = stringResource(R.string.ui_multiple_audio_streams),
                subtitle = stringResource(R.string.ui_keep_every_available_audio_track_when_supported),
                checked = options.audioMultistreams,
                onCheckedChange = { onOptionsChange(options.copy(audioMultistreams = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_video_multistreams),
                checked = options.videoMultistreams,
                onCheckedChange = { onOptionsChange(options.copy(videoMultistreams = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_prefer_free),
                checked = options.preferFreeFormats,
                onCheckedChange = { onOptionsChange(options.copy(preferFreeFormats = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_format_sort_force),
                checked = options.formatSortForce,
                onCheckedChange = { onOptionsChange(options.copy(formatSortForce = it)) },
            )
            DropdownField(
                label = stringResource(R.string.adv_check_formats),
                value = options.checkFormatsMode,
                options = listOf("", "selected", "all"),
                optionLabel = {
                    when (it) {
                        "selected" -> checkSelectedLabel
                        "all" -> checkAllLabel
                        else -> offLabel
                    }
                },
                onValueChange = { onOptionsChange(options.copy(checkFormatsMode = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_keep_video),
                checked = options.keepVideo,
                onCheckedChange = { onOptionsChange(options.copy(keepVideo = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_hls_mpegts),
                checked = options.hlsUseMpegts,
                onCheckedChange = { onOptionsChange(options.copy(hlsUseMpegts = it)) },
            )
        }
    }
}

@Composable
internal fun AdvancedPlaylistSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.adv_playlist_and_selection),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            SwitchOption(
                title = stringResource(R.string.adv_playlist_reverse),
                checked = options.playlistReverse,
                onCheckedChange = { onOptionsChange(options.copy(playlistReverse = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_playlist_random),
                checked = options.playlistRandom,
                onCheckedChange = { onOptionsChange(options.copy(playlistRandom = it)) },
            )
            OptionTextField(
                label = stringResource(R.string.adv_playlist_items),
                value = options.playlistItems,
                onValueChange = { onOptionsChange(options.copy(playlistItems = it)) },
                placeholder = "1:3,7,-5::2",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.adv_max_downloads),
                    value = options.maxDownloads,
                    onValueChange = { onOptionsChange(options.copy(maxDownloads = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.adv_skip_after_errors),
                    value = options.skipPlaylistAfterErrors,
                    onValueChange = { onOptionsChange(options.copy(skipPlaylistAfterErrors = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (group < 0 || group == 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.adv_date_after),
                    value = options.dateAfter,
                    onValueChange = { onOptionsChange(options.copy(dateAfter = it)) },
                    placeholder = "20240101",
                    modifier = Modifier.weight(1f),
                )
                OptionTextField(
                    label = stringResource(R.string.adv_date_before),
                    value = options.dateBefore,
                    onValueChange = { onOptionsChange(options.copy(dateBefore = it)) },
                    placeholder = "today-2weeks",
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.adv_min_views),
                    value = if (options.minViews == 0L) "" else options.minViews.toString(),
                    onValueChange = {
                        onOptionsChange(
                            options.copy(minViews = it.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L),
                        )
                    },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                OptionTextField(
                    label = stringResource(R.string.adv_max_views),
                    value = if (options.maxViews == 0L) "" else options.maxViews.toString(),
                    onValueChange = {
                        onOptionsChange(
                            options.copy(maxViews = it.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L),
                        )
                    },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (group < 0 || group == 2) {
            OptionTextField(
                label = stringResource(R.string.adv_match_title),
                value = options.matchTitle,
                onValueChange = { onOptionsChange(options.copy(matchTitle = it)) },
                placeholder = "(?i)live",
            )
            OptionTextField(
                label = stringResource(R.string.adv_reject_title),
                value = options.rejectTitle,
                onValueChange = { onOptionsChange(options.copy(rejectTitle = it)) },
                placeholder = "(?i)shorts",
            )
            SwitchOption(
                title = stringResource(R.string.adv_break_on_filter),
                checked = options.breakOnFilter,
                onCheckedChange = { onOptionsChange(options.copy(breakOnFilter = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_lazy_playlist),
                checked = options.lazyPlaylist,
                onCheckedChange = { onOptionsChange(options.copy(lazyPlaylist = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_break_on_existing),
                checked = options.breakOnExisting,
                onCheckedChange = { onOptionsChange(options.copy(breakOnExisting = it)) },
            )
        }
    }
}

@Composable
internal fun AdvancedSubtitlesSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    val offLabel = stringResource(R.string.adv_off)
    val markWatchedYesLabel = stringResource(R.string.adv_mark_watched_yes)
    val markWatchedNoLabel = stringResource(R.string.adv_mark_watched_no)
    AdvancedGroup(
        title = stringResource(R.string.ui_subtitles_and_metadata),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        // Audio shows the music fields with the format choices; other
        // modes reach them here so they are never shown twice.
        if (group < 0 || group == 0) {
            if (options.mode != DownloadMode.AUDIO || group == 0) {
                MusicOptions(
                    options = options,
                    onOptionsChange = onOptionsChange,
                )
            }
            SwitchOption(
                title = stringResource(R.string.download_subtitles),
                checked = options.writeSubtitles,
                onCheckedChange = { onOptionsChange(options.copy(writeSubtitles = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_download_automatic_captions),
                checked = options.writeAutoSubtitles,
                onCheckedChange = { onOptionsChange(options.copy(writeAutoSubtitles = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_embed_subtitles),
                checked = options.embedSubtitles,
                onCheckedChange = { onOptionsChange(options.copy(embedSubtitles = it)) },
            )
            OptionTextField(
                label = stringResource(R.string.ui_subtitle_languages),
                value = options.subtitleLanguages,
                onValueChange = { onOptionsChange(options.copy(subtitleLanguages = it)) },
                placeholder = "en.*,id.*",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.ui_subtitle_format),
                    value = options.subtitleFormat,
                    onValueChange = { onOptionsChange(options.copy(subtitleFormat = it)) },
                    modifier = Modifier.weight(1f),
                )
                DropdownField(
                    label = stringResource(R.string.ui_convert_subtitles),
                    value = options.convertSubtitles,
                    options = listOf("", "srt", "vtt", "ass", "lrc"),
                    optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
                    onValueChange = { onOptionsChange(options.copy(convertSubtitles = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (group < 0 || group == 1) {
            SwitchOption(
                title = stringResource(R.string.ui_embed_metadata),
                checked = options.embedMetadata,
                onCheckedChange = { onOptionsChange(options.copy(embedMetadata = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_embed_thumbnail),
                checked = options.embedThumbnail,
                onCheckedChange = { onOptionsChange(options.copy(embedThumbnail = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_embed_chapters),
                checked = options.embedChapters,
                onCheckedChange = { onOptionsChange(options.copy(embedChapters = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_save_thumbnail_file),
                checked = options.writeThumbnail,
                onCheckedChange = { onOptionsChange(options.copy(writeThumbnail = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_save_description),
                checked = options.writeDescription,
                onCheckedChange = { onOptionsChange(options.copy(writeDescription = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.ui_save_info_json),
                checked = options.writeInfoJson,
                onCheckedChange = { onOptionsChange(options.copy(writeInfoJson = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_write_comments),
                subtitle = stringResource(R.string.adv_write_comments_sub),
                checked = options.writeComments,
                onCheckedChange = { onOptionsChange(options.copy(writeComments = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_embed_info_json),
                checked = options.embedInfoJson,
                onCheckedChange = { onOptionsChange(options.copy(embedInfoJson = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_write_playlist_metafiles),
                checked = options.writePlaylistMetafiles,
                onCheckedChange = { onOptionsChange(options.copy(writePlaylistMetafiles = it)) },
            )
        }
        if (group < 0 || group == 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DropdownField(
                    label = stringResource(R.string.adv_link_file),
                    value = options.writeLinkFormat,
                    options = listOf("", "url", "webloc", "desktop"),
                    optionLabel = { if (it.isBlank()) offLabel else ".$it" },
                    onValueChange = { onOptionsChange(options.copy(writeLinkFormat = it)) },
                    modifier = Modifier.weight(1f),
                )
                DropdownField(
                    label = stringResource(R.string.adv_convert_thumbnails),
                    value = options.convertThumbnails,
                    options = listOf("", "jpg", "png", "webp", "none"),
                    optionLabel = { if (it.isBlank()) offLabel else it.uppercase() },
                    onValueChange = { onOptionsChange(options.copy(convertThumbnails = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DropdownField(
                    label = stringResource(R.string.adv_fixup),
                    value = options.fixupPolicy,
                    options = listOf("", "never", "warn", "detect_or_warn", "force"),
                    optionLabel = { if (it.isBlank()) offLabel else it },
                    onValueChange = { onOptionsChange(options.copy(fixupPolicy = it)) },
                    modifier = Modifier.weight(1f),
                )
                DropdownField(
                    label = stringResource(R.string.adv_mark_watched),
                    value = options.markWatchedMode,
                    options = listOf("", "mark", "no"),
                    optionLabel = {
                        when (it) {
                            "mark" -> markWatchedYesLabel
                            "no" -> markWatchedNoLabel
                            else -> offLabel
                        }
                    },
                    onValueChange = { onOptionsChange(options.copy(markWatchedMode = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            OptionTextField(
                label = stringResource(R.string.adv_parse_metadata),
                value = options.parseMetadata,
                onValueChange = { onOptionsChange(options.copy(parseMetadata = it)) },
                placeholder = "title:%(artist)s - %(title)s",
            )
            OptionTextField(
                label = stringResource(R.string.adv_replace_metadata_fields),
                value = options.replaceMetadataFields,
                onValueChange = { onOptionsChange(options.copy(replaceMetadataFields = it)) },
                placeholder = "title,description",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.adv_replace_metadata_regex),
                    value = options.replaceMetadataRegex,
                    onValueChange = { onOptionsChange(options.copy(replaceMetadataRegex = it)) },
                    modifier = Modifier.weight(1f),
                )
                OptionTextField(
                    label = stringResource(R.string.adv_replace_metadata_with),
                    value = options.replaceMetadataReplacement,
                    onValueChange = { onOptionsChange(options.copy(replaceMetadataReplacement = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
