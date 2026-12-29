package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommonOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata?,
    showModeAndPreset: Boolean,
    showEstimate: Boolean,
    showMusic: Boolean = true,
    defaultOptions: DownloadOptions = DownloadOptions(),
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
                defaultOptions = defaultOptions,
            )
        }
    }
}
