package com.wyzro.cassandra.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.SearchRoute
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.AdaptivePage
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    viewModel: SearchRoute,
    initialQuery: String = "",
    onBack: () -> Unit = {},
    onOpenDownloads: () -> Unit,
    onOpenHome: () -> Unit = {},
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val actions = rememberHomeActions(viewModel)
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var providerName by rememberSaveable { mutableStateOf(settings.lastSearchSource) }
    val provider = SearchSource.entries.firstOrNull { it.name == providerName }
        ?: SearchSource.YOUTUBE
    val history = remember(settings.searchHistory) {
        SearchHistory.decode(settings.searchHistory)
    }
    val clipboard = LocalClipboardManager.current
    var clipboardUrl by remember {
        mutableStateOf(clipboard.getText()?.text?.let { Urls.first(it) })
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, clipboard) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                clipboardUrl = clipboard.getText()?.text?.let { Urls.first(it) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
    val keyboardController =
        androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(isBulk) {
        if (isBulk) {
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    fun submit(source: SearchSource = provider, rawQuery: String = query) {
        // An analysis is already running; repeating the submit would
        // only restart it. The preview appears on Home, so an ANALYZE
        // outcome moves there immediately instead of leaving this
        // screen looking unchanged while the probe runs elsewhere.
        if (probeState is ProbeState.Analyzing) return
        val outcome = viewModel.submitSearch(source, rawQuery, options)
        if (outcome != SearchSubmitOutcome.BLANK) {
            query = rawQuery.trim()
        }
        if (outcome == SearchSubmitOutcome.SEARCH) {
            providerName = source.name
        }
        if (outcome == SearchSubmitOutcome.ANALYZE) {
            onOpenHome()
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
                SearchInputRow(
                    query = query,
                    isBulk = isBulk,
                    reduceMotion = settings.reduceMotion,
                    focusRequester = focusRequester,
                    onBack = onBack,
                    onQueryChange = { query = it },
                    onClear = {
                        query = ""
                        actions.clearSearchResults()
                        actions.clearProbe()
                    },
                    onSubmit = { submit() },
                )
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
                                    if (viewModel.selectSearchSource(source, query)) {
                                        submit(source, query)
                                    }
                                },
                            )
                        }
                        if (isBulk) {
                            searchBulkSection(
                                detectedUrls = detectedUrls,
                                query = query,
                                bulkFlow = bulkFlow,
                                onBulkFlowChange = { bulkFlow = it },
                                options = options,
                                onOptionsChange = { options = it },
                                bulkSortName = bulkSortName,
                                onBulkSortNameChange = { bulkSortName = it },
                                bulkOverridesEncoded = bulkOverridesEncoded,
                                onBulkOverridesEncodedChange = {
                                    bulkOverridesEncoded = it
                                },
                                actions = actions,
                                onEnqueued = {
                                    query = ""
                                    bulkOverridesEncoded = emptyList()
                                    onOpenDownloads()
                                },
                            )
                        } else when (val state = searchState) {
                            SearchState.Idle -> searchIdleSection(
                                clipboardUrl = clipboardUrl,
                                query = query,
                                history = history,
                                onClipboardClick = { url ->
                                    query = url
                                    submit(rawQuery = url)
                                },
                                onClearHistory = viewModel::clearSearchHistory,
                                onFillHistory = { entry ->
                                    query = entry.query
                                    providerName = entry.source.name
                                },
                                onRemoveHistory = viewModel::removeSearchHistory,
                                onHistoryClick = { entry ->
                                    submit(entry.source, entry.query)
                                },
                            )
                            is SearchState.Searching -> searchSearchingSection(
                                reduceMotion = settings.reduceMotion,
                                onCancelSearch = actions.cancelSearch,
                            )
                            is SearchState.Failed -> searchFailedSection(
                                state = state,
                                onRetry = { submit(state.source, state.query) },
                                onDismiss = actions.clearSearchResults,
                            )
                            is SearchState.Results -> searchResultsSection(
                                state = state,
                                showThumbnails = settings.showThumbnails,
                                onSubmit = { source, text -> submit(source, text) },
                                onClearResults = {
                                    query = ""
                                    actions.clearSearchResults()
                                },
                                onAnalyze = { target, entry ->
                                    actions.analyze(target, options, entry)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    HomePreviewSheet(
        reduceMotion = settings.reduceMotion,
        probeState = probeState,
        cookieProfiles = cookieProfiles,
        templates = templates,
        options = options,
        onOptionsChange = { options = it },
        actions = actions,
        onOpenDownloads = onOpenDownloads,
    )
}
