package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.icons.filled.ExpandLess
import com.wyzro.cassandra.ui.icons.filled.ExpandMore
@Composable
internal fun SummaryRow(
    options: DownloadOptions,
    metadata: MediaMetadata?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val sizeBytes = remember(metadata, options) {
        when {
            metadata == null -> 0L
            options.formatSelector.isNotBlank() -> metadata.formats
                .firstOrNull { formatSelectorFor(it) == options.formatSelector }
                ?.estimatedSizeBytes ?: 0L
            options.mode == DownloadMode.VIDEO ->
                LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
            options.mode == DownloadMode.AUDIO -> LibraryInsights.estimateAudioBytes(
                metadata.formats,
                metadata.durationSeconds,
                options.audioFormat,
                options.audioQuality,
            )
            else -> 0L
        }
    }
    val summary = buildList {
        add(modeLabel(options.mode))
        when (options.mode) {
            DownloadMode.VIDEO -> add(
                presetLabel(
                    if (options.formatSelector.isBlank()) {
                        options.preset
                    } else {
                        QualityPreset.CUSTOM_FORMAT
                    },
                ),
            )
            DownloadMode.AUDIO -> add(options.audioFormat.uppercase())
            DownloadMode.SUBTITLES -> {
                val languages = selectedSubtitleLanguages(options)
                if (languages.isNotEmpty()) add(languages.joinToString(", "))
            }
            DownloadMode.CUSTOM -> Unit
        }
        if (sizeBytes > 0) add(Formatting.bytes(sizeBytes))
    }.joinToString(" \u00b7 ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                summary,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = onToggle) {
                Text(
                    if (expanded) {
                        stringResource(R.string.preview_hide)
                    } else {
                        stringResource(R.string.preview_change)
                    },
                )
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            }
        }
        if (metadata != null && metadata.subtitles.isNotEmpty() &&
            options.mode != DownloadMode.SUBTITLES
        ) {
            val languages = selectedSubtitleLanguages(options)
            if (languages.isNotEmpty() &&
                (options.writeSubtitles || options.writeAutoSubtitles || options.embedSubtitles)
            ) {
                Text(
                    stringResource(
                        R.string.preview_subtitles_summary,
                        languages.joinToString(", "),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommonOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata?,
    showModeAndPreset: Boolean,
    showEstimate: Boolean,
    showMusic: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showModeAndPreset) {
            val modeLabels = DownloadMode.entries.associateWith { modeLabel(it) }
            DropdownField(
                label = stringResource(R.string.download_mode),
                value = options.mode,
                options = DownloadMode.entries,
                optionLabel = { modeLabels.getValue(it) },
                onValueChange = { mode -> onOptionsChange(options.copy(mode = mode)) },
            )
            if (options.mode == DownloadMode.VIDEO) {
                val presetOptions = QualityPreset.entries
                    .filter { it != QualityPreset.CUSTOM_FORMAT }
                val presetLabels = QualityPreset.entries.associateWith { presetLabel(it) }
                val selectedPreset = if (options.formatSelector.isBlank()) {
                    options.preset
                } else {
                    QualityPreset.CUSTOM_FORMAT
                }
                DropdownField(
                    label = stringResource(R.string.quality),
                    value = selectedPreset,
                    options = presetOptions,
                    optionLabel = { presetLabels.getValue(it) },
                    onValueChange = { preset ->
                        onOptionsChange(options.copy(preset = preset, formatSelector = ""))
                    },
                )
            }

            if (showEstimate && options.mode == DownloadMode.VIDEO && metadata != null) {
                val estimate = remember(metadata.formats, options.preset) {
                    LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
                }
                if (estimate > 0) {
                    Text(
                        stringResource(R.string.estimate_preset, Formatting.bytes(estimate)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (options.mode == DownloadMode.AUDIO) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DropdownField(
                        label = stringResource(R.string.audio_format),
                        value = options.audioFormat,
                        options = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best"),
                        optionLabel = { it.uppercase() },
                        onValueChange = { onOptionsChange(options.copy(audioFormat = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    val levelLabel = stringResource(R.string.audio_level, "")
                    DropdownField(
                        label = stringResource(R.string.audio_quality),
                        value = options.audioQuality,
                        options = listOf("0", "2", "5", "9", "320K", "192K", "128K"),
                        optionLabel = { if (it.length == 1) levelLabel.trim() + " " + it else it },
                        onValueChange = { onOptionsChange(options.copy(audioQuality = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (showMusic && options.mode == DownloadMode.AUDIO) {
            MusicOptions(
                options = options,
                onOptionsChange = onOptionsChange,
                metadata = metadata,
            )
        }

        if (metadata != null && metadata.subtitles.isNotEmpty()) {
            SubtitleLanguagePicker(
                tracks = metadata.subtitles,
                options = options,
                onOptionsChange = onOptionsChange,
            )
        }
    }
}
