package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.DownloadSections
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.FeatureDocsSummary
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.OptionTextField

@Composable
internal fun AdvancedEditingSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    val offLabel = stringResource(R.string.adv_off)
    AdvancedGroup(
        title = stringResource(R.string.edit_section),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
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
        }
        if (group < 0 || group == 1) {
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
                info = FeatureInfo(
                    title = stringResource(R.string.info_dearrow_title),
                    body = stringResource(R.string.info_dearrow_body),
                    docsUrl = "https://github.com/ajayyy/SponsorBlock",
                ),
            )
        }
    }
}

@Composable
internal fun AdvancedSponsorBlockSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_sponsorblock_clips_and_chapters),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            FeatureDocsSummary(
                FeatureInfo(
                    title = stringResource(R.string.info_sponsorblock_title),
                    body = stringResource(R.string.info_sponsorblock_body),
                    docsUrl = "https://github.com/ajayyy/SponsorBlock",
                ),
            )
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
        }
        if (group < 0 || group == 1) {
            SwitchOption(
                title = stringResource(R.string.ui_split_by_chapters),
                checked = options.splitChapters,
                onCheckedChange = { onOptionsChange(options.copy(splitChapters = it)) },
                info = FeatureInfo(
                    title = stringResource(R.string.info_chapters_title),
                    body = stringResource(R.string.info_chapters_body),
                ),
            )
            OptionTextField(
                label = stringResource(R.string.ui_remove_chapters),
                value = options.removeChapters,
                onValueChange = { onOptionsChange(options.copy(removeChapters = it)) },
                placeholder = "intro|outro",
            )
        }
    }
}

@Composable
internal fun AdvancedFilesSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_files),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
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
        }
        if (group < 0 || group == 1) {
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
        }
        if (group < 0 || group == 2) {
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
}
