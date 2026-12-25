package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.ui.AdaptiveLayout

import com.wyzro.cassandra.core.settings.AppSettings

import com.wyzro.cassandra.core.model.TemplateUi

import com.wyzro.cassandra.core.model.TaskSummary

import com.wyzro.cassandra.core.model.CookieProfileUi

import androidx.compose.ui.platform.ClipboardManager

import androidx.compose.runtime.MutableState

import androidx.compose.foundation.lazy.LazyListScope

import androidx.activity.compose.ManagedActivityResultLauncher

import android.net.Uri

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import com.wyzro.cassandra.ui.AccentIconButton
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.options.CommonOptions
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.LinkImportError
import com.wyzro.cassandra.core.util.LinkImportOutcome
import com.wyzro.cassandra.core.util.LinkImportParser
import com.wyzro.cassandra.core.util.LinkImportResult
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SkeletonList
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal class HomeActions(
    val analyze: (String, DownloadOptions?, PlaylistEntry?) -> Unit,
    val search: (SearchSource, String, DownloadOptions?) -> Unit,
    val clearSearchResults: () -> Unit,
    val clearProbe: () -> Unit,
    val cancelProbe: () -> Unit,
    val cancelSearch: () -> Unit,
    val enqueueUrls: (
        String, DownloadOptions?, Long, Boolean, Boolean,
        List<String>?, Map<String, DownloadOptions>,
    ) -> Unit,
    val enqueueMetadata: (
        String, MediaMetadata, List<PlaylistEntry>, DownloadOptions,
        Long, Boolean?, Boolean?, Map<String, DownloadOptions>,
    ) -> Unit,
    val initializeEngine: () -> Unit,
    val updateSettings: ((AppSettings) -> AppSettings) -> Unit,
    val showMessage: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: CassandraViewModel,
    initialInput: String = "",
    onInitialInputHandled: () -> Unit = {},
    activeCount: Int = 0,
    showNavigationActions: Boolean = true,
    onOpenSettings: () -> Unit = {},
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenSearch: (String) -> Unit = {},
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val queueTasks by viewModel.queueTasks.collectAsStateWithLifecycle()
    val recentTasks by viewModel.recentTasks.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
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
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    val inputState = rememberSaveable { mutableStateOf("") }
    var input by inputState
    val bulkFlowState = rememberSaveable { mutableStateOf("auto_video") }
    var bulkFlow by bulkFlowState
    val bulkSortState = rememberSaveable { mutableStateOf(BulkSort.ORIGINAL.name) }
    val bulkOverridesState = rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    val searchSource = SearchSource.entries
        .firstOrNull { it.name == settings.lastSearchSource } ?: SearchSource.YOUTUBE
    val snackbarHostState = remember { SnackbarHostState() }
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

    LaunchedEffect(initialInput) {
        val value = initialInput.trim()
        if (value.isNotBlank()) {
            input = value
            val currentSettings = viewModel.currentSettings()
            options = currentSettings.defaultOptions
            optionsLoaded = true
            if (Urls.extract(value).size <= 1) {
                val query = if (Urls.first(value) == null && !SearchSource.isSearchInput(value)) {
                    "ytsearch5:$value"
                } else {
                    value
                }
                viewModel.analyze(query, currentSettings.defaultOptions)
            }
            onInitialInputHandled()
        }
    }

    var importPreview by remember { mutableStateOf<LinkImportResult?>(null) }
    val batchImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: return@runCatching LinkImportOutcome.Failure(
                                LinkImportError.UNREADABLE,
                            )
                        stream.use {
                            val bytes = LinkImportParser.readCapped(it)
                                ?: return@use LinkImportOutcome.Failure(
                                    LinkImportError.TOO_LARGE,
                                )
                            LinkImportParser.parse(bytes)
                        }
                    }.getOrElse {
                        LinkImportOutcome.Failure(LinkImportError.UNREADABLE)
                    }
                }
                when (outcome) {
                    is LinkImportOutcome.Success -> importPreview = outcome.result
                    is LinkImportOutcome.Failure -> viewModel.showMessage(
                        resources.getString(
                            when (outcome.error) {
                                LinkImportError.EMPTY_FILE ->
                                    R.string.import_error_empty
                                LinkImportError.TOO_LARGE ->
                                    R.string.import_error_too_large
                                LinkImportError.INVALID_ENCODING ->
                                    R.string.import_error_encoding
                                LinkImportError.NO_LINKS ->
                                    R.string.ui_no_supported_links_were_found
                                LinkImportError.UNREADABLE ->
                                    R.string.import_error_unreadable
                            },
                        ),
                    )
                }
            }
        }
    }

    val activeTasks = remember(queueTasks) {
        queueTasks.filter { it.status in TaskStatuses.active }
    }
    val detectedUrls = remember(input) { Urls.extract(input) }

    LaunchedEffect(viewModel) {
        viewModel.queuedEvent.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = if (event.count == 1) {
                    resources.getString(R.string.home_queued)
                } else {
                    resources.getString(R.string.home_queued_count, event.count)
                },
                actionLabel = resources.getString(R.string.home_change),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.cancelQueued(event.taskIds)
                input = event.restoreInput
                event.changeUrl?.let { viewModel.analyze(it, options) }
            }
        }
    }

    val overflowExpandedState = remember { mutableStateOf(false) }
    val clipboardUrl = remember {
        clipboard.getText()?.text?.let { Urls.first(it) }
    }
    var dismissedClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            HomeTopBar(
                activeCount,
                showNavigationActions,
                onOpenSettings,
                onOpenDownloads,
            )
        },
        bottomBar = {
            if (clipboardUrl != null && input.isBlank() &&
                dismissedClipboardUrl != clipboardUrl
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Button(
                        onClick = { actions.analyze(clipboardUrl, options, null) },
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            clipboardUrl,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AccentIconButton(onClick = { dismissedClipboardUrl = clipboardUrl }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.dismiss),
                        )
                    }
                }
            }
        },
    ) { padding ->
    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
    AdaptivePage { layout ->
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = layout.pagePadding,
            vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (layout.isCompact) 12.dp else 16.dp),
    ) {
        item {
            HomeInputSection(
                probeState = probeState,
                searchState = searchState,
                clipboard = clipboard,
                inputState = inputState,
                bulkFlowState = bulkFlowState,
                bulkSortState = bulkSortState,
                bulkOverridesState = bulkOverridesState,
                searchSource = searchSource,
                optionsState = optionsState,
                detectedUrls = detectedUrls,
                actions = actions,
                onOpenSearch = onOpenSearch,
                batchImportLauncher = batchImportLauncher,
                overflowExpandedState = overflowExpandedState,
            )
        }

        homeProbeSection(
            settings = settings,
            probeState = probeState,
            options = options,
            layout = layout,
            actions = actions,
        )

        homeActiveTasksSection(
            settings = settings,
            activeTasks = activeTasks,
            onOpenDownloads = onOpenDownloads,
            onOpenTask = onOpenTask,
        )

        homeRecentTasksSection(
            settings = settings,
            recentTasks = recentTasks,
            onOpenTask = onOpenTask,
        )

    }

    }
    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) { data ->
        androidx.compose.material3.Snackbar(snackbarData = data)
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

    importPreview?.let { preview ->
        LinkImportPreviewDialog(
            result = preview,
            onReplace = {
                input = preview.links.joinToString("\n")
                actions.clearSearchResults()
                importPreview = null
            },
            onAppend = {
                val existing = Urls.extract(input).toSet()
                val added = preview.links.filterNot { it in existing }
                input = listOf(input.trim(), added.joinToString("\n"))
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                actions.clearSearchResults()
                importPreview = null
            },
            onCancel = { importPreview = null },
        )
    }
}

