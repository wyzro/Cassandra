package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.DownloadSections
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.StockSearchField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
@Composable
internal fun AdvancedGroup(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    visible: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!visible) return
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(horizontal = 0.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier.padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    whenContent: (@Composable () -> Unit)? = null,
    accountContent: (@Composable () -> Unit)? = null,
    exactFormatContent: (@Composable () -> Unit)? = null,
) {
    var openGroup by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    fun matches(keywords: String): Boolean {
        val needle = query.trim().lowercase()
        return needle.isBlank() || keywords.lowercase().contains(needle)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StockSearchField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.adv_search_options),
            leadingIcon = {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                )
            },
        )
        if (whenContent != null) {
            AdvancedGroup(
                title = stringResource(R.string.preview_when),
                expanded = query.isNotBlank() || openGroup == "preview_when",
                onToggle = { openGroup = if (openGroup == "preview_when") null else "preview_when" },
            ) {
                whenContent()
            }
        }
        if (accountContent != null) {
            accountContent()
        }
        AdvancedFormatSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("format sort merge remux recode audio streams video streams free check hls keep video"),
            expanded = query.isNotBlank() || openGroup == "ui_format_and_processing",
            onToggle = { openGroup = if (openGroup == "ui_format_and_processing") null else "ui_format_and_processing" },
            exactFormatContent = exactFormatContent,
        )
        AdvancedPlaylistSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("playlist reverse random items max date views title filter break errors lazy archive selection"),
            expanded = query.isNotBlank() || openGroup == "adv_playlist",
            onToggle = { openGroup = if (openGroup == "adv_playlist") null else "adv_playlist" },
        )
        AdvancedSubtitlesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("subtitle caption metadata thumbnail description info json comments link convert fixup watched parse replace embed music lyrics artist album cover title"),
            expanded = query.isNotBlank() || openGroup == "ui_subtitles_and_metadata",
            onToggle = { openGroup = if (openGroup == "ui_subtitles_and_metadata") null else "ui_subtitles_and_metadata" },
        )
        AdvancedEditingSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("editing crop aspect trim range cut burn subtitle dearrow sponsorblock preview segment keyframe"),
            expanded = query.isNotBlank() || openGroup == "edit_section",
            onToggle = { openGroup = if (openGroup == "edit_section") null else "edit_section" },
        )
        AdvancedSponsorBlockSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("sponsorblock chapter split remove"),
            expanded = query.isNotBlank() || openGroup == "ui_sponsorblock_clips_and_chapters",
            onToggle = { openGroup = if (openGroup == "ui_sponsorblock_clips_and_chapters") null else "ui_sponsorblock_clips_and_chapters" },
        )
        AdvancedFilesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("file filename template restrict trim archive overwrite resume windows mtime fragments size playlist metafiles"),
            expanded = query.isNotBlank() || openGroup == "ui_files",
            onToggle = { openGroup = if (openGroup == "ui_files") null else "ui_files" },
        )
        AdvancedNetworkSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("network aria2c fragment rate proxy ipv4 ipv6 timeout retries sleep chunk certificate source address extractor file access"),
            expanded = query.isNotBlank() || openGroup == "ui_network_and_downloader",
            onToggle = { openGroup = if (openGroup == "ui_network_and_downloader") null else "ui_network_and_downloader" },
        )
        AdvancedExtractorSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("extractor match filter po token javascript impersonate user agent referer header geo age live wait"),
            expanded = query.isNotBlank() || openGroup == "ui_extractor_and_request",
            onToggle = { openGroup = if (openGroup == "ui_extractor_and_request") null else "ui_extractor_and_request" },
        )
        AdvancedCustomSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches("custom arguments command yt-dlp"),
            expanded = query.isNotBlank() || openGroup == "ui_custom_arguments",
            onToggle = { openGroup = if (openGroup == "ui_custom_arguments") null else "ui_custom_arguments" },
        )
    }
}

@Composable
internal fun AdvancedFormatSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    exactFormatContent: (@Composable () -> Unit)?,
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

@Composable
internal fun AdvancedPlaylistSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.adv_playlist_and_selection),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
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

