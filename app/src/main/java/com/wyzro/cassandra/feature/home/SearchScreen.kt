package com.wyzro.cassandra.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedFilterChip
import com.wyzro.cassandra.ui.AccentLeadingIcon
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.options.CommonOptions
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SkeletonList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
fun SearchScreen(
    viewModel: CassandraViewModel,
    initialQuery: String = "",
    onBack: () -> Unit = {},
    onOpenDownloads: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val actions = remember(viewModel) {
        HomeActions(
            analyze = { raw, opts, entry -> viewModel.analyze(raw, opts, entry) },
            search = viewModel::search,
            clearSearchResults = viewModel::clearSearchResults,
            clearProbe = viewModel::clearProbe,
            cancelProbe = viewModel::cancelProbe,
            cancelSearch = viewModel::cancelSearch,
            enqueueUrls = { raw, opts, at, remember, notify, ordered, perItem ->
                viewModel.enqueueUrls(
                    raw, opts, at, remember, notify, ordered, perItem,
                )
            },
            enqueueMetadata = { url, metadata, entries, opts, at, wifi, charging, perItem ->
                viewModel.enqueueMetadata(
                    url, metadata, entries, opts, at, wifi, charging, perItem,
                )
            },
            initializeEngine = viewModel::initializeEngine,
            updateSettings = viewModel::updateSettings,
            showMessage = viewModel::showMessage,
        )
    }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var providerName by rememberSaveable { mutableStateOf(settings.lastSearchSource) }
    val provider = SearchSource.entries.firstOrNull { it.name == providerName }
        ?: SearchSource.YOUTUBE
    val history = remember(settings.searchHistory) {
        SearchHistory.decode(settings.searchHistory)
    }
    val clipboard = LocalClipboardManager.current
    val clipboardUrl = remember {
        clipboard.getText()?.text?.let { Urls.first(it) }
    }
    val detectedUrls = remember(query) { Urls.extract(query) }
    val isBulk = detectedUrls.size > 1
    var bulkFlow by rememberSaveable { mutableStateOf("auto_video") }
    var bulkSortName by rememberSaveable { mutableStateOf(BulkSort.ORIGINAL.name) }
    var bulkOverridesEncoded by rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    val optionsState = rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var options by optionsState
    var optionsLoaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settingsState) {
        val loaded = settingsState as? SettingsState.Loaded ?: return@LaunchedEffect
        if (!optionsLoaded) {
            options = loaded.settings.defaultOptions
            optionsLoaded = true
        }
    }
    LaunchedEffect(settings.lastSearchSource) {
        if (SearchSource.entries.none { it.name == providerName }) {
            providerName = settings.lastSearchSource
        }
    }
    val focusRequester = remember { FocusRequester() }
    var contentVisible by remember { mutableStateOf(settings.reduceMotion) }
    LaunchedEffect(settings.reduceMotion) {
        if (settings.reduceMotion) {
            contentVisible = true
        } else {
            delay(80)
            contentVisible = true
        }
    }
    // The search field expands and shows the keyboard itself through
    // StockSearchField autoFocus; only the bulk form field needs an
    // explicit focus request when it replaces the search field.
    val keyboardController =
        androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(isBulk) {
        if (isBulk) {
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    fun submit(source: SearchSource = provider, rawQuery: String = query) {
        val clean = rawQuery.trim()
        if (clean.isBlank()) return
        query = clean
        val urls = Urls.extract(clean)
        when {
            urls.size > 1 -> Unit // Bulk section below handles enqueue.
            urls.size == 1 || SearchSource.isSearchInput(clean) -> {
                actions.clearSearchResults()
                actions.analyze(urls.firstOrNull() ?: clean, options, null)
            }
            else -> {
                providerName = source.name
                actions.updateSettings { current ->
                    current.copy(
                        lastSearchSource = source.name,
                        searchHistory = if (current.incognito) {
                            current.searchHistory
                        } else {
                            SearchHistory.add(current.searchHistory, source, clean)
                        },
                    )
                }
                actions.search(source, clean, options)
            }
        }
    }

    Scaffold { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = layout.pagePadding)
                    .padding(top = 16.dp),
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
                                onValueChange = { query = it },
                                modifier = Modifier.weight(1f),
                                singleLine = false,
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                                focusRequester = focusRequester,
                            )
                        } else {
                            StockSearchField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            autoFocus = true,
                            autoFocusDelayMillis = if (settings.reduceMotion) 0 else 300,
                            placeholder = stringResource(R.string.search_or_paste_url),
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                Row {
                                    if (query.isNotBlank()) {
                                        IconButton(onClick = {
                                            query = ""
                                            actions.clearSearchResults()
                                            actions.clearProbe()
                                        }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(
                                                    R.string.downloads_clear_search,
                                                ),
                                            )
                                        }
                                        IconButton(onClick = { submit() }) {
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
                            onSearch = { submit() },
                            )
                        }
                    }
                AnimatedVisibility(
                    visible = contentVisible,
                    enter = if (settings.reduceMotion) {
                        fadeIn(animationSpec = tween(durationMillis = 0))
                    } else {
                        fadeIn(
                            animationSpec = tween(
                                durationMillis = 220,
                                delayMillis = 40,
                                easing = FastOutSlowInEasing,
                            ),
                        ) + slideInVertically(
                            initialOffsetY = { it / 12 },
                            animationSpec = tween(
                                durationMillis = 260,
                                delayMillis = 40,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ProviderRow(
                        selected = provider,
                        onSelect = { source ->
                            providerName = source.name
                            actions.updateSettings {
                                it.copy(lastSearchSource = source.name)
                            }
                            val state = searchState
                            if (state is SearchState.Results && query.isNotBlank() &&
                                Urls.extract(query).isEmpty()
                            ) {
                                submit(source, query)
                            }
                        },
                    )
                }

                if (isBulk) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                stringResource(
                                    R.string.bulk_links_detected,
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
                                onValueChange = { bulkFlow = it },
                                supportingText = bulkFlowOptions
                                    .firstOrNull { it.first == bulkFlow }?.third,
                                optionSupporting = { flow ->
                                    bulkFlowOptions.first { it.first == flow }.third
                                },
                            )
                            if (bulkFlow == "manual") {
                                CommonOptions(
                                    options = options,
                                    onOptionsChange = { options = it },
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
                                onSortChange = { bulkSortName = it.name },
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
                                    bulkOverridesEncoded =
                                        PerItemOverride.encodeAll(updated)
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
                                    )
                                    query = ""
                                    bulkOverridesEncoded = emptyList()
                                    onOpenDownloads()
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
                } else when (val state = searchState) {
                    SearchState.Idle -> {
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
                                            toneSeed = "clipboard",
                                        )
                                    },
                                    modifier = Modifier.clickable {
                                        query = clipboardUrl
                                        submit(rawQuery = clipboardUrl)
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
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SectionTitle(
                                        stringResource(R.string.search_recent),
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                            actions.updateSettings {
                                                it.copy(searchHistory = emptyList())
                                            }
                                        },
                                    ) {
                                        Text(stringResource(R.string.search_clear_history))
                                    }
                                }
                            }
                            items(
                                history,
                                key = { "${it.source.name}:${it.query.lowercase()}" },
                            ) { entry ->
                                Column {
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            entry.query,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    supportingContent = { Text(entry.source.label, style = MaterialTheme.typography.bodySmall) },
                                    leadingContent = {
                                        AccentLeadingIcon(
                                            Icons.Filled.History,
                                            toneSeed = entry.query,
                                        )
                                    },
                                    trailingContent = {
                                        Row {
                                            IconButton(onClick = {
                                                query = entry.query
                                                providerName = entry.source.name
                                            }) {
                                                Icon(
                                                    Icons.Filled.NorthWest,
                                                    contentDescription = stringResource(
                                                        R.string.search_title,
                                                    ),
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    actions.updateSettings { current ->
                                                        current.copy(
                                                            searchHistory =
                                                                SearchHistory.remove(
                                                                    current.searchHistory,
                                                                    entry,
                                                                ),
                                                        )
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    Icons.Filled.Close,
                                                    contentDescription = stringResource(
                                                        R.string.search_remove_history,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.clickable {
                                        submit(entry.source, entry.query)
                                    },
                                )
                                }
                            }
                        }
                    }
                    is SearchState.Searching -> item {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.search_searching),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = actions.cancelSearch) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            SkeletonList(rows = 4, reduceMotion = settings.reduceMotion)
                        }
                    }
                    is SearchState.Failed -> item {
                        EmptyState(
                            modifier = Modifier.fillParentMaxHeight(0.62f),
                            icon = Icons.Filled.ErrorOutline,
                            title = stringResource(R.string.search_failed_title),
                            message = state.message,
                            primaryActionLabel = stringResource(R.string.retry),
                            onPrimaryAction = { submit(state.source, state.query) },
                            secondaryActionLabel = stringResource(R.string.dismiss),
                            onSecondaryAction = actions.clearSearchResults,
                        )
                    }
                    is SearchState.Results -> {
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
                                    onPrimaryAction = { submit(other, state.query) },
                                    secondaryActionLabel = stringResource(
                                        R.string.downloads_clear_search,
                                    ),
                                    onSecondaryAction = {
                                        query = ""
                                        actions.clearSearchResults()
                                    },
                                )
                            }
                        } else {
                            item {
                                SectionTitle(
                                    stringResource(
                                        R.string.search_results_for,
                                        state.query,
                                    ),
                                    subtitle = state.source.label,
                                )
                            }
                            items(
                                state.entries,
                                key = { it.id.ifBlank { it.url } + it.index },
                            ) { entry ->
                                Column {
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            entry.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            buildList {
                                                if (entry.uploader.isNotBlank()) {
                                                    add(entry.uploader)
                                                }
                                                if (entry.durationSeconds > 0) {
                                                    add(
                                                        Formatting.duration(
                                                            entry.durationSeconds,
                                                        ),
                                                    )
                                                }
                                                add(state.source.label)
                                            }.joinToString(" · "),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    leadingContent = if (settings.showThumbnails) {
                                        {
                                            MediaThumbnail(
                                                url = entry.thumbnailUrl,
                                                contentDescription = entry.title,
                                                modifier = Modifier.size(
                                                    width = 96.dp,
                                                    height = 56.dp,
                                                ),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = MaterialTheme.colorScheme
                                            .surfaceContainerLow,
                                    ),
                                    modifier = Modifier
                                        .padding(vertical = 4.dp)
                                        .clip(MaterialTheme.shapes.large)
                                        .clickable {
                                        val target = when {
                                            entry.url.startsWith("http") -> entry.url
                                            state.source == SearchSource.YOUTUBE &&
                                                entry.id.isNotBlank() ->
                                                "https://www.youtube.com/watch?v=${entry.id}"
                                            state.source == SearchSource.YOUTUBE_MUSIC &&
                                                entry.id.isNotBlank() ->
                                                "https://music.youtube.com/watch?v=${entry.id}"
                                            else -> entry.url
                                        }
                                        if (target.isNotBlank()) {
                                            actions.analyze(target, options, entry)
                                        }
                                    },
                                )
                                }
                            }
                        }
                    }
                }
            }
                }
            }
        }
    }

    HomePreviewSheet(
        settings = settings,
        probeState = probeState,
        cookieProfiles = cookieProfiles,
        templates = templates,
        optionsState = optionsState,
        actions = actions,
        onOpenDownloads = onOpenDownloads,
    )
}

@Composable
private fun ProviderRow(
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
            ElevatedFilterChip(
                selected = source == selected,
                onClick = { onSelect(source) },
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
