package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.ui.downloadPhaseLabel
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskStatus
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

import android.os.Build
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.CommonOptions
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.rememberNotificationPermissionRequester
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.SkeletonList
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import androidx.compose.runtime.setValue

internal class HomeActions(
    val analyze: (String, DownloadOptions?, PlaylistEntry?) -> Unit,
    val search: (SearchSource, String, DownloadOptions?) -> Unit,
    val clearSearchResults: () -> Unit,
    val clearProbe: () -> Unit,
    val cancelProbe: () -> Unit,
    val cancelSearch: () -> Unit,
    val enqueueUrls: (String, DownloadOptions?, Long, Boolean, Boolean) -> Unit,
    val enqueueMetadata: (String, MediaMetadata, List<PlaylistEntry>, DownloadOptions, Long, Boolean?, Boolean?) -> Unit,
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
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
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
            enqueueUrls = { raw, opts, at, remember, notify ->
                viewModel.enqueueUrls(raw, opts, at, remember, notify)
            },
            enqueueMetadata = { url, metadata, entries, opts, at, wifi, charging ->
                viewModel.enqueueMetadata(url, metadata, entries, opts, at, wifi, charging)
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

    val requestNotificationPermission = rememberNotificationPermissionRequester()

    val batchImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readBytes()
                        if (bytes.size > 2_000_000) "" else bytes.decodeToString()
                    }.orEmpty()
                }
                val links = Urls.extract(text)
                if (links.isEmpty()) {
                    viewModel.showMessage(resources.getString(R.string.ui_no_supported_links_were_found_or_the_file_is_lar))
                } else {
                    input = links.take(1000).joinToString("\n")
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
    var overflowExpanded by overflowExpandedState
    Scaffold(
        topBar = {
            HomeTopBar(
                searchSource = searchSource,
                batchImportLauncher = batchImportLauncher,
                overflowExpandedState = overflowExpandedState,
                actions = actions,
            )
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
        if (!settings.firstRunComplete) {
            item {
                HomeFirstRunCard(
                    settings = settings,
                    layout = layout,
                    requestNotificationPermission = requestNotificationPermission,
                    actions = actions,
                )
            }
        }

        item {
            HomeInputSection(
                probeState = probeState,
                searchState = searchState,
                clipboard = clipboard,
                inputState = inputState,
                bulkFlowState = bulkFlowState,
                searchSource = searchSource,
                optionsState = optionsState,
                detectedUrls = detectedUrls,
                actions = actions,
            )
        }

        homeProbeSection(
            settings = settings,
            probeState = probeState,
            options = options,
            layout = layout,
            actions = actions,
        )

        homeSearchSection(
            settings = settings,
            searchState = searchState,
            options = options,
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
        androidx.compose.material3.Snackbar(
            snackbarData = data,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.inversePrimary,
        )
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
internal fun HomeTopBar(
    searchSource: SearchSource,
    batchImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    overflowExpandedState: MutableState<Boolean>,
    actions: HomeActions,
) {
    var overflowExpanded by overflowExpandedState
    PageTopBar(
        title = stringResource(R.string.home_title),
        actions = {
                Box {
                    IconButton(onClick = { overflowExpanded = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.home_more_actions),
                        )
                    }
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
                                batchImportLauncher.launch(arrayOf("text/plain", "text/*"))
                            },
                        )
                        Text(
                            stringResource(R.string.home_search_source),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        SearchSource.entries.forEach { source ->
                            DropdownMenuItem(
                                text = { Text(source.label) },
                                leadingIcon = {
                                    if (source == searchSource) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    } else {
                                        Spacer(Modifier.width(24.dp))
                                    }
                                },
                                onClick = {
                                    overflowExpanded = false
                                    actions.updateSettings {
                                        it.copy(lastSearchSource = source.name)
                                    }
                                },
                            )
                        }
                    }
                }
        },
    )
}

@Composable
internal fun HomeFirstRunCard(
    settings: AppSettings,
    layout: AdaptiveLayout,
    requestNotificationPermission: () -> Unit,
    actions: HomeActions,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(if (layout.isCompact) 16.dp else 20.dp)) {
            Text(stringResource(R.string.home_finish_setup), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.home_setup_body, settings.destinationLabel),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        requestNotificationPermission()
                        actions.updateSettings { it.copy(firstRunComplete = true) }
                        actions.initializeEngine()
                    },
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_ready))
                }
                FilledTonalButton(onClick = { actions.initializeEngine() }) {
                    Text(stringResource(R.string.home_prepare_engine))
                }
            }
        }
    }
}

