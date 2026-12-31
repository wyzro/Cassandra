package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.FeatureInfoButton
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.icons.filled.Movie
import com.wyzro.cassandra.ui.icons.filled.MusicNote
import com.wyzro.cassandra.ui.icons.filled.Subtitles
import com.wyzro.cassandra.ui.icons.filled.Terminal
import com.wyzro.cassandra.ui.icons.filled.ViewAgenda
import java.text.NumberFormat
import java.util.Locale

/** Pages of the download flow after the media preview. */
enum class DownloadFlowPage {
    PREVIEW,
    FORMAT,
    CUSTOMIZE,
}

/**
 * Exact size in megabytes plus the byte count, for example
 * "0.53 MB (551,234 bytes)". A leading "~" marks an estimate.
 */
@Composable
internal fun exactSizeLabel(bytes: Long, approximate: Boolean = false): String {
    if (bytes <= 0) return stringResource(R.string.format_unknown_size)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val megabytes = String.format(locale, "%.2f MB", bytes / 1_000_000.0)
    val grouped = NumberFormat.getIntegerInstance(locale).format(bytes)
    val label = stringResource(R.string.size_exact, megabytes, grouped)
    return if (approximate) "~$label" else label
}

/** Short size for summaries, in decimal units. */
internal fun shortSizeLabel(bytes: Long): String {
    if (bytes <= 0) return ""
    return when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.2f MB", bytes / 1e6)
        bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1e3)
        else -> "$bytes B"
    }
}

internal fun bestAudioBytes(metadata: MediaMetadata?): Long =
    metadata?.formats
        ?.filter { it.isAudio && !it.isVideo && it.estimatedSizeBytes > 0 }
        ?.maxByOrNull { it.audioBitrateKbps }
        ?.estimatedSizeBytes ?: 0L

/** Audio output estimate for the chosen container and quality. */
internal fun audioOutputBytes(
    metadata: MediaMetadata?,
    options: DownloadOptions,
): Long = metadata?.let {
    LibraryInsights.estimateAudioBytes(
        formats = it.formats,
        durationSeconds = it.durationSeconds,
        audioFormat = options.audioFormat,
        audioQuality = options.audioQuality,
    )
} ?: 0L

/** Size a format row represents, including merged audio when needed. */
internal fun formatRowBytes(format: MediaFormat, metadata: MediaMetadata?): Long {
    val own = format.estimatedSizeBytes
    if (own <= 0) return 0
    return if (format.isVideo && !format.isAudio) {
        own + bestAudioBytes(metadata)
    } else {
        own
    }
}

internal fun summarySizeBytes(
    options: DownloadOptions,
    metadata: MediaMetadata?,
): Long {
    if (metadata == null) return 0
    if (options.formatSelector.isNotBlank()) {
        val format = metadata.formats.firstOrNull {
            formatSelectorFor(it) == options.formatSelector
        }
        if (format != null) return formatRowBytes(format, metadata)
    }
    return when (options.mode) {
        DownloadMode.VIDEO ->
            LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
        DownloadMode.AUDIO -> audioOutputBytes(metadata, options)
        else -> 0L
    }
}

internal fun summaryResolution(
    options: DownloadOptions,
    metadata: MediaMetadata?,
): String {
    if (metadata == null || options.mode != DownloadMode.VIDEO) return ""
    if (options.formatSelector.isNotBlank()) {
        val height = metadata.formats.firstOrNull {
            formatSelectorFor(it) == options.formatSelector
        }?.height ?: 0
        return if (height > 0) "${height}p" else ""
    }
    val cap = when (options.preset) {
        QualityPreset.P2160 -> 2160
        QualityPreset.P1440 -> 1440
        QualityPreset.P1080 -> 1080
        QualityPreset.P720 -> 720
        QualityPreset.P480, QualityPreset.DATA_SAVER -> 480
        QualityPreset.P360 -> 360
        else -> Int.MAX_VALUE
    }
    val height = metadata.formats
        .filter { it.isVideo && it.height in 1..cap }
        .maxOfOrNull { it.height } ?: 0
    return if (height > 0) "${height}p" else ""
}

