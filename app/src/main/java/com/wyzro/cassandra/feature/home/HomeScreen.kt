package com.wyzro.cassandra.feature.home

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.runtime.collectAsState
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
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.core.security.decryptedArguments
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
import kotlinx.serialization.json.Json
import java.util.Calendar
import androidx.compose.runtime.setValue

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: CassandraViewModel,
    initialInput: String = "",
    onInitialInputHandled: () -> Unit = {},
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val probeState by viewModel.probeState.collectAsState()
    val searchState by viewModel.searchState.collectAsState()
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val templates by viewModel.templates.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var input by rememberSaveable { mutableStateOf("") }
    var bulkFlow by rememberSaveable { mutableStateOf("auto_video") }
    val searchSource = SearchSource.entries
        .firstOrNull { it.name == settings.lastSearchSource } ?: SearchSource.YOUTUBE
    val snackbarHostState = remember { SnackbarHostState() }
    val queuedEvent by viewModel.queuedEvent.collectAsState()
    var options by remember(settings.defaultOptions) { mutableStateOf(settings.defaultOptions) }

    LaunchedEffect(initialInput) {
        val value = initialInput.trim()
        if (value.isNotBlank()) {
            input = value
            val currentSettings = viewModel.currentSettings()
            options = currentSettings.defaultOptions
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

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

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

    val activeTasks = tasks.filter { it.status in setOf("QUEUED", "RUNNING", "PROBING", "SCHEDULED") }
    val recentTasks = tasks.filter { it.status in setOf("COMPLETED", "FAILED", "PAUSED", "INTERRUPTED") }
        .sortedByDescending { it.updatedAtMillis }
        .take(3)
    val detectedUrls = remember(input) { Urls.extract(input) }

    LaunchedEffect(queuedEvent) {
        val event = queuedEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = if (event.count == 1) {
                resources.getString(R.string.home_queued)
            } else {
                resources.getString(R.string.home_queued_count, event.count)
            },
            actionLabel = resources.getString(R.string.home_change),
            duration = SnackbarDuration.Long,
        )
        viewModel.consumeQueuedEvent()
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.cancelQueued(event.taskIds)
            input = event.restoreInput
            event.changeUrl?.let { viewModel.analyze(it, options) }
        }
    }

    var overflowExpanded by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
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
                                            viewModel.updateSettings {
                                                it.copy(lastSearchSource = source.name)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                },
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
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    viewModel.updateSettings { it.copy(firstRunComplete = true) }
                                    viewModel.initializeEngine()
                                },
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.home_ready))
                            }
                            FilledTonalButton(onClick = { viewModel.initializeEngine() }) {
                                Text(stringResource(R.string.home_prepare_engine))
                            }
                        }
                    }
                }
            }
        }

        item {
            val trimmedInput = input.trim()
            val isSearchPrefix = SearchSource.isSearchInput(trimmedInput)
            val isBulk = detectedUrls.size > 1
            val isSingleLink = detectedUrls.size == 1 || isSearchPrefix
            Column {
                TextField(
                    value = input,
                    onValueChange = {
                        input = it
                        viewModel.clearSearchResults()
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
                        val modeLabels = mapOf(
                            DownloadMode.VIDEO to stringResource(R.string.mode_video),
                            DownloadMode.AUDIO to stringResource(R.string.mode_audio),
                            DownloadMode.SUBTITLES to stringResource(R.string.mode_subtitles),
                            DownloadMode.CUSTOM to stringResource(R.string.mode_custom),
                        )
                        DropdownField(
                            label = stringResource(R.string.download_mode),
                            value = options.mode,
                            options = DownloadMode.entries,
                            optionLabel = { modeLabels.getValue(it) },
                            onValueChange = { mode -> options = options.copy(mode = mode) },
                        )
                        if (options.mode == DownloadMode.VIDEO) {
                            Spacer(Modifier.height(12.dp))
                            val presetLabels = mapOf(
                                QualityPreset.BEST to stringResource(R.string.quality_best),
                                QualityPreset.P2160 to "2160p",
                                QualityPreset.P1440 to "1440p",
                                QualityPreset.P1080 to "1080p",
                                QualityPreset.P720 to "720p",
                                QualityPreset.P480 to "480p",
                                QualityPreset.P360 to "360p",
                                QualityPreset.DATA_SAVER to stringResource(R.string.quality_data_saver),
                                QualityPreset.COMPATIBILITY to stringResource(R.string.quality_compatible),
                            )
                            DropdownField(
                                label = stringResource(R.string.quality),
                                value = options.preset,
                                options = presetLabels.keys.toList(),
                                optionLabel = { presetLabels.getValue(it) },
                                onValueChange = { preset ->
                                    options = options.copy(preset = preset, formatSelector = "")
                                },
                            )
                        }
                        if (options.mode == DownloadMode.AUDIO) {
                            Spacer(Modifier.height(12.dp))
                            DropdownField(
                                label = stringResource(R.string.audio_format),
                                value = options.audioFormat,
                                options = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav"),
                                optionLabel = { it.uppercase() },
                                onValueChange = { format ->
                                    options = options.copy(audioFormat = format)
                                },
                            )
                        }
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
                                    viewModel.enqueueUrls(
                                        input,
                                        bulkOptions,
                                        rememberChoices = bulkFlow == "manual",
                                        notify = false,
                                    )
                                    input = ""
                                }
                                isSingleLink -> {
                                    viewModel.enqueueUrls(
                                        detectedUrls.firstOrNull() ?: trimmedInput,
                                        options,
                                        notify = false,
                                    )
                                    input = ""
                                }
                                else -> viewModel.search(searchSource, trimmedInput, options)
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
                                viewModel.analyze(
                                    detectedUrls.firstOrNull() ?: trimmedInput,
                                    options,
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
                            onClick = viewModel::cancelProbe,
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
                            Button(onClick = { viewModel.analyze(state.url, options) }) {
                                Text(stringResource(R.string.retry))
                            }
                            FilledTonalButton(onClick = viewModel::clearProbe) {
                                Text(stringResource(R.string.dismiss))
                            }
                        }
                    }
                }
            }
            else -> Unit
        }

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
                                onClick = viewModel::cancelSearch,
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
                                        if (target.isNotBlank()) viewModel.analyze(target, options, previewEntry = entry)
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
                                "${task.status.lowercase().replaceFirstChar { it.uppercase() }} · ${Formatting.percent(task.progressPercent)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusChip(task.phase.replace('_', ' '))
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
                                task.status.lowercase().replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
            }
        }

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

    val readyState = probeState as? ProbeState.Ready
    val analyzingEntry = (probeState as? ProbeState.Analyzing)?.previewEntry
    val failedEntryState = (probeState as? ProbeState.Failed)?.takeIf { it.previewEntry != null }
    if (readyState != null || analyzingEntry != null || failedEntryState != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::clearProbe,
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
                    IconButton(onClick = viewModel::clearProbe) {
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
                                viewModel.analyze(
                                    failedEntryState.url,
                                    options,
                                    previewEntry = entry,
                                )
                            },
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                        FilledTonalButton(onClick = viewModel::clearProbe) {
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
                            onClick = viewModel::cancelProbe,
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
                onDismiss = viewModel::clearProbe,
                onMessage = viewModel::showMessage,
                onDownload = { selectedEntries, selectedOptions, scheduledAt, wifiOnly, chargingOnly ->
                    options = selectedOptions
                    viewModel.enqueueMetadata(
                        url = readyState.url,
                        metadata = readyState.metadata,
                        selectedEntries = selectedEntries,
                        options = selectedOptions,
                        scheduledAtMillis = scheduledAt,
                        wifiOnly = wifiOnly,
                        chargingOnly = chargingOnly,
                    )
                    onOpenDownloads()
                },
            )
          }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewContent(
    url: String,
    metadata: MediaMetadata,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.data.CookieProfileEntity>,
    templates: List<com.wyzro.cassandra.core.data.CommandTemplateEntity>,
    reduceMotion: Boolean = false,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    onDownload: (
        List<PlaylistEntry>,
        DownloadOptions,
        Long,
        Boolean?,
        Boolean?,
    ) -> Unit,
) {
    var options by remember(metadata.id, url) { mutableStateOf(initialOptions) }
    val selectedIds = remember(metadata.id, url) {
        mutableStateListOf<String>().apply {
            addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
        }
    }
    var playlistSearch by remember { mutableStateOf("") }
    var scheduledAt by remember { mutableStateOf(0L) }
    var wifiOnly by remember { mutableStateOf<Boolean?>(null) }
    var chargingOnly by remember { mutableStateOf<Boolean?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingDateMillis by remember { mutableStateOf(0L) }

    val visibleEntries = metadata.playlistEntries.filter {
        playlistSearch.isBlank() || it.title.contains(playlistSearch, ignoreCase = true)
    }
    val selectedIdSet = selectedIds.toSet()
    val entriesByKey = metadata.playlistEntries.associateBy { it.id.ifBlank { it.url } }
    val selectedEntries = selectedIds.mapNotNull { entriesByKey[it] }

    Column(
        modifier = Modifier
            .widthIn(max = 880.dp)
            .fillMaxWidth()
            .heightIn(max = 780.dp),
    ) {
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (metadata.isPlaylist) stringResource(R.string.preview_playlist) else stringResource(R.string.preview_media),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.preview_close))
            }
        }

        Row(verticalAlignment = Alignment.Top) {
            if (metadata.thumbnailUrl.isNotBlank()) {
                MediaThumbnail(
                    url = metadata.thumbnailUrl,
                    contentDescription = metadata.title,
                    modifier = Modifier.size(width = 112.dp, height = 64.dp),
                )
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    metadata.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildList {
                        if (metadata.uploader.isNotBlank()) add(metadata.uploader)
                        if (metadata.channel.isNotBlank() && metadata.channel != metadata.uploader) add(metadata.channel)
                        if (metadata.durationSeconds > 0) add(Formatting.duration(metadata.durationSeconds))
                        if (metadata.viewCount > 0) add(stringResource(R.string.views_count, Formatting.compactCount(metadata.viewCount)))
                        if (metadata.isLive) add(stringResource(R.string.live))
                        if (metadata.extractor.isNotBlank()) add(metadata.extractor)
                    }.joinToString(" \u00b7 "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (metadata.description.isNotBlank()) {
            Text(
                metadata.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (metadata.isPlaylist) {
            SectionTitle(
                stringResource(R.string.preview_items),
                subtitle = stringResource(
                    R.string.preview_selected_of,
                    selectedEntries.size,
                    metadata.playlistEntries.size,
                ),
            )
            TextField(
                value = playlistSearch,
                onValueChange = { playlistSearch = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.preview_search_playlist)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        selectedIds.clear()
                        selectedIds.addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.select_all), maxLines = 1) }
                FilledTonalButton(
                    onClick = { selectedIds.clear() },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.select_none), maxLines = 1) }
                FilledTonalButton(
                    onClick = {
                        val reversed = selectedEntries.reversed()
                        selectedIds.clear()
                        selectedIds.addAll(reversed.map { it.id.ifBlank { it.url } })
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.reverse), maxLines = 1) }
            }
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                visibleEntries.forEach { entry ->
                    val key = entry.id.ifBlank { entry.url }
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    if (selectedIdSet.contains(key)) {
                                        selectedIds.remove(key)
                                    } else if (!selectedIds.contains(key)) {
                                        selectedIds.add(key)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = selectedIdSet.contains(key),
                                onCheckedChange = { checked ->
                                    if (checked) { if (!selectedIds.contains(key)) selectedIds.add(key) } else selectedIds.remove(key)
                                },
                            )
                            MediaThumbnail(
                                url = entry.thumbnailUrl,
                                contentDescription = null,
                                modifier = Modifier.size(width = 76.dp, height = 46.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    buildList {
                                        add("#${entry.index}")
                                        if (entry.durationSeconds > 0) add(Formatting.duration(entry.durationSeconds))
                                        if (entry.uploader.isNotBlank()) add(entry.uploader)
                                    }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        val previewContext = LocalContext.current
        val metered = remember {
            previewContext.getSystemService(android.net.ConnectivityManager::class.java)
                ?.isActiveNetworkMetered == true
        }
        if (metered) {
            Text(
                stringResource(R.string.metered_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        var scheduleChoice by remember { mutableStateOf("now") }
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            metadata = metadata,
            cookieProfiles = cookieProfiles,
            templates = templates,
            summaryFirst = true,
            reduceMotion = reduceMotion,
            onApplyTemplate = { template ->
                val templateOptions = template.optionsJson.takeIf { it.isNotBlank() }?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                val candidate = (templateOptions ?: options).copy(
                    customArguments = template.decryptedArguments(),
                )
                val error = Arguments.validateOptions(candidate)
                if (error != null) {
                    onMessage(error)
                } else {
                    options = candidate
                }
            },
            advancedContent = {
                val scheduleLabels = mapOf(
                    "now" to stringResource(R.string.schedule_now),
                    "hour" to stringResource(R.string.schedule_in_hour),
                    "pick" to stringResource(R.string.schedule_pick),
                )
                DropdownField(
                    label = stringResource(R.string.schedule),
                    value = scheduleChoice,
                    options = scheduleLabels.keys.toList(),
                    optionLabel = { scheduleLabels.getValue(it) },
                    onValueChange = { choice ->
                        scheduleChoice = choice
                        when (choice) {
                            "now" -> scheduledAt = 0
                            "hour" -> scheduledAt = System.currentTimeMillis() + 60 * 60 * 1000
                            "pick" -> showDatePicker = true
                        }
                    },
                )
                if (scheduledAt > 0) {
                    Text(
                        stringResource(R.string.scheduled_for, Formatting.dateTime(scheduledAt)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.wifi_only), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.wifi_only_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = wifiOnly == true,
                        onCheckedChange = { wifiOnly = it },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.charging_only), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.charging_only_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = chargingOnly == true,
                        onCheckedChange = { chargingOnly = it },
                    )
                }
            },
        )
        Spacer(Modifier.height(8.dp))
    }
    Button(
        onClick = {
            onDownload(selectedEntries, options, scheduledAt, wifiOnly, chargingOnly)
        },
        enabled = !metadata.isPlaylist || selectedEntries.isNotEmpty(),
        shape = MaterialTheme.shapes.extraLarge,
        elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(
            defaultElevation = 6.dp,
            pressedElevation = 2.dp,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .heightIn(min = 56.dp),
    ) {
        Icon(Icons.Filled.Download, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                scheduledAt > 0 -> stringResource(R.string.schedule_download)
                metadata.isPlaylist -> stringResource(R.string.download_items, selectedEntries.size)
                options.mode == DownloadMode.AUDIO -> stringResource(R.string.download_audio)
                options.mode == DownloadMode.SUBTITLES -> stringResource(R.string.download_subtitles)
                options.mode == DownloadMode.CUSTOM -> stringResource(R.string.download_custom)
                else -> stringResource(R.string.download_action)
            },
        )
    }
    Spacer(Modifier.height(12.dp))
    }

    if (showDatePicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDateMillis = dateState.selectedDateMillis ?: System.currentTimeMillis()
                        showDatePicker = false
                        showTimePicker = true
                    },
                ) { Text(stringResource(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showTimePicker) {
        val calendar = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
        val timeState = rememberTimePickerState(
            initialHour = calendar.get(Calendar.HOUR_OF_DAY),
            initialMinute = calendar.get(Calendar.MINUTE),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.choose_time)) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selected = Calendar.getInstance().apply {
                            timeInMillis = pendingDateMillis
                            set(Calendar.HOUR_OF_DAY, timeState.hour)
                            set(Calendar.MINUTE, timeState.minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        scheduledAt = selected.timeInMillis
                        showTimePicker = false
                    },
                ) { Text(stringResource(R.string.schedule)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
