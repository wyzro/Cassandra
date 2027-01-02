package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.CookieFailureAction
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.options.CommonOptions
import com.wyzro.cassandra.ui.AccentLeadingIcon
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.ContentPaste
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.ErrorOutline
import com.wyzro.cassandra.ui.icons.filled.History
import com.wyzro.cassandra.ui.icons.filled.SearchOff

@Composable
internal fun SearchInputRow(
    query: String,
    isBulk: Boolean,
    reduceMotion: Boolean,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.ui_back),
            )
        }
        if (isBulk) {
            OptionTextField(
                label = stringResource(R.string.search_or_paste_url),
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = false,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                focusRequester = focusRequester,
            )
        } else {
            StockSearchField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            autoFocus = true,
            autoFocusDelayMillis = if (reduceMotion) 0 else 300,
            placeholder = stringResource(R.string.search_or_paste_url),
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null)
            },
            trailingIcon = {
                Row {
                    if (query.isNotBlank()) {
                        IconButton(onClick = onClear) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(
                                    R.string.downloads_clear_search,
                                ),
                            )
                        }
                        IconButton(onClick = onSubmit) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = stringResource(
                                    R.string.search_title,
                                ),
                            )
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onSearch = { onSubmit() },
            )
        }
    }
    }

internal fun LazyListScope.searchBulkSection(
    detectedUrls: List<String>,
    query: String,
    bulkFlow: String,
    onBulkFlowChange: (String) -> Unit,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    bulkSortName: String,
    onBulkSortNameChange: (String) -> Unit,
    bulkOverridesEncoded: List<String>,
    onBulkOverridesEncodedChange: (List<String>) -> Unit,
    actions: HomeActions,
    onEnqueued: () -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                pluralStringResource(
                    R.plurals.bulk_links_detected,
                    detectedUrls.size,
                    detectedUrls.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val bulkFlowOptions = listOf(
                Triple(
                    "auto_video",
                    stringResource(R.string.bulk_flow_auto_video),
                    stringResource(R.string.bulk_flow_auto_video_sub),
                ),
                Triple(
                    "auto_mp3",
                    stringResource(R.string.bulk_flow_auto_mp3),
                    stringResource(R.string.bulk_flow_auto_mp3_sub),
                ),
                Triple(
                    "manual",
                    stringResource(R.string.bulk_flow_manual),
                    stringResource(R.string.bulk_flow_manual_sub),
                ),
            )
            DropdownField(
                label = stringResource(R.string.bulk_flow_title),
                value = bulkFlow,
                options = bulkFlowOptions.map { it.first },
                optionLabel = { flow ->
                    bulkFlowOptions.first { it.first == flow }.second
                },
                onValueChange = onBulkFlowChange,
                supportingText = bulkFlowOptions
                    .firstOrNull { it.first == bulkFlow }?.third,
                optionSupporting = { flow ->
                    bulkFlowOptions.first { it.first == flow }.third
                },
            )
            if (bulkFlow == "manual") {
                CommonOptions(
                    options = options,
                    onOptionsChange = onOptionsChange,
                    metadata = null,
                    showModeAndPreset = true,
                    showEstimate = false,
                    showMusic = false,
                )
            }
            BulkPerItemSection(
                urls = detectedUrls,
                sort = BulkSort.entries.firstOrNull {
                    it.name == bulkSortName
                } ?: BulkSort.ORIGINAL,
                onSortChange = { onBulkSortNameChange(it.name) },
                overrides = PerItemOverride.decodeAll(
                    bulkOverridesEncoded,
                ),
                onOverrideChange = { url, override ->
                    val updated = PerItemOverride.decodeAll(
                        bulkOverridesEncoded,
                    ).toMutableMap()
                    if (override.isEmpty) {
                        updated.remove(url)
                    } else {
                        updated[url] = override
                    }
                    onBulkOverridesEncodedChange(
                                        PerItemOverride.encodeAll(updated),
                                    )
                },
            )
            Button(
                onClick = {
                    val bulkOptions = when (bulkFlow) {
                        "auto_mp3" -> options.copy(
                            mode = DownloadMode.AUDIO,
                            preset = QualityPreset.BEST,
                            audioFormat = "mp3",
                            audioQuality = "0",
                            formatSelector = "",
                        )
                        "manual" -> options
                        else -> options.copy(
                            mode = DownloadMode.VIDEO,
                            preset = QualityPreset.BEST,
                            formatSelector = "",
                        )
                    }
                    val bulkSort = BulkSort.entries.firstOrNull {
                        it.name == bulkSortName
                    } ?: BulkSort.ORIGINAL
                    actions.enqueueUrls(
                        query,
                        bulkOptions,
                        0,
                        bulkFlow == "manual",
                        false,
                        sortBulkUrls(detectedUrls, bulkSort),
                        perItemOptions(
                            bulkOptions,
                            PerItemOverride.decodeAll(
                                bulkOverridesEncoded,
                            ),
                        ),
                        "",
                    )
                    onEnqueued()
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        R.string.home_download_all,
                        detectedUrls.size,
                    ),
                )
            }
        }
    }
}

