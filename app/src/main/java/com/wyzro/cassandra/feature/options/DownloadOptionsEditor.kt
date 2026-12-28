package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.util.Formatting

/**
 * Full options editor for Settings defaults, templates, and observed
 * sources. The download flow does not use this editor: it shows a
 * minimal preview, a format page, and a customize page, while
 * advanced values come from Settings defaults.
 */
@Composable
fun DownloadOptionsEditor(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata? = null,
    cookieProfiles: List<CookieProfileUi> = emptyList(),
    templates: List<TemplateUi> = emptyList(),
    onApplyTemplate: (TemplateUi) -> Unit = {},
    showModeAndPreset: Boolean = true,
    showAdvanced: Boolean = true,
    defaultOptions: DownloadOptions = DownloadOptions(),
    inlineAdvancedCategory: Boolean = false,
) {
    DownloadOptionsDefaultScope(
        defaults = defaultOptions,
        current = options,
        onCurrentChange = onOptionsChange,
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CommonOptions(
            options = options,
            onOptionsChange = onOptionsChange,
            metadata = metadata,
            showModeAndPreset = showModeAndPreset,
            showEstimate = true,
            defaultOptions = defaultOptions,
        )
        AccountAndTemplates(
            options = options,
            onOptionsChange = onOptionsChange,
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = onApplyTemplate,
            defaultOptions = defaultOptions,
        )
        if (showAdvanced) {
            AdvancedOptions(
                options = options,
                onOptionsChange = onOptionsChange,
                defaultOptions = defaultOptions,
                inlineCategory = inlineAdvancedCategory,
            )
        }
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