/** One-line summary plus a smaller detail line for the chosen format. */
@Composable
internal fun downloadSummary(
    options: DownloadOptions,
    metadata: MediaMetadata?,
): Pair<String, String> {
    val size = summarySizeBytes(options, metadata)
    val title = buildList {
        add(modeLabel(options.mode))
        when (options.mode) {
            DownloadMode.VIDEO -> add(
                if (options.formatSelector.isBlank()) {
                    presetLabel(options.preset)
                } else {
                    summaryResolution(options, metadata)
                        .ifBlank { presetLabel(QualityPreset.CUSTOM_FORMAT) }
                },
            )
            DownloadMode.AUDIO -> add(options.audioFormat.uppercase())
            DownloadMode.SUBTITLES -> {
                val languages = selectedSubtitleLanguages(options)
                if (languages.isNotEmpty()) add(languages.joinToString(", "))
            }
            DownloadMode.CUSTOM -> Unit
        }
        if (size > 0) add(shortSizeLabel(size))
    }.joinToString(" · ")
    val detail = buildList {
        when (options.mode) {
            DownloadMode.VIDEO -> {
                if (options.mergeOutputFormat.isNotBlank()) {
                    add(options.mergeOutputFormat.uppercase())
                }
            }
            DownloadMode.AUDIO -> add(
                stringResource(R.string.audio_quality) + " " + options.audioQuality,
            )
            DownloadMode.SUBTITLES -> add(options.subtitleFormat)
            DownloadMode.CUSTOM -> Unit
        }
        if (size > 0) add(exactSizeLabel(size, approximate = true))
    }.joinToString(" · ")
    return title to detail
}

/**
 * Video / Audio / Subtitle segmented control. Flat tonal segments
 * with no border; the selected segment carries the accent container.
 */
@Composable
internal fun ModeSegmentedControl(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = buildList {
        add(DownloadMode.VIDEO)
        add(DownloadMode.AUDIO)
        add(DownloadMode.SUBTITLES)
        if (options.mode == DownloadMode.CUSTOM) add(DownloadMode.CUSTOM)
    }
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = modes.size,
                ),
                onClick = {
                    if (options.mode != mode) {
                        onOptionsChange(
                            options.copy(
                                mode = mode,
                                formatSelector = if (mode == DownloadMode.SUBTITLES) {
                                    ""
                                } else {
                                    options.formatSelector
                                },
                            ),
                        )
                    }
                },
                selected = options.mode == mode,
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    activeBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    inactiveContainerColor =
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                    inactiveBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
                icon = {},
                label = {
                    Text(modeLabel(mode), maxLines = 1)
                },
            )
        }
    }
}

/**
 * Summary row. Change opens a stock dropdown for the common quality
 * choices; the last item opens the full format page for exact formats.
 */
