package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SectionTitle
import androidx.compose.runtime.setValue

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadOptionsEditor(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata? = null,
    cookieProfiles: List<CookieProfileUi> = emptyList(),
    templates: List<TemplateUi> = emptyList(),
    onApplyTemplate: (TemplateUi) -> Unit = {},
    showModeAndPreset: Boolean = true,
    summaryFirst: Boolean = false,
    reduceMotion: Boolean = false,
    advancedContent: (@Composable () -> Unit)? = null,
) {
    var changeExpanded by rememberSaveable(metadata?.id) { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (summaryFirst) {
            SummaryRow(
                options = options,
                metadata = metadata,
                expanded = changeExpanded,
                onToggle = { changeExpanded = !changeExpanded },
            )
            if (changeExpanded) {
                CommonOptions(
                    options = options,
                    onOptionsChange = onOptionsChange,
                    metadata = metadata,
                    showModeAndPreset = showModeAndPreset,
                    showEstimate = false,
                )
            }
        } else {
            CommonOptions(
                options = options,
                onOptionsChange = onOptionsChange,
                metadata = metadata,
                showModeAndPreset = showModeAndPreset,
                showEstimate = true,
            )
            AccountAndTemplates(
                options = options,
                onOptionsChange = onOptionsChange,
                cookieProfiles = cookieProfiles,
                templates = templates,
                onApplyTemplate = onApplyTemplate,
            )
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = { advancedExpanded = !advancedExpanded },
                contentPadding = PaddingValues(
                    horizontal = 0.dp,
                    vertical = 4.dp,
                ),
            ) {
                Text(
                    if (advancedExpanded) {
                        stringResource(R.string.preview_hide_advanced)
                    } else {
                        stringResource(R.string.preview_advanced)
                    },
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                Icon(
                    if (advancedExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            }
        }

        if (advancedExpanded) {
            AdvancedOptions(
                options = options,
                onOptionsChange = onOptionsChange,
                whenContent = advancedContent,
                accountContent = if (summaryFirst) {
                    {
                        AccountAndTemplates(
                            options = options,
                            onOptionsChange = onOptionsChange,
                            cookieProfiles = cookieProfiles,
                            templates = templates,
                            onApplyTemplate = onApplyTemplate,
                        )
                    }
                } else {
                    null
                },
                exactFormatContent = if (
                    metadata != null && metadata.formats.isNotEmpty() &&
                    options.mode != DownloadMode.SUBTITLES
                ) {
                    {
                        ExactFormatDropdown(
                            formats = metadata.formats.filter { format ->
                                when (options.mode) {
                                    DownloadMode.AUDIO -> format.isAudio && !format.isVideo
                                    else -> format.isVideo || format.isAudio
                                }
                            },
                            formatSelector = options.formatSelector,
                            onFormatSelectorChange = { selector ->
                                onOptionsChange(
                                    if (selector.isBlank()) {
                                        options.copy(
                                            preset = if (options.preset == QualityPreset.CUSTOM_FORMAT) {
                                                QualityPreset.BEST
                                            } else {
                                                options.preset
                                            },
                                            formatSelector = "",
                                        )
                                    } else {
                                        options.copy(
                                            preset = QualityPreset.CUSTOM_FORMAT,
                                            formatSelector = selector,
                                        )
                                    },
                                )
                            },
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}


internal fun formatSelectorFor(format: MediaFormat): String {
    return if (format.isVideo && !format.isAudio) {
        "${format.formatId}+ba/${format.formatId}"
    } else {
        format.formatId
    }
}

internal fun formatLabel(format: MediaFormat): String {
    return buildList {
        if (format.height > 0) add("${format.height}p")
        if (format.fps > 0) add("${format.fps.toInt()} fps")
        if (format.extension.isNotBlank()) add(format.extension.uppercase())
        if (format.videoCodec.isNotBlank() && format.videoCodec != "none") {
            add(format.videoCodec.substringBefore('.'))
        }
        if (format.audioCodec.isNotBlank() && format.audioCodec != "none") {
            add(format.audioCodec.substringBefore('.'))
        }
        if (format.estimatedSizeBytes > 0) add(Formatting.bytes(format.estimatedSizeBytes))
    }.joinToString(" \u00b7 ").ifBlank { format.formatId }
}


internal fun selectedSubtitleLanguages(options: DownloadOptions): List<String> {
    return options.subtitleLanguages
        .split(',')
        .map { it.trim().removeSuffix(".*") }
        .filter { it.isNotBlank() }
        .distinct()
}


internal fun toggleSubtitleLanguage(
    track: SubtitleTrack,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
) {
    val languages = options.subtitleLanguages
        .split(',')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toMutableList()
    val selected = languages.any { it.removeSuffix(".*") == track.language }
    if (selected) {
        languages.removeAll { it.removeSuffix(".*") == track.language }
    } else {
        languages += "${track.language}.*"
    }
    onOptionsChange(
        options.copy(
            writeSubtitles = if (track.automatic) options.writeSubtitles else true,
            writeAutoSubtitles = if (track.automatic) true else options.writeAutoSubtitles,
            subtitleLanguages = languages.distinct().joinToString(","),
        ),
    )
}


@Composable
internal fun modeLabel(mode: DownloadMode): String {
    return stringResource(
        when (mode) {
            DownloadMode.VIDEO -> R.string.mode_video
            DownloadMode.AUDIO -> R.string.mode_audio
            DownloadMode.SUBTITLES -> R.string.mode_subtitles
            DownloadMode.CUSTOM -> R.string.mode_custom
        },
    )
}

@Composable
internal fun presetLabel(preset: QualityPreset): String {
    return when (preset) {
        QualityPreset.BEST -> stringResource(R.string.quality_best)
        QualityPreset.P2160 -> "2160p"
        QualityPreset.P1440 -> "1440p"
        QualityPreset.P1080 -> "1080p"
        QualityPreset.P720 -> "720p"
        QualityPreset.P480 -> "480p"
        QualityPreset.P360 -> "360p"
        QualityPreset.DATA_SAVER -> stringResource(R.string.quality_data_saver)
        QualityPreset.COMPATIBILITY -> stringResource(R.string.quality_compatible)
        QualityPreset.CUSTOM_FORMAT -> stringResource(R.string.mode_custom)
    }
}
