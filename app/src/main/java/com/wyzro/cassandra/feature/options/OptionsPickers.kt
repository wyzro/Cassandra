package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.ConfigFieldMeta
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.LocalInConfigPopup
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountAndTemplates(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    onApplyTemplate: (TemplateUi) -> Unit,
    defaultOptions: DownloadOptions = DownloadOptions(),
) {
    if (cookieProfiles.isEmpty() && templates.isEmpty()) return
    DownloadOptionsDefaultScope(
        defaults = defaultOptions,
        current = options,
        onCurrentChange = onOptionsChange,
    ) {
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
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        selected = false,
                        onClick = { onApplyTemplate(template) },
                        label = { Text(template.name) },
                    )
                }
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
    defaultOptions: DownloadOptions = DownloadOptions(),
    inlinePicker: Boolean = false,
) {
    var pageOpen by remember { mutableStateOf(false) }
    // Inside a config popup the list expands inline: a second
    // nested popup would fight the outer sheet's scroll, discard
    // guard, and save/cancel semantics.
    val effectiveInline = inlinePicker || LocalInConfigPopup.current
    val selectedLanguages = selectedSubtitleLanguages(options)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.subtitles))
        FilledTonalButton(onClick = { pageOpen = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                pluralStringResource(
                    R.plurals.choose_subtitle_languages,
                    selectedLanguages.size,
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
                        border = null,
                        colors = InputChipDefaults.inputChipColors(
                            containerColor =
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor =
                                MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor =
                                MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        selected = true,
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
        val languageField = allConfigFields.first {
            it.labelRes == R.string.ui_subtitle_languages
        }
        ConfigFieldMeta(
            label = stringResource(R.string.ui_subtitle_languages),
            explicit = com.wyzro.cassandra.ui.ConfigFieldDefault(
                text = formatConfigDefault(languageField, defaultOptions),
                modified = options.subtitleLanguages !=
                    defaultOptions.subtitleLanguages,
                onReset = {
                    onOptionsChange(
                        options.copy(
                            subtitleLanguages =
                                defaultOptions.subtitleLanguages,
                        ),
                    )
                },
            ),
        )
    }
    if (pageOpen && effectiveInline) {
        SubtitleLanguageList(
            tracks = tracks,
            options = options,
            onOptionsChange = onOptionsChange,
        )
        TextButton(onClick = { pageOpen = false }) {
            Text(stringResource(R.string.done))
        }
    } else if (pageOpen) {
        SubtitleLanguagePage(
            tracks = tracks,
            options = options,
            onOptionsChange = onOptionsChange,
            defaultOptions = defaultOptions,
            onDismiss = { pageOpen = false },
        )
    }
}

@Composable
internal fun SubtitleLanguagePage(
    tracks: List<SubtitleTrack>,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    onDismiss: () -> Unit,
    defaultOptions: DownloadOptions = DownloadOptions(),
) {
    var draft by remember(options) { mutableStateOf(options) }
    val fields = allConfigFields.filter {
        it.labelRes in setOf(
            R.string.download_subtitles,
            R.string.ui_download_automatic_captions,
            R.string.ui_subtitle_languages,
        )
    }
    ConfigPopup(
        title = stringResource(R.string.subtitles),
        subtitle = stringResource(R.string.customize_title),
        dirty = draft != options,
        modifiedCount = modifiedFieldCount(fields, defaultOptions, draft),
        onReset = { draft = resetFields(fields, defaultOptions, draft) },
        onCancel = onDismiss,
        onSave = {
            onOptionsChange(draft)
            onDismiss()
        },
    ) {
        SubtitleLanguageList(
            tracks = tracks,
            options = draft,
            onOptionsChange = { draft = it },
        )
    }
}

@Composable
internal fun SubtitleLanguageList(
    tracks: List<SubtitleTrack>,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StockSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.search_languages),
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (filtered.isEmpty()) {
            Text(
                stringResource(R.string.no_languages_found),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
            ) {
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
                                // The row carries the checkbox
                                // semantics and state.
                                modifier = Modifier.clearAndSetSemantics {},
                            )
                        },
                        modifier = Modifier.toggleable(
                            value = selected,
                            role = Role.Checkbox,
                            onValueChange = {
                                toggleSubtitleLanguage(track, options, onOptionsChange)
                            },
                        ),
                    )
                }
            }
        }
    }
}