internal fun LazyListScope.searchIdleSection(
    clipboardUrl: String?,
    query: String,
    history: List<SearchHistoryEntry>,
    onClipboardClick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistory: (SearchHistoryEntry) -> Unit,
    onHistoryClick: (SearchHistoryEntry) -> Unit,
) {
    if (clipboardUrl != null && query.isBlank()) {
        item {
            ListItem(
                headlineContent = {
                    Text(
                        clipboardUrl,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = {
                    Text(stringResource(R.string.clipboard_link))
                },
                leadingContent = {
                    AccentLeadingIcon(
                        Icons.Filled.ContentPaste,
                    )
                },
                modifier = Modifier.clickable(role = Role.Button) {
                                        onClipboardClick(clipboardUrl)
                                    },
            )
        }
    }
    if (history.isEmpty()) {
        if (clipboardUrl == null || query.isNotBlank()) {
            item {
                EmptyState(
                    icon = Icons.Filled.Search,
                    title = stringResource(
                        R.string.search_empty_title,
                    ),
                    message = stringResource(
                        R.string.search_empty_body,
                    ),
                    modifier = Modifier.fillParentMaxHeight(0.62f),
                )
            }
        }
    } else {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.search_recent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearHistory) {
                    Text(stringResource(R.string.search_clear_history))
                }
            }
        }
        items(
            history,
            key = { "${it.source.name}:${it.query.lowercase()}" },
        ) { entry ->
            ListItem(
                headlineContent = {
                    Text(
                        entry.query,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = {
                    Text(
                        entry.source.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingContent = {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    IconButton(onClick = { onRemoveHistory(entry) }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(
                                R.string.search_remove_history,
                            ),
                        )
                    }
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
                modifier = Modifier.clickable(role = Role.Button) {
                    onHistoryClick(entry)
                },
            )
        }
    }
}

internal fun LazyListScope.searchSearchingSection(
    state: SearchState.Searching,
    showThumbnails: Boolean,
    reduceMotion: Boolean,
) {
    item {
        ProbeLoadingState(
            fallbackStage = stringResource(
                R.string.probe_stage_search,
                state.source.label,
            ),
            activity = state.activity,
            skeleton = ProbeSkeleton.SEARCH_RESULTS,
            showThumbnails = showThumbnails,
            reduceMotion = reduceMotion,
        )
    }
}

internal fun LazyListScope.searchFailedSection(
    state: SearchState.Failed,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenCookieProfiles: () -> Unit = {},
) {
    item {
        EmptyState(
            modifier = Modifier.fillParentMaxHeight(0.62f),
            icon = Icons.Filled.ErrorOutline,
            title = stringResource(R.string.search_failed_title),
            message = state.message,
            primaryActionLabel = stringResource(R.string.retry),
            onPrimaryAction = onRetry,
            secondaryActionLabel = state.cookieFailureAction?.let { action ->
                stringResource(
                    when (action) {
                        CookieFailureAction.ADD_PROFILE ->
                            R.string.cookie_add_profile_action
                        CookieFailureAction.TEST_OR_REFRESH_PROFILE ->
                            R.string.cookie_test_refresh_action
                    },
                )
            } ?: stringResource(R.string.dismiss),
            onSecondaryAction = if (state.cookieFailureAction != null) {
                onOpenCookieProfiles
            } else {
                onDismiss
            },
            tertiaryActionLabel = if (state.cookieFailureAction != null) {
                stringResource(R.string.dismiss)
            } else {
                null
            },
            onTertiaryAction = if (state.cookieFailureAction != null) {
                onDismiss
            } else {
                null
            },
        )
    }
}

internal fun LazyListScope.searchResultsSection(
    state: SearchState.Results,
    showThumbnails: Boolean,
    onSubmit: (SearchSource, String) -> Unit,
    onClearResults: () -> Unit,
    onAnalyze: (String, PlaylistEntry) -> Unit,
) {
    if (state.entries.isEmpty()) {
        val other = SearchSource.entries.firstOrNull {
            it != state.source
        } ?: SearchSource.YOUTUBE
        item {
            EmptyState(
                modifier = Modifier.fillParentMaxHeight(0.62f),
                icon = Icons.Filled.SearchOff,
                title = stringResource(
                    R.string.search_no_results_title,
                ),
                message = stringResource(
                    R.string.search_no_results_body,
                ),
                primaryActionLabel = stringResource(
                    R.string.search_try_provider,
                    other.label,
                ),
                onPrimaryAction = { onSubmit(other, state.query) },
                secondaryActionLabel = stringResource(
                    R.string.downloads_clear_search,
                ),
                onSecondaryAction = onClearResults,
            )
        }
    } else {
        items(
            state.entries,
            key = { it.id.ifBlank { it.url } + it.index },
        ) { entry ->
            val target = searchResultTarget(state.source, entry)
            val enabled = target.isNotBlank()
            val unavailable = stringResource(
                R.string.search_result_no_link,
            )
            // Flat row matching the Home recent list: no card or
            // container, tight vertical padding, smaller thumbnail.
            // A result without a usable target stays visible but is
            // announced and shown as disabled instead of a live row
            // that silently does nothing.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        if (!enabled) stateDescription = unavailable
                    }
                    .clickable(enabled = enabled, role = Role.Button) {
                        onAnalyze(target, entry)
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showThumbnails) {
                    MediaThumbnail(
                        url = entry.thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .size(width = 76.dp, height = 48.dp)
                            .alpha(if (enabled) 1f else 0.38f),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(
                            alpha = if (enabled) 1f else 0.38f,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val supporting = searchResultSupporting(entry)
                    if (supporting.isNotBlank()) {
                        Text(
                            supporting,
                            style = MaterialTheme.typography.bodySmall,
                            // Disabled text uses the standard
                            // onSurface alpha; dimming the already
                            // muted variant again made it unreadable.
                            color = if (enabled) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = 0.38f,
                                )
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Channel and duration only; the provider is already selected above. */
internal fun searchResultSupporting(entry: PlaylistEntry): String =
    buildList {
        if (entry.uploader.isNotBlank()) add(entry.uploader)
        if (entry.durationSeconds > 0) {
            add(Formatting.duration(entry.durationSeconds))
        }
    }.joinToString(" · ")

internal fun searchResultTarget(source: SearchSource, entry: PlaylistEntry): String =
    when {
        entry.url.startsWith("http") -> entry.url
        source == SearchSource.YOUTUBE && entry.id.isNotBlank() ->
            "https://www.youtube.com/watch?v=${entry.id}"
        source == SearchSource.YOUTUBE_MUSIC && entry.id.isNotBlank() ->
            "https://music.youtube.com/watch?v=${entry.id}"
        else -> entry.url
    }

@Composable
internal fun ProviderRow(
    selected: SearchSource,
    onSelect: (SearchSource) -> Unit,
) {
    val selectedIndex = SearchSource.entries.indexOf(selected).coerceAtLeast(0)
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = selectedIndex,
    )
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(SearchSource.entries, key = { it.name }) { source ->
            FilterChip(
                border = null,
                selected = source == selected,
                onClick = { onSelect(source) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                label = { Text(source.label, maxLines = 1) },
                leadingIcon = if (source == selected) {
                    { Icon(Icons.Filled.Check, contentDescription = null) }
                } else {
                    null
                },
            )
        }
    }
}
