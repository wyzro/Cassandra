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
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.CookieProfileEntity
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
    cookieProfiles: List<CookieProfileEntity> = emptyList(),
    templates: List<CommandTemplateEntity> = emptyList(),
    onApplyTemplate: (CommandTemplateEntity) -> Unit = {},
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

@Composable
private fun SummaryRow(
    options: DownloadOptions,
    metadata: MediaMetadata?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val sizeBytes = when {
        metadata == null -> 0L
        options.formatSelector.isNotBlank() -> metadata.formats
            .firstOrNull { formatSelectorFor(it) == options.formatSelector }
            ?.estimatedSizeBytes ?: 0L
        options.mode == DownloadMode.VIDEO ->
            LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
        else -> 0L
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

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                summary,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onToggle) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommonOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata?,
    showModeAndPreset: Boolean,
    showEstimate: Boolean,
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
                val estimate = LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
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

        if (metadata != null && metadata.subtitles.isNotEmpty()) {
            SubtitleLanguagePicker(
                tracks = metadata.subtitles,
                options = options,
                onOptionsChange = onOptionsChange,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountAndTemplates(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    cookieProfiles: List<CookieProfileEntity>,
    templates: List<CommandTemplateEntity>,
    onApplyTemplate: (CommandTemplateEntity) -> Unit,
) {
    if (cookieProfiles.isEmpty() && templates.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (cookieProfiles.isNotEmpty()) {
            val selectedProfile = cookieProfiles.firstOrNull { it.id == options.cookieProfileId }
            DropdownField(
                label = stringResource(R.string.cookie_profile),
                value = selectedProfile?.id ?: "",
                options = listOf("") + cookieProfiles.map { it.id },
                optionLabel = { id ->
                    if (id.isBlank()) {
                        "Automatic or none"
                    } else {
                        cookieProfiles.firstOrNull { it.id == id }?.let {
                            "${it.label} (${it.siteKey})"
                        } ?: id
                    }
                },
                onValueChange = {
                    onOptionsChange(options.copy(cookieProfileId = it.ifBlank { null }))
                },
            )
        }

        if (templates.isNotEmpty()) {
            SectionTitle(stringResource(R.string.ui_templates))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                templates.forEach { template ->
                    FilterChip(
                        selected = false,
                        onClick = { onApplyTemplate(template) },
                        label = { Text(template.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        border = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExactFormatDropdown(
    formats: List<MediaFormat>,
    formatSelector: String,
    onFormatSelectorChange: (String) -> Unit,
) {
    val sorted = formats.sortedWith(
        compareByDescending<MediaFormat> { it.height }
            .thenByDescending { it.fps }
            .thenByDescending { it.totalBitrateKbps },
    )
    val bySelector = sorted.associateBy { formatSelectorFor(it) }
    val selectors = buildList {
        add("")
        addAll(bySelector.keys)
        if (formatSelector.isNotBlank() && formatSelector !in bySelector) {
            add(formatSelector)
        }
    }
    val usePresetLabel = stringResource(R.string.use_quality_preset)
    val formatIdLabels = bySelector.mapValues { (_, format) ->
        stringResource(R.string.format_id, format.formatId)
    }
    DropdownField(
        label = stringResource(R.string.exact_format_optional),
        value = formatSelector,
        options = selectors,
        optionLabel = { selector ->
            when {
                selector.isBlank() -> usePresetLabel
                bySelector[selector] != null -> formatLabel(bySelector.getValue(selector))
                else -> selector
            }
        },
        optionSupporting = { selector -> formatIdLabels[selector] },
        onValueChange = onFormatSelectorChange,
    )
}

private fun formatSelectorFor(format: MediaFormat): String {
    return if (format.isVideo && !format.isAudio) {
        "${format.formatId}+ba/${format.formatId}"
    } else {
        format.formatId
    }
}

private fun formatLabel(format: MediaFormat): String {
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

@Composable
private fun SubtitleLanguagePicker(
    tracks: List<SubtitleTrack>,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
) {
    var dialogOpen by remember { mutableStateOf(false) }
    val selectedLanguages = selectedSubtitleLanguages(options)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.subtitles))
        FilledTonalButton(
            onClick = { dialogOpen = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(
                    R.string.choose_subtitle_languages,
                    selectedLanguages.size,
                ),
            )
        }
        if (selectedLanguages.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                selectedLanguages.forEach { language ->
                    val track = tracks.firstOrNull { it.language == language && !it.automatic }
                        ?: tracks.firstOrNull { it.language == language }
                    InputChip(
                        selected = true,
                        border = null,
                        onClick = {
                            onOptionsChange(
                                options.copy(
                                    subtitleLanguages = options.subtitleLanguages
                                        .split(',')
                                        .map { it.trim() }
                                        .filter {
                                            it.isNotBlank() &&
                                                it.removeSuffix(".*") != language
                                        }
                                        .joinToString(","),
                                ),
                            )
                        },
                        label = {
                            Text(
                                if (track?.automatic == true) {
                                    stringResource(R.string.subtitle_auto, language)
                                } else {
                                    language
                                },
                            )
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(
                                    R.string.remove_language,
                                    language,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
    if (dialogOpen) {
        SubtitleLanguageDialog(
            tracks = tracks,
            options = options,
            onOptionsChange = onOptionsChange,
            onDismiss = { dialogOpen = false },
        )
    }
}

private fun selectedSubtitleLanguages(options: DownloadOptions): List<String> {
    return options.subtitleLanguages
        .split(',')
        .map { it.trim().removeSuffix(".*") }
        .filter { it.isNotBlank() }
        .distinct()
}

@Composable
private fun SubtitleLanguageDialog(
    tracks: List<SubtitleTrack>,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val selectedLanguages = selectedSubtitleLanguages(options)
    val sorted = tracks
        .distinctBy { it.language to it.automatic }
        .sortedWith(
            compareBy<SubtitleTrack> { track ->
                when (track.language.substringBefore('-')) {
                    "en" -> 0
                    "id" -> 1
                    else -> 2
                }
            }.thenBy { it.automatic }
                .thenBy { it.language },
        )
    val filtered = sorted.filter { track ->
        query.isBlank() ||
            track.language.contains(query, ignoreCase = true) ||
            track.name.contains(query, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subtitles)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search_languages)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(R.string.no_languages_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                        items(filtered, key = { "${it.language}-${it.automatic}" }) { track ->
                            val selected = track.language in selectedLanguages
                            ListItem(
                                headlineContent = {
                                    Text(track.name.ifBlank { track.language })
                                },
                                supportingContent = {
                                    Text(
                                        if (track.automatic) {
                                            stringResource(
                                                R.string.subtitle_auto,
                                                track.language,
                                            )
                                        } else {
                                            track.language
                                        },
                                    )
                                },
                                leadingContent = {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = null,
                                    )
                                },
                                modifier = Modifier.clickable {
                                    toggleSubtitleLanguage(track, options, onOptionsChange)
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        },
    )
}

private fun toggleSubtitleLanguage(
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
private fun AdvancedGroup(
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
                .clip(MaterialTheme.shapes.medium)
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
private fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    whenContent: (@Composable () -> Unit)? = null,
    accountContent: (@Composable () -> Unit)? = null,
    exactFormatContent: (@Composable () -> Unit)? = null,
) {
    var openGroup by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val offLabel = stringResource(R.string.adv_off)
    val checkSelectedLabel = stringResource(R.string.adv_check_selected)
    val checkAllLabel = stringResource(R.string.adv_check_all)
    val markWatchedYesLabel = stringResource(R.string.adv_mark_watched_yes)
    val markWatchedNoLabel = stringResource(R.string.adv_mark_watched_no)
    fun matches(keywords: String): Boolean {
        val needle = query.trim().lowercase()
        return needle.isBlank() || keywords.lowercase().contains(needle)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OptionTextField(
            label = stringResource(R.string.adv_search_options),
            value = query,
            onValueChange = { query = it },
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
        AdvancedGroup(
            title = stringResource(R.string.ui_format_and_processing),
            visible = matches("format sort merge remux recode audio streams video streams free check hls keep video"),
            expanded = query.isNotBlank() || openGroup == "ui_format_and_processing",
            onToggle = { openGroup = if (openGroup == "ui_format_and_processing") null else "ui_format_and_processing" },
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
        AdvancedGroup(
            title = stringResource(R.string.adv_playlist_and_selection),
            visible = matches("playlist reverse random items max date views title filter break errors lazy archive selection"),
            expanded = query.isNotBlank() || openGroup == "adv_playlist",
            onToggle = { openGroup = if (openGroup == "adv_playlist") null else "adv_playlist" },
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
        AdvancedGroup(
            title = stringResource(R.string.ui_subtitles_and_metadata),
            visible = matches("subtitle caption metadata thumbnail description info json comments link convert fixup watched parse replace embed"),
            expanded = query.isNotBlank() || openGroup == "ui_subtitles_and_metadata",
            onToggle = { openGroup = if (openGroup == "ui_subtitles_and_metadata") null else "ui_subtitles_and_metadata" },
        ) {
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
        AdvancedGroup(
            title = stringResource(R.string.ui_sponsorblock_clips_and_chapters),
            visible = matches("sponsorblock clip section chapter keyframe split remove"),
            expanded = query.isNotBlank() || openGroup == "ui_sponsorblock_clips_and_chapters",
            onToggle = { openGroup = if (openGroup == "ui_sponsorblock_clips_and_chapters") null else "ui_sponsorblock_clips_and_chapters" },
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
            )
            OptionTextField(
                label = stringResource(R.string.adv_sponsorblock_chapter_title),
                value = options.sponsorBlockChapterTitle,
                onValueChange = { onOptionsChange(options.copy(sponsorBlockChapterTitle = it)) },
                placeholder = "[SponsorBlock]: %(category_names)l",
            )
            OptionTextField(
                label = stringResource(R.string.ui_download_sections),
                value = options.downloadSections,
                onValueChange = { onOptionsChange(options.copy(downloadSections = it)) },
                placeholder = "*00:01:00-00:02:30",
                supportingText = stringResource(R.string.ui_separate_multiple_sections_with_semicolons),
                singleLine = false,
            )
            SwitchOption(
                title = stringResource(R.string.ui_force_keyframes_at_cuts),
                checked = options.forceKeyframesAtCuts,
                onCheckedChange = { onOptionsChange(options.copy(forceKeyframesAtCuts = it)) },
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
        AdvancedGroup(
            title = stringResource(R.string.ui_files),
            visible = matches("file filename template restrict trim archive overwrite resume windows mtime fragments size playlist metafiles"),
            expanded = query.isNotBlank() || openGroup == "ui_files",
            onToggle = { openGroup = if (openGroup == "ui_files") null else "ui_files" },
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
        AdvancedGroup(
            title = stringResource(R.string.ui_network_and_downloader),
            visible = matches("network aria2c fragment rate proxy ipv4 ipv6 timeout retries sleep chunk certificate source address extractor file access"),
            expanded = query.isNotBlank() || openGroup == "ui_network_and_downloader",
            onToggle = { openGroup = if (openGroup == "ui_network_and_downloader") null else "ui_network_and_downloader" },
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
        AdvancedGroup(
            title = stringResource(R.string.ui_extractor_and_request),
            visible = matches("extractor match filter po token javascript impersonate user agent referer header geo age live wait"),
            expanded = query.isNotBlank() || openGroup == "ui_extractor_and_request",
            onToggle = { openGroup = if (openGroup == "ui_extractor_and_request") null else "ui_extractor_and_request" },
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
            OptionTextField(
                label = stringResource(R.string.ui_po_token),
                value = options.poToken,
                onValueChange = { onOptionsChange(options.copy(poToken = it)) },
                supportingText = stringResource(R.string.ui_stored_with_this_task_tokens_are_short_lived_and),
                singleLine = false,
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
        AdvancedGroup(
            title = stringResource(R.string.ui_custom_arguments),
            visible = matches("custom arguments command yt-dlp"),
            expanded = query.isNotBlank() || openGroup == "ui_custom_arguments",
            onToggle = { openGroup = if (openGroup == "ui_custom_arguments") null else "ui_custom_arguments" },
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
}
@Composable
private fun SwitchOption(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NumberField(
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

@Composable
private fun modeLabel(mode: DownloadMode): String {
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
private fun presetLabel(preset: QualityPreset): String {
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