@Composable
internal fun AdvancedSubtitlesSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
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
        if (options.mode != DownloadMode.AUDIO) {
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

@Composable
internal fun AdvancedEditingSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val offLabel = stringResource(R.string.adv_off)
    AdvancedGroup(
        title = stringResource(R.string.edit_section),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        DropdownField(
            label = stringResource(R.string.edit_crop),
            value = options.cropAspect,
            options = CropAspect.entries,
            optionLabel = { aspect ->
                when (aspect) {
                    CropAspect.OFF -> offLabel
                    CropAspect.RATIO_16_9 -> "16:9"
                    CropAspect.RATIO_9_16 -> "9:16"
                    CropAspect.RATIO_1_1 -> "1:1"
                    CropAspect.RATIO_4_3 -> "4:3"
                }
            },
            onValueChange = { onOptionsChange(options.copy(cropAspect = it)) },
            supportingText = stringResource(R.string.edit_crop_sub),
        )
        val trimError = DownloadSections.validationError(options.downloadSections)
        OptionTextField(
            label = stringResource(R.string.edit_trim_ranges),
            value = options.downloadSections,
            onValueChange = { onOptionsChange(options.copy(downloadSections = it)) },
            placeholder = "*00:01:00-00:02:30; *00:05:00-inf",
            supportingText = trimError ?: stringResource(R.string.edit_trim_ranges_sub),
            singleLine = false,
            isError = trimError != null,
        )
        SwitchOption(
            title = stringResource(R.string.ui_force_keyframes_at_cuts),
            checked = options.forceKeyframesAtCuts,
            onCheckedChange = { onOptionsChange(options.copy(forceKeyframesAtCuts = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.edit_burn_subtitles),
            subtitle = stringResource(R.string.edit_burn_subtitles_sub),
            checked = options.burnSubtitles,
            onCheckedChange = { onOptionsChange(options.copy(burnSubtitles = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.edit_preview_segments),
            subtitle = stringResource(R.string.edit_preview_segments_sub),
            checked = options.previewSegments,
            onCheckedChange = { onOptionsChange(options.copy(previewSegments = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.edit_dearrow),
            subtitle = stringResource(R.string.edit_dearrow_sub),
            checked = options.deArrow,
            onCheckedChange = { onOptionsChange(options.copy(deArrow = it)) },
        )
    }
}

@Composable
internal fun AdvancedSponsorBlockSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_sponsorblock_clips_and_chapters),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        DropdownField(
            label = stringResource(R.string.ui_sponsorblock),
            value = options.sponsorBlockMode,
            options = SponsorBlockMode.entries,
            optionLabel = { it.name.lowercase().replaceFirstChar { char -> char.uppercase() } },
            onValueChange = { onOptionsChange(options.copy(sponsorBlockMode = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.ui_sponsorblock_categories),
            value = options.sponsorBlockCategories,
            onValueChange = { onOptionsChange(options.copy(sponsorBlockCategories = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.ui_sponsorblock_api),
            value = options.sponsorBlockApi,
            onValueChange = { onOptionsChange(options.copy(sponsorBlockApi = it)) },
            placeholder = "https://sponsor.ajay.app",
            keyboardType = KeyboardType.Uri,
        )
        OptionTextField(
            label = stringResource(R.string.adv_sponsorblock_chapter_title),
            value = options.sponsorBlockChapterTitle,
            onValueChange = { onOptionsChange(options.copy(sponsorBlockChapterTitle = it)) },
            placeholder = "[SponsorBlock]: %(category_names)l",
        )
        SwitchOption(
            title = stringResource(R.string.ui_split_by_chapters),
            checked = options.splitChapters,
            onCheckedChange = { onOptionsChange(options.copy(splitChapters = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.ui_remove_chapters),
            value = options.removeChapters,
            onValueChange = { onOptionsChange(options.copy(removeChapters = it)) },
            placeholder = "intro|outro",
        )
    }
}

@Composable
internal fun AdvancedFilesSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_files),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        val filenameTemplateError = Arguments.validateFilenameTemplate(options.filenameTemplate)
        OptionTextField(
            label = stringResource(R.string.ui_filename_template),
            value = options.filenameTemplate,
            onValueChange = { onOptionsChange(options.copy(filenameTemplate = it)) },
            supportingText = filenameTemplateError.orEmpty(),
            singleLine = false,
            isError = filenameTemplateError != null,
        )
        SwitchOption(
            title = stringResource(R.string.ui_restrict_filenames_to_ascii),
            checked = options.restrictFilenames,
            onCheckedChange = { onOptionsChange(options.copy(restrictFilenames = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.ui_trim_filename_length),
            value = if (options.trimFilenames == 0) "" else options.trimFilenames.toString(),
            onValueChange = {
                onOptionsChange(options.copy(trimFilenames = it.toIntOrNull() ?: 0))
            },
            keyboardType = KeyboardType.Number,
            placeholder = "0 = off",
        )
        SwitchOption(
            title = stringResource(R.string.ui_use_download_archive),
            subtitle = stringResource(R.string.ui_skip_media_already_recorded_in_the_archive),
            checked = options.downloadArchive,
            onCheckedChange = { onOptionsChange(options.copy(downloadArchive = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.ui_do_not_overwrite_files),
            checked = options.noOverwrites,
            onCheckedChange = { onOptionsChange(options.copy(noOverwrites = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.ui_resume_partial_files),
            checked = options.continueDownload,
            onCheckedChange = { onOptionsChange(options.copy(continueDownload = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.adv_force_overwrites),
            checked = options.forceOverwrites,
            onCheckedChange = {
                onOptionsChange(
                    options.copy(
                        forceOverwrites = it,
                        noOverwrites = if (it) false else options.noOverwrites,
                    ),
                )
            },
        )
        SwitchOption(
            title = stringResource(R.string.adv_windows_filenames),
            checked = options.windowsFilenames,
            onCheckedChange = { onOptionsChange(options.copy(windowsFilenames = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.adv_no_mtime),
            checked = options.noMtime,
            onCheckedChange = { onOptionsChange(options.copy(noMtime = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.adv_keep_fragments),
            checked = options.keepFragments,
            onCheckedChange = { onOptionsChange(options.copy(keepFragments = it)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = stringResource(R.string.adv_min_file_size),
                value = options.minFileSize,
                onValueChange = { onOptionsChange(options.copy(minFileSize = it)) },
                placeholder = "50k",
                modifier = Modifier.weight(1f),
            )
            OptionTextField(
                label = stringResource(R.string.adv_max_file_size),
                value = options.maxFileSize,
                onValueChange = { onOptionsChange(options.copy(maxFileSize = it)) },
                placeholder = "500M",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun AdvancedNetworkSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_network_and_downloader),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        SwitchOption(
            title = stringResource(R.string.ui_use_aria2c),
            subtitle = stringResource(R.string.ui_faster_for_some_http_downloads_with_native_fallb),
            checked = options.useAria2c,
            onCheckedChange = { onOptionsChange(options.copy(useAria2c = it)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = stringResource(R.string.ui_aria2c_connections),
                value = options.aria2cConnections,
                onValueChange = { onOptionsChange(options.copy(aria2cConnections = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_concurrent_fragments),
                value = options.concurrentFragments,
                onValueChange = { onOptionsChange(options.copy(concurrentFragments = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = stringResource(R.string.ui_rate_limit),
                value = options.rateLimit,
                onValueChange = { onOptionsChange(options.copy(rateLimit = it)) },
                placeholder = "5M",
                modifier = Modifier.weight(1f),
            )
            OptionTextField(
                label = stringResource(R.string.ui_throttled_rate),
                value = options.throttledRate,
                onValueChange = { onOptionsChange(options.copy(throttledRate = it)) },
                placeholder = "100K",
                modifier = Modifier.weight(1f),
            )
        }
        OptionTextField(
            label = stringResource(R.string.ui_proxy),
            value = options.proxy,
            onValueChange = { onOptionsChange(options.copy(proxy = it)) },
            placeholder = "socks5://host:1080",
            supportingText = stringResource(R.string.ui_proxy_credentials_are_redacted_from_logs),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchOption(
                title = stringResource(R.string.ui_force_ipv4),
                checked = options.forceIpv4,
                onCheckedChange = {
                    onOptionsChange(options.copy(forceIpv4 = it, forceIpv6 = if (it) false else options.forceIpv6))
                },
            )
            SwitchOption(
                title = stringResource(R.string.ui_force_ipv6),
                checked = options.forceIpv6,
                onCheckedChange = {
                    onOptionsChange(options.copy(forceIpv6 = it, forceIpv4 = if (it) false else options.forceIpv4))
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = stringResource(R.string.ui_socket_timeout),
                value = options.socketTimeoutSeconds,
                onValueChange = { onOptionsChange(options.copy(socketTimeoutSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_retries),
                value = options.retries,
                onValueChange = { onOptionsChange(options.copy(retries = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_fragment_retries),
                value = options.fragmentRetries,
                onValueChange = { onOptionsChange(options.copy(fragmentRetries = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = stringResource(R.string.ui_sleep_requests),
                value = options.sleepRequestsSeconds,
                onValueChange = { onOptionsChange(options.copy(sleepRequestsSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_sleep_interval),
                value = options.sleepIntervalSeconds,
                onValueChange = { onOptionsChange(options.copy(sleepIntervalSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_max_sleep),
                value = options.maxSleepIntervalSeconds,
                onValueChange = { onOptionsChange(options.copy(maxSleepIntervalSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = stringResource(R.string.adv_extractor_retries),
                value = options.extractorRetries,
                onValueChange = { onOptionsChange(options.copy(extractorRetries = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.adv_file_access_retries),
                value = options.fileAccessRetries,
                onValueChange = { onOptionsChange(options.copy(fileAccessRetries = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = stringResource(R.string.adv_retry_sleep),
                value = options.retrySleep,
                onValueChange = { onOptionsChange(options.copy(retrySleep = it)) },
                placeholder = "fragment:exp=1:20",
                modifier = Modifier.weight(1f),
            )
            OptionTextField(
                label = stringResource(R.string.adv_http_chunk_size),
                value = options.httpChunkSize,
                onValueChange = { onOptionsChange(options.copy(httpChunkSize = it)) },
                placeholder = "10M",
                modifier = Modifier.weight(1f),
            )
        }
        OptionTextField(
            label = stringResource(R.string.adv_source_address),
            value = options.sourceAddress,
            onValueChange = { onOptionsChange(options.copy(sourceAddress = it)) },
            placeholder = "192.168.1.2",
        )
        SwitchOption(
            title = stringResource(R.string.adv_abort_unavailable_fragments),
            checked = options.abortOnUnavailableFragments,
            onCheckedChange = { onOptionsChange(options.copy(abortOnUnavailableFragments = it)) },
        )
        SwitchOption(
            title = stringResource(R.string.adv_no_check_certificates),
            checked = options.noCheckCertificates,
            onCheckedChange = { onOptionsChange(options.copy(noCheckCertificates = it)) },
        )
    }
}

@Composable
internal fun AdvancedExtractorSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_extractor_and_request),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        OptionTextField(
            label = stringResource(R.string.ui_match_filters),
            value = options.matchFilters,
            onValueChange = { onOptionsChange(options.copy(matchFilters = it)) },
            placeholder = "duration > 60 & !is_live",
        )
        OptionTextField(
            label = stringResource(R.string.ui_break_match_filters),
            value = options.breakMatchFilters,
            onValueChange = { onOptionsChange(options.copy(breakMatchFilters = it)) },
        )
        val extractorArgumentsError =
            Arguments.validateExtractorArguments(options.extractorArguments)
        OptionTextField(
            label = stringResource(R.string.ui_extractor_arguments),
            value = options.extractorArguments,
            onValueChange = { onOptionsChange(options.copy(extractorArguments = it)) },
            placeholder = "youtube:player_client=default",
            supportingText = extractorArgumentsError.orEmpty(),
            singleLine = false,
            isError = extractorArgumentsError != null,
        )
        // Masked by default like other credentials, with a show toggle.
        // OptionTextField has no visual-transformation support, so this
        // one field uses the stock OutlinedTextField directly.
        var poTokenVisible by remember { mutableStateOf(false) }
        val poTokenError = Arguments.validatePoToken(options.poToken)
        OutlinedTextField(
            value = options.poToken,
            onValueChange = { onOptionsChange(options.copy(poToken = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.ui_po_token)) },
            placeholder = { Text("mweb.gvs+TOKEN") },
            supportingText = {
                Text(
                    poTokenError ?: stringResource(
                        R.string.ui_stored_with_this_task_tokens_are_short_lived_and,
                    ),
                )
            },
            isError = poTokenError != null,
            singleLine = false,
            minLines = 2,
            maxLines = 5,
            visualTransformation = if (poTokenVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { poTokenVisible = !poTokenVisible }) {
                    Icon(
                        if (poTokenVisible) {
                            Icons.Filled.VisibilityOff
                        } else {
                            Icons.Filled.Visibility
                        },
                        contentDescription = stringResource(
                            if (poTokenVisible) {
                                R.string.ui_hide_po_token
                            } else {
                                R.string.ui_show_po_token
                            },
                        ),
                    )
                }
            },
        )
        val jsRuntimeError = Arguments.validateJsRuntime(options.jsRuntime)
        OptionTextField(
            label = stringResource(R.string.ui_javascript_runtime),
            value = options.jsRuntime,
            onValueChange = { onOptionsChange(options.copy(jsRuntime = it)) },
            supportingText = jsRuntimeError
                ?: stringResource(R.string.ui_quickjs_is_bundled_other_runtimes_require_a_comp),
            isError = jsRuntimeError != null,
        )
        OptionTextField(
            label = stringResource(R.string.ui_tls_impersonation_target),
            value = options.impersonate,
            onValueChange = { onOptionsChange(options.copy(impersonate = it)) },
            placeholder = "chrome",
            supportingText = stringResource(R.string.ui_requires_an_engine_build_with_curl_cffi_support),
        )
        OptionTextField(
            label = stringResource(R.string.ui_user_agent),
            value = options.userAgent,
            onValueChange = { onOptionsChange(options.copy(userAgent = it)) },
            singleLine = false,
        )
        OptionTextField(
            label = stringResource(R.string.ui_referer),
            value = options.referer,
            onValueChange = { onOptionsChange(options.copy(referer = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.ui_http_headers),
            value = options.httpHeaders,
            onValueChange = { onOptionsChange(options.copy(httpHeaders = it)) },
            placeholder = "Accept-Language: en-US",
            supportingText = stringResource(R.string.ui_one_header_per_line),
            singleLine = false,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = stringResource(R.string.ui_geo_bypass_country),
                value = options.geoBypassCountry,
                onValueChange = { onOptionsChange(options.copy(geoBypassCountry = it.uppercase().take(2))) },
                placeholder = "ID",
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(R.string.ui_age_limit),
                value = options.ageLimit,
                onValueChange = { onOptionsChange(options.copy(ageLimit = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        SwitchOption(
            title = stringResource(R.string.ui_live_from_start),
            checked = options.liveFromStart,
            onCheckedChange = { onOptionsChange(options.copy(liveFromStart = it)) },
        )
        NumberField(
            label = stringResource(R.string.ui_wait_for_video_seconds),
            value = options.waitForVideoSeconds,
            onValueChange = { onOptionsChange(options.copy(waitForVideoSeconds = it)) },
        )
    }
}

@Composable
internal fun AdvancedCustomSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_custom_arguments),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        val customArgumentsError =
            Arguments.validateCustomArgumentText(options.customArguments)
        OptionTextField(
            label = stringResource(R.string.ui_additional_yt_dlp_arguments),
            value = options.customArguments,
            onValueChange = { onOptionsChange(options.copy(customArguments = it)) },
            placeholder = "--no-mtime --write-comments",
            supportingText = customArgumentsError
                ?: stringResource(R.string.ui_dangerous_execution_and_filesystem_options_are_b),
            singleLine = false,
            isError = customArgumentsError != null,
        )
        if (options.mode == DownloadMode.CUSTOM || options.customCommand.isNotBlank()) {
            val customCommandError = Arguments.validateCustomArgumentText(
                options.customCommand,
                allowUrlPlaceholder = true,
            )
            OptionTextField(
                label = stringResource(R.string.ui_custom_command_arguments),
                value = options.customCommand,
                onValueChange = { onOptionsChange(options.copy(customCommand = it)) },
                placeholder = "-f bv*+ba/b {url}",
                supportingText = customCommandError
                    ?: stringResource(R.string.ui_cassandra_appends_the_url_when_url_is_omitted),
                singleLine = false,
                isError = customCommandError != null,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun SwitchOption(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (subtitle.isBlank()) {
            null
        } else {
            { Text(subtitle) }
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(enabled = enabled, role = Role.Switch) {
            onCheckedChange(!checked)
        },
    )
}

@Composable
internal fun NumberField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    OptionTextField(
        label = label,
        value = value.toString(),
        onValueChange = { onValueChange(it.filter { char -> char.isDigit() }.toIntOrNull() ?: 0) },
        modifier = modifier,
        keyboardType = KeyboardType.Number,
    )
}