@Composable
internal fun FormatSummaryRow(
    options: DownloadOptions,
    metadata: MediaMetadata?,
    onOptionsChange: (DownloadOptions) -> Unit,
    onChange: () -> Unit,
) {
    val (title, detail) = downloadSummary(options, metadata)
    var menuExpanded by remember { mutableStateOf(false) }
    val qualityMenu = options.mode == DownloadMode.VIDEO ||
        options.mode == DownloadMode.AUDIO
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when (options.mode) {
                    DownloadMode.VIDEO -> Icons.Filled.Movie
                    DownloadMode.AUDIO -> Icons.Filled.MusicNote
                    DownloadMode.SUBTITLES -> Icons.Filled.Subtitles
                    DownloadMode.CUSTOM -> Icons.Filled.Terminal
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box {
                FilledTonalButton(
                    onClick = {
                        if (qualityMenu) menuExpanded = true else onChange()
                    },
                ) {
                    Text(stringResource(R.string.preview_change))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (options.mode == DownloadMode.VIDEO) {
                        val maxHeight = metadata?.formats
                            ?.filter { it.isVideo }
                            ?.maxOfOrNull { it.height } ?: 0
                        val presets = listOf(
                            QualityPreset.BEST,
                            QualityPreset.P2160,
                            QualityPreset.P1440,
                            QualityPreset.P1080,
                            QualityPreset.P720,
                            QualityPreset.P480,
                            QualityPreset.P360,
                            QualityPreset.COMPATIBILITY,
                            QualityPreset.DATA_SAVER,
                        ).filter { preset ->
                            val cap = when (preset) {
                                QualityPreset.P2160 -> 2160
                                QualityPreset.P1440 -> 1440
                                QualityPreset.P1080 -> 1080
                                QualityPreset.P720 -> 720
                                QualityPreset.P480 -> 480
                                QualityPreset.P360 -> 360
                                else -> 0
                            }
                            cap == 0 || maxHeight == 0 || cap <= maxHeight ||
                                preset == options.preset
                        }
                        presets.forEach { preset ->
                            val selected = options.formatSelector.isBlank() &&
                                options.preset == preset
                            val resolution = summaryResolution(
                                options.copy(preset = preset, formatSelector = ""),
                                metadata,
                            )
                            val estimate = metadata?.let {
                                LibraryInsights.estimatePresetBytes(it.formats, preset)
                            } ?: 0L
                            QualityMenuItem(
                                label = buildList {
                                    add(presetLabel(preset))
                                    if (resolution.isNotBlank() &&
                                        resolution != presetLabel(preset)
                                    ) {
                                        add(resolution)
                                    }
                                }.joinToString(" · "),
                                detail = if (estimate > 0) {
                                    exactSizeLabel(estimate, approximate = true)
                                } else {
                                    ""
                                },
                                selected = selected,
                                onClick = {
                                    menuExpanded = false
                                    onOptionsChange(
                                        options.copy(
                                            preset = preset,
                                            formatSelector = "",
                                        ),
                                    )
                                },
                            )
                        }
                    } else if (options.mode == DownloadMode.AUDIO) {
                        listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best")
                            .forEach { format ->
                                val estimate = audioOutputBytes(
                                    metadata,
                                    options.copy(audioFormat = format),
                                )
                                QualityMenuItem(
                                    label = stringResource(
                                        R.string.format_audio_only,
                                    ) + " · " + format.uppercase(),
                                    detail = if (estimate > 0) {
                                        exactSizeLabel(estimate, approximate = true)
                                    } else {
                                        ""
                                    },
                                    selected = options.formatSelector.isBlank() &&
                                        options.audioFormat == format,
                                    onClick = {
                                        menuExpanded = false
                                        onOptionsChange(
                                            options.copy(
                                                audioFormat = format,
                                                formatSelector = "",
                                            ),
                                        )
                                    },
                                )
                            }
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.format_all)) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.ViewAgenda,
                                    contentDescription = null,
                                )
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onChange()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityMenuItem(
    label: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    label,
                    fontWeight = if (selected) FontWeight.SemiBold else null,
                )
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        onClick = onClick,
        leadingIcon = {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        colors = if (selected) {
            MenuDefaults.itemColors(
                textColor = MaterialTheme.colorScheme.primary,
            )
        } else {
            MenuDefaults.itemColors()
        },
    )
}

/** Customize row; the badge counts active Settings defaults. */
@Composable
internal fun CustomizeRow(
    defaultsActiveCount: Int,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.customize_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (defaultsActiveCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Badge(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                pluralStringResource(
                                    R.plurals.customize_defaults_active,
                                    defaultsActiveCount,
                                    defaultsActiveCount,
                                ),
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.customize_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun codecLabel(codec: String): String {
    val base = codec.substringBefore('.').lowercase()
    return when {
        base.startsWith("avc") || base == "h264" -> "H.264"
        base.startsWith("hev") || base.startsWith("hvc") || base == "h265" -> "H.265"
        base.startsWith("vp9") || base.startsWith("vp09") -> "VP9"
        base.startsWith("av01") -> "AV1"
        base.startsWith("mp4a") -> "AAC"
        base == "opus" -> "Opus"
        base == "vorbis" -> "Vorbis"
        base == "mp3" -> "MP3"
        else -> codec.substringBefore('.').uppercase()
    }
}

@Composable
internal fun FormatChoiceRow(
    title: String,
    detail: String,
    technicalId: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        // The card itself is the radio button for screen readers, so
        // the label and selected state are announced together. The
        // clip keeps the selection ripple inside the card corners.
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardDefaults.shape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else null,
                )
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (technicalId.isNotBlank()) {
                    Text(
                        technicalId,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            RadioButton(
                selected = selected,
                onClick = onClick,
                // The card carries the radio semantics; the button
                // itself must not add a second unlabeled stop.
                modifier = Modifier.clearAndSetSemantics {},
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/**
 * Full-page format picker: Recommended, Audio, and Video groups with
 * human labels first, exact sizes, and the technical format id small
 * underneath. The primary action stays pinned at the bottom.
 */
@Composable
internal fun FormatPickerPage(
    metadata: MediaMetadata?,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    defaultOptions: DownloadOptions = DownloadOptions(),
    onBack: () -> Unit,
    onClose: () -> Unit,
    downloadButton: @Composable () -> Unit,
) {
    com.wyzro.cassandra.ui.PredictiveBack { onBack() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PageTopBar(
                title = stringResource(R.string.format_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.widthIn(max = 680.dp)) {
                        downloadButton()
                    }
                }
            }
        },
    ) { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
            val videoFormats = remember(metadata) {
                metadata?.formats
                    ?.filter { it.isVideo }
                    ?.sortedWith(
                        compareByDescending<MediaFormat> { it.height }
                            .thenByDescending { it.fps }
                            .thenByDescending { it.totalBitrateKbps },
                    )
                    .orEmpty()
            }
            val audioFormats = remember(metadata) {
                metadata?.formats
                    ?.filter { it.isAudio && !it.isVideo }
                    ?.sortedByDescending { it.audioBitrateKbps }
                    .orEmpty()
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    horizontal = layout.pagePadding,
                    vertical = 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (metadata != null) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (metadata.thumbnailUrl.isNotBlank()) {
                                MediaThumbnail(
                                    url = metadata.thumbnailUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(
                                        width = 104.dp,
                                        height = 62.dp,
                                    ),
                                )
                                Spacer(Modifier.width(14.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    metadata.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    buildList {
                                        if (metadata.uploader.isNotBlank()) {
                                            add(metadata.uploader)
                                        }
                                        if (metadata.extractor.isNotBlank()) {
                                            add(metadata.extractor)
                                        }
                                        if (metadata.durationSeconds > 0) {
                                            add(
                                                Formatting.duration(
                                                    metadata.durationSeconds,
                                                ),
                                            )
                                        }
                                    }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color =
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (options.mode == DownloadMode.SUBTITLES &&
                    metadata != null && metadata.subtitles.isNotEmpty()
                ) {
                    item {
                        Column {
                            SectionTitle(
                                stringResource(R.string.chip_subtitles),
                                action = {
                                    FeatureInfoButton(
                                        FeatureInfo(
                                            title = stringResource(R.string.info_subtitles_title),
                                            body = stringResource(R.string.info_subtitles_body),
                                        ),
                                    )
                                },
                            )
                            SubtitleLanguagePicker(
                                tracks = metadata.subtitles,
                                options = options,
                                onOptionsChange = onOptionsChange,
                                defaultOptions = defaultOptions,
                            )
                            Spacer(Modifier.height(12.dp))
                            DropdownField(
                                label = stringResource(R.string.ui_subtitle_format),
                                value = options.subtitleFormat,
                                options = listOf(
                                    "srt/best", "srt", "vtt", "ass", "lrc", "best",
                                ),
                                optionLabel = { it },
                                onValueChange = {
                                    onOptionsChange(
                                        options.copy(subtitleFormat = it),
                                    )
                                },
                            )
                        }
                    }
                }

                item {
                    Column {
                        SectionTitle(
                            stringResource(R.string.format_recommended),
                            action = {
                                FeatureInfoButton(
                                    FeatureInfo(
                                        title = stringResource(R.string.info_format_title),
                                        body = stringResource(R.string.info_format_body),
                                        docsUrl = "https://github.com/yt-dlp/yt-dlp",
                                    ),
                                )
                            },
                        )
                    }
                }
                items(
                    listOf(
                        QualityPreset.BEST,
                        QualityPreset.COMPATIBILITY,
                        QualityPreset.DATA_SAVER,
                    ),
                ) { preset ->
                    val estimate = if (metadata != null) {
                        LibraryInsights.estimatePresetBytes(
                            metadata.formats,
                            preset,
                        )
                    } else {
                        0L
                    }
                    val resolution = summaryResolution(
                        options.copy(preset = preset, formatSelector = ""),
                        metadata,
                    )
                    FormatChoiceRow(
                        title = buildList {
                            add(presetLabel(preset))
                            if (resolution.isNotBlank() &&
                                resolution != presetLabel(preset)
                            ) {
                                add(resolution)
                            }
                            val container = options.mergeOutputFormat.uppercase()
                            if (container.isNotBlank() &&
                                !presetLabel(preset).contains(container, ignoreCase = true)
                            ) {
                                add(container)
                            }
                        }.joinToString(" · "),
                        detail = exactSizeLabel(estimate, approximate = true),
                        technicalId = "",
                        selected = options.mode == DownloadMode.VIDEO &&
                            options.formatSelector.isBlank() &&
                            options.preset == preset,
                        onClick = {
                            onOptionsChange(
                                options.copy(
                                    mode = DownloadMode.VIDEO,
                                    preset = preset,
                                    formatSelector = "",
                                ),
                            )
                        },
                    )
                }
                if (metadata == null || videoFormats.isEmpty()) {
                    items(
                        listOf(
                            QualityPreset.P2160,
                            QualityPreset.P1440,
                            QualityPreset.P1080,
                            QualityPreset.P720,
                            QualityPreset.P480,
                            QualityPreset.P360,
                        ),
                    ) { preset ->
                        FormatChoiceRow(
                            title = presetLabel(preset) + " · " +
                                options.mergeOutputFormat.uppercase(),
                            detail = "",
                            technicalId = "",
                            selected = options.mode == DownloadMode.VIDEO &&
                                options.formatSelector.isBlank() &&
                                options.preset == preset,
                            onClick = {
                                onOptionsChange(
                                    options.copy(
                                        mode = DownloadMode.VIDEO,
                                        preset = preset,
                                        formatSelector = "",
                                    ),
                                )
                            },
                        )
                    }
                }

                item { SectionTitle(stringResource(R.string.mode_audio)) }
                if (audioFormats.isEmpty()) {
                    items(
                        listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best"),
                    ) { format ->
                        FormatChoiceRow(
                            title = stringResource(R.string.format_audio_only) +
                                " · " + format.uppercase(),
                            detail = stringResource(R.string.audio_quality) +
                                " " + options.audioQuality,
                            technicalId = "",
                            selected = options.mode == DownloadMode.AUDIO &&
                                options.formatSelector.isBlank() &&
                                options.audioFormat == format,
                            onClick = {
                                onOptionsChange(
                                    options.copy(
                                        mode = DownloadMode.AUDIO,
                                        audioFormat = format,
                                        formatSelector = "",
                                    ),
                                )
                            },
                        )
                    }
                } else {
                    items(audioFormats, key = { "audio-" + it.formatId }) { format ->
                        val bytes = formatRowBytes(format, metadata)
                        FormatChoiceRow(
                            title = stringResource(R.string.format_audio_only) +
                                " · " + format.extension.uppercase()
                                    .ifBlank { options.audioFormat.uppercase() },
                            detail = buildList {
                                add(
                                    exactSizeLabel(
                                        bytes,
                                        approximate = format.fileSizeBytes <= 0,
                                    ),
                                )
                                if (format.audioCodec.isNotBlank()) {
                                    add(codecLabel(format.audioCodec))
                                }
                                if (format.audioBitrateKbps > 0) {
                                    add(
                                        "${format.audioBitrateKbps.toInt()} kbps",
                                    )
                                }
                            }.joinToString(" · "),
                            technicalId = "",
                            selected = options.mode == DownloadMode.AUDIO &&
                                options.formatSelector == format.formatId,
                            onClick = {
                                onOptionsChange(
                                    options.copy(
                                        mode = DownloadMode.AUDIO,
                                        preset = QualityPreset.CUSTOM_FORMAT,
                                        formatSelector = format.formatId,
                                    ),
                                )
                            },
                        )
                    }
                }
                if (options.mode == DownloadMode.AUDIO) {
                    item {
                        val levelLabel = stringResource(R.string.audio_level, "")
                        DropdownField(
                            label = stringResource(R.string.audio_quality),
                            value = options.audioQuality,
                            options = listOf(
                                "0", "2", "5", "9", "320K", "192K", "128K",
                            ),
                            optionLabel = {
                                if (it.length == 1) {
                                    levelLabel.trim() + " " + it
                                } else {
                                    it
                                }
                            },
                            onValueChange = {
                                onOptionsChange(options.copy(audioQuality = it))
                            },
                        )
                    }
                }

                if (videoFormats.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.mode_video)) }
                    items(videoFormats, key = { "video-" + it.formatId }) { format ->
                        val bytes = formatRowBytes(format, metadata)
                        val selector = formatSelectorFor(format)
                        FormatChoiceRow(
                            title = buildList {
                                if (format.height > 0) add("${format.height}p")
                                if (format.fps > 30) add("${format.fps.toInt()} fps")
                                add(
                                    format.extension.uppercase()
                                        .ifBlank {
                                            options.mergeOutputFormat.uppercase()
                                        },
                                )
                            }.joinToString(" · "),
                            detail = buildList {
                                add(
                                    exactSizeLabel(
                                        bytes,
                                        approximate = format.fileSizeBytes <= 0,
                                    ),
                                )
                                val codecs = buildList {
                                    if (format.videoCodec.isNotBlank() &&
                                        format.videoCodec != "none"
                                    ) {
                                        add(codecLabel(format.videoCodec))
                                    }
                                    if (format.audioCodec.isNotBlank() &&
                                        format.audioCodec != "none"
                                    ) {
                                        add(codecLabel(format.audioCodec))
                                    }
                                }
                                if (codecs.isNotEmpty()) {
                                    add(codecs.joinToString(" + "))
                                } else if (format.isVideo && !format.isAudio) {
                                    add(stringResource(R.string.format_video_audio))
                                }
                                if (format.dynamicRange.isNotBlank()) {
                                    add(format.dynamicRange)
                                }
                            }.joinToString(" · "),
                            technicalId = "",
                            selected = options.mode == DownloadMode.VIDEO &&
                                options.formatSelector == selector,
                            onClick = {
                                onOptionsChange(
                                    options.copy(
                                        mode = DownloadMode.VIDEO,
                                        preset = QualityPreset.CUSTOM_FORMAT,
                                        formatSelector = selector,
                                    ),
                                )
                            },
                        )
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}