@Composable
internal fun HomeInputSection(
    probeState: ProbeState,
    searchState: SearchState,
    clipboard: ClipboardManager,
    inputState: MutableState<String>,
    bulkFlowState: MutableState<String>,
    searchSource: SearchSource,
    optionsState: MutableState<DownloadOptions>,
    detectedUrls: List<String>,
    actions: HomeActions,
) {
    var input by inputState
    var bulkFlow by bulkFlowState
    var options by optionsState
    val trimmedInput = input.trim()
    val isSearchPrefix = SearchSource.isSearchInput(trimmedInput)
    val isBulk = detectedUrls.size > 1
    val isSingleLink = detectedUrls.size == 1 || isSearchPrefix
    Column {
        TextField(
            value = input,
            onValueChange = {
                input = it
                actions.clearSearchResults()
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.home_link_or_search)) },
            placeholder = { Text(stringResource(R.string.home_input_placeholder)) },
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
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedLabelColor = MaterialTheme.colorScheme.primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                cursorColor = MaterialTheme.colorScheme.primary,
            ),
            minLines = if (isBulk) 3 else 1,
            maxLines = if (isBulk) 8 else 3,
            supportingText = {
                Text(
                    when {
                        isBulk -> stringResource(
                            R.string.bulk_links_detected,
                            detectedUrls.size,
                        )
                        isSingleLink -> stringResource(R.string.home_link_detected)
                        trimmedInput.isBlank() -> stringResource(R.string.home_link_hint)
                        else -> stringResource(R.string.home_search_query_hint)
                    },
                )
            },
        )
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
                )
            }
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
                            actions.enqueueUrls(
                                input,
                                bulkOptions,
                                0,
                                bulkFlow == "manual",
                                false,
                            )
                            input = ""
                        }
                        isSingleLink -> {
                            actions.enqueueUrls(
                                detectedUrls.firstOrNull() ?: trimmedInput,
                                options,
                                0,
                                true,
                                false,
                            )
                            input = ""
                        }
                        else -> actions.search(searchSource, trimmedInput, options)
                    }
                },
                enabled = trimmedInput.isNotBlank() &&
                    searchState !is SearchState.Searching &&
                    (isBulk || isSingleLink).let { linkAction ->
                        !linkAction || probeState !is ProbeState.Analyzing
                    },
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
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
                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.heightIn(min = 56.dp),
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
                    TextButton(
                        onClick = actions.cancelProbe,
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(modifier = Modifier.padding(if (layout.isCompact) 16.dp else 22.dp)) {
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
                        TextButton(
                            onClick = actions.cancelSearch,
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
                                .clip(MaterialTheme.shapes.medium)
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
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onOpenTask(task.id) }
                    .padding(vertical = 10.dp),
            ) {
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
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusChip(downloadPhaseLabel(task.phase))
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { task.progressPercent.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    drawStopIndicator = {},
                )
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
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onOpenTask(task.id) }
                        .padding(vertical = 10.dp),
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
                            downloadStatusLabel(task.status),
                            style = MaterialTheme.typography.bodyMedium,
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
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            dragHandle = {
                Surface(
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp).size(width = 44.dp, height = 5.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {}
            },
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
                Row(verticalAlignment = Alignment.Top) {
                    if (entry.thumbnailUrl.isNotBlank()) {
                        MediaThumbnail(
                            url = entry.thumbnailUrl,
                            contentDescription = entry.title,
                            modifier = Modifier.size(width = 112.dp, height = 64.dp),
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
                        Button(
                            onClick = {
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
                        TextButton(
                            onClick = actions.cancelProbe,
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
                onDownload = { selectedEntries, selectedOptions, scheduledAt, wifiOnly, chargingOnly ->
                    options = selectedOptions
                    actions.enqueueMetadata(
                        readyState.url,
                        readyState.metadata,
                        selectedEntries,
                        selectedOptions,
                        scheduledAt,
                        wifiOnly,
                        chargingOnly,
                    )
                    onOpenDownloads()
                },
            )
          }
        }
    }
}