@Composable
internal fun LinkImportPreviewDialog(
    result: LinkImportResult,
    onReplace: () -> Unit,
    onAppend: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.import_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(
                        R.string.import_preview_links,
                        result.links.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (result.duplicateCount > 0) {
                    Text(
                        stringResource(
                            R.string.import_preview_duplicates,
                            result.duplicateCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val skipped = result.rejectedCount + result.credentialCount
                if (skipped > 0) {
                    Text(
                        stringResource(
                            R.string.import_preview_skipped,
                            skipped,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (result.truncated) {
                    Text(
                        stringResource(R.string.import_preview_truncated),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val hosts = result.hostCounts
                if (hosts.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    hosts.take(8).forEach { (host, count) ->
                        Text(
                            stringResource(
                                R.string.import_preview_host,
                                host,
                                count,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hosts.size > 8) {
                        Text(
                            stringResource(
                                R.string.import_preview_more_hosts,
                                hosts.size - 8,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onAppend) {
                    Text(stringResource(R.string.import_append))
                }
                Button(onClick = onReplace) {
                    Text(stringResource(R.string.import_replace))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun HomeTopBar(
    activeCount: Int,
    showNavigationActions: Boolean,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    PageTopBar(
        title = stringResource(R.string.app_name),
        navigationIcon = {
            if (showNavigationActions) {
                AccentIconButton(onClick = onOpenSettings) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.nav_settings),
                    )
                }
            }
        },
        actions = {
            if (showNavigationActions) {
                AccentIconButton(onClick = onOpenDownloads) {
                    BadgedBox(
                        badge = {
                            if (activeCount > 0) {
                                Badge {
                                    Text(activeCount.coerceAtMost(99).toString())
                                }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.History,
                            contentDescription = stringResource(
                                R.string.downloads_tab_history,
                            ),
                        )
                    }
                }
            }
        },
    )
}

@Composable
internal fun HomeInputSection(
    probeState: ProbeState,
    searchState: SearchState,
    clipboard: ClipboardManager,
    inputState: MutableState<String>,
    bulkFlowState: MutableState<String>,
    bulkSortState: MutableState<String>,
    bulkOverridesState: MutableState<List<String>>,
    searchSource: SearchSource,
    optionsState: MutableState<DownloadOptions>,
    detectedUrls: List<String>,
    actions: HomeActions,
    onOpenSearch: (String) -> Unit = {},
    batchImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>? = null,
    overflowExpandedState: MutableState<Boolean>? = null,
) {
    var input by inputState
    var bulkFlow by bulkFlowState
    var options by optionsState
    val trimmedInput = input.trim()
    val isSearchPrefix = SearchSource.isSearchInput(trimmedInput)
    val isBulk = detectedUrls.size > 1
    val isSingleLink = detectedUrls.size == 1 || isSearchPrefix
    Column {
        if (input.isBlank()) {
            // One unified entry point: tapping opens the search interface,
            // where the same field handles queries, URLs, and bulk links.
            var overflowExpanded by remember { mutableStateOf(false) }
            Box {
                StockSearchField(
                    value = "",
                    onValueChange = {},
                    readOnly = true,
                    onExpand = { onOpenSearch("") },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.search_or_paste_url),
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        IconButton(onClick = { overflowExpanded = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(
                                    R.string.home_more_actions,
                                ),
                            )
                        }
                    },
                )
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { overflowExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.bulk_import_file)) },
                        leadingIcon = {
                            Icon(Icons.Filled.FileUpload, contentDescription = null)
                        },
                        onClick = {
                            overflowExpanded = false
                            batchImportLauncher?.launch(
                                arrayOf("text/plain", "text/*", "application/octet-stream"),
                            )
                        },
                    )
                }
            }
            return@Column
        }
        if (isBulk) {
            // Bulk links are form entry, not search: stock outlined
            // field with bounded multiline height.
            OptionTextField(
                label = stringResource(R.string.search_or_paste_url),
                value = input,
                onValueChange = {
                    input = it
                    actions.clearSearchResults()
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
            )
        } else {
            StockSearchField(
                value = input,
                onValueChange = {
                    input = it
                    actions.clearSearchResults()
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(R.string.search_or_paste_url),
                leadingIcon = {
                    Icon(
                        if (trimmedInput.isNotBlank() && detectedUrls.isEmpty() &&
                            !isSearchPrefix
                        ) {
                            Icons.Filled.Search
                        } else {
                            Icons.Filled.Link
                        },
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    Row {
                        if (input.isBlank()) {
                            IconButton(
                                onClick = {
                                    clipboard.getText()?.text?.let { input = it }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.home_paste),
                                )
                            }
                        }
                        if (input.isNotBlank()) {
                            IconButton(onClick = { input = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.home_clear_link),
                                )
                            }
                        }
                    }
                },
            )
        }
        if (!isSingleLink) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isBulk) {
                    stringResource(R.string.bulk_links_detected, detectedUrls.size)
                } else {
                    stringResource(R.string.home_search_query_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isBulk) {
            Spacer(Modifier.height(8.dp))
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
                Spacer(Modifier.height(12.dp))
                CommonOptions(
                    options = options,
                    onOptionsChange = { options = it },
                    metadata = null,
                    showModeAndPreset = true,
                    showEstimate = false,
                    showMusic = false,
                )
            }
            Spacer(Modifier.height(12.dp))
            BulkPerItemSection(
                urls = detectedUrls,
                sort = BulkSort.entries.firstOrNull {
                    it.name == bulkSortState.value
                } ?: BulkSort.ORIGINAL,
                onSortChange = { bulkSortState.value = it.name },
                overrides = PerItemOverride.decodeAll(bulkOverridesState.value),
                onOverrideChange = { url, override ->
                    val updated = PerItemOverride.decodeAll(
                        bulkOverridesState.value,
                    ).toMutableMap()
                    if (override.isEmpty) updated.remove(url) else updated[url] = override
                    bulkOverridesState.value = PerItemOverride.encodeAll(updated)
                },
            )
        }
        if (trimmedInput.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        when {
                            isBulk -> {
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
                                    it.name == bulkSortState.value
                                } ?: BulkSort.ORIGINAL
                                actions.enqueueUrls(
                                    input,
                                    bulkOptions,
                                    0,
                                    bulkFlow == "manual",
                                    false,
                                    sortBulkUrls(detectedUrls, bulkSort),
                                    perItemOptions(
                                        bulkOptions,
                                        PerItemOverride.decodeAll(
                                            bulkOverridesState.value,
                                        ),
                                    ),
                                )
                                input = ""
                                bulkOverridesState.value = emptyList()
                            }
                            isSingleLink -> {
                                actions.enqueueUrls(
                                    detectedUrls.firstOrNull() ?: trimmedInput,
                                    options,
                                    0,
                                    true,
                                    false,
                                    null,
                                    emptyMap(),
                                )
                                input = ""
                            }
                            else -> onOpenSearch(trimmedInput)
                        }
                    },
                    enabled = trimmedInput.isNotBlank() &&
                        searchState !is SearchState.Searching &&
                        (isBulk || isSingleLink).let { linkAction ->
                            !linkAction || probeState !is ProbeState.Analyzing
                        },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(
                        if (isSingleLink || isBulk) {
                            Icons.Filled.Download
                        } else {
                            Icons.Filled.Search
                        },
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isBulk -> stringResource(
                                R.string.home_download_all,
                                detectedUrls.size,
                            )
                            isSingleLink -> stringResource(R.string.download_action)
                            else -> stringResource(
                                R.string.home_search_on,
                                searchSource.label,
                            )
                        },
                        maxLines = 1,
                    )
                }
                if (isSingleLink) {
                    FilledTonalButton(
                        modifier = Modifier.height(48.dp),
                        onClick = {
                            actions.analyze(
                                detectedUrls.firstOrNull() ?: trimmedInput,
                                options,
                                null,
                            )
                        },
                        enabled = probeState !is ProbeState.Analyzing,
                    ) {
                        Text(stringResource(R.string.home_options))
                    }
                }
            }
            TextButton(
                onClick = {
                    batchImportLauncher?.launch(
                        arrayOf("text/plain", "text/*", "application/octet-stream"),
                    )
                },
            ) {
                Icon(
                    Icons.Filled.FileUpload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bulk_import_file))
            }
        }
    }
}

internal fun LazyListScope.homeProbeSection(
    settings: AppSettings,
    probeState: ProbeState,
    options: DownloadOptions,
    layout: AdaptiveLayout,
    actions: HomeActions,
) {
    when (val state = probeState) {
        is ProbeState.Analyzing -> if (state.previewEntry == null) item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.analyzing_link),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    TextButton(onClick = actions.cancelProbe,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1)
                    }
                }
                Text(
                    Urls.displayHost(state.url).ifBlank { state.url },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                SkeletonList(rows = 1, reduceMotion = settings.reduceMotion)
            }
        }
        is ProbeState.Failed -> if (state.previewEntry == null) item {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.analyze_failed_title), style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { actions.analyze(state.url, options, null) }) {
                            Text(stringResource(R.string.retry))
                        }
                        FilledTonalButton(onClick = actions.clearProbe) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

