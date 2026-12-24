package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.SectionTitle
import androidx.compose.runtime.setValue
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountAndTemplates(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    onApplyTemplate: (TemplateUi) -> Unit,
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
internal fun ExactFormatDropdown(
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

@Composable
internal fun SubtitleLanguagePicker(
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

@Composable
internal fun SubtitleLanguageDialog(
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