internal fun LazyListScope.homeSearchSection(
    settings: AppSettings,
    searchState: SearchState,
    options: DownloadOptions,
    actions: HomeActions,
) {
    when (val state = searchState) {
            is SearchState.Searching -> item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.search_searching),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        TextButton(onClick = actions.cancelSearch,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.cancel), maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    SkeletonList(rows = 3, reduceMotion = settings.reduceMotion)
                }
            }
            is SearchState.Failed -> item {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            is SearchState.Results -> {
                if (state.entries.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.search_no_results_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    item { SectionTitle(stringResource(R.string.search_results)) }
                    items(state.entries, key = { it.id.ifBlank { it.url } + it.index }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val target = when {
                                        entry.url.startsWith("http") -> entry.url
                                        state.source == SearchSource.YOUTUBE && entry.id.isNotBlank() ->
                                            "https://www.youtube.com/watch?v=${entry.id}"
                                        else -> entry.url
                                    }
                                    if (target.isNotBlank()) actions.analyze(target, options, entry)
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (settings.showThumbnails) {
                                MediaThumbnail(
                                    url = entry.thumbnailUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(width = 92.dp, height = 56.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    buildList {
                                        if (entry.uploader.isNotBlank()) add(entry.uploader)
                                        if (entry.durationSeconds > 0) {
                                            add(Formatting.duration(entry.durationSeconds))
                                        }
                                        add(state.source.label)
                                    }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            SearchState.Idle -> Unit
        }
}

internal fun LazyListScope.homeActiveTasksSection(
    settings: AppSettings,
    activeTasks: List<TaskSummary>,
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
) {
    if (activeTasks.isNotEmpty()) {
        item {
            SectionTitle(
                stringResource(R.string.active_downloads),
                subtitle = stringResource(R.string.in_queue, activeTasks.size),
            )
        }
        items(activeTasks.take(3), key = { it.id }) { task ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTask(task.id) }
                    .padding(vertical = 12.dp),
            ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.showThumbnails) {
                        MediaThumbnail(
                            url = task.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(
                                width = if (settings.compactCards) 64.dp else 88.dp,
                                height = if (settings.compactCards) 40.dp else 54.dp,
                            ),
                        )
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (task.incognito) {
                                stringResource(R.string.detail_untitled)
                            } else {
                                task.title
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${downloadStatusLabel(task.status)} · ${Formatting.percent(task.progressPercent)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { task.progressPercent.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            }
        }
        item {
            FilledTonalButton(onClick = onOpenDownloads, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.view_queue))
            }
        }
    }
}

internal fun LazyListScope.homeRecentTasksSection(
    settings: AppSettings,
    recentTasks: List<TaskSummary>,
    onOpenTask: (String) -> Unit,
) {
    if (recentTasks.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.recent)) }
        items(recentTasks, key = { it.id }) { task ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTask(task.id) }
                    .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (settings.showThumbnails) {
                        MediaThumbnail(
                            url = task.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(
                                width = if (settings.compactCards) 56.dp else 76.dp,
                                height = if (settings.compactCards) 36.dp else 48.dp,
                            ),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (task.incognito) {
                                stringResource(R.string.detail_untitled)
                            } else {
                                task.title
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            downloadStatusLabel(task.status),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
        }
    }
}

@Composable
internal fun HomePreviewSheet(
    settings: AppSettings,
    probeState: ProbeState,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    optionsState: MutableState<DownloadOptions>,
    actions: HomeActions,
    onOpenDownloads: () -> Unit,
) {
    var options by optionsState
    val readyState = probeState as? ProbeState.Ready
    val analyzingEntry = (probeState as? ProbeState.Analyzing)?.previewEntry
    val failedEntryState = (probeState as? ProbeState.Failed)?.takeIf { it.previewEntry != null }
    if (readyState != null || analyzingEntry != null || failedEntryState != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = actions.clearProbe,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
          if (readyState == null) {
            val entry = analyzingEntry ?: failedEntryState!!.previewEntry!!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.preview_media),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = actions.clearProbe) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.preview_close),
                        )
                    }
                }
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (entry.thumbnailUrl.isNotBlank()) {
                        MediaThumbnail(
                            url = entry.thumbnailUrl,
                            contentDescription = entry.title,
                            modifier = Modifier.size(width = 128.dp, height = 76.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val entryMeta = buildList {
                            if (entry.uploader.isNotBlank()) add(entry.uploader)
                            if (entry.durationSeconds > 0) {
                                add(Formatting.duration(entry.durationSeconds))
                            }
                        }.joinToString(" \u00b7 ")
                        if (entryMeta.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                entryMeta,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                }
                if (failedEntryState != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.analyze_failed_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        failedEntryState.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                                actions.analyze(
                                    failedEntryState.url,
                                    options,
                                    entry,
                                )
                            },
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                        FilledTonalButton(onClick = actions.clearProbe) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.analyzing_link),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        TextButton(onClick = actions.cancelProbe,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.cancel), maxLines = 1)
                        }
                    }
                    SkeletonList(rows = 1, reduceMotion = settings.reduceMotion)
                }
                Spacer(Modifier.height(12.dp))
            }
          } else {
            PreviewContent(
                url = readyState.url,
                metadata = readyState.metadata,
                initialOptions = options,
                cookieProfiles = cookieProfiles,
                templates = templates,
                reduceMotion = settings.reduceMotion,
                onDismiss = actions.clearProbe,
                onMessage = actions.showMessage,
                onDownload = { selectedEntries, selectedOptions, scheduledAt, wifiOnly, chargingOnly, effectiveMetadata, perItem ->
                    options = selectedOptions
                    actions.enqueueMetadata(
                        readyState.url,
                        effectiveMetadata,
                        selectedEntries,
                        selectedOptions,
                        scheduledAt,
                        wifiOnly,
                        chargingOnly,
                        perItem,
                    )
                    onOpenDownloads()
                },
            )
          }
        }
    }
}
