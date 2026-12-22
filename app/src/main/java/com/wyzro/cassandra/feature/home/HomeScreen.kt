package com.wyzro.cassandra.feature.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.ChoiceGrid
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.SkeletonList
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.Calendar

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
    val scope = rememberCoroutineScope()

    var input by remember { mutableStateOf("") }
    var bulkInput by remember { mutableStateOf("") }
    var homeTab by rememberSaveable { mutableStateOf("single") }
    var bulkFlow by rememberSaveable { mutableStateOf("auto_video") }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchSourceName by rememberSaveable { mutableStateOf(SearchSource.YOUTUBE.name) }
    var options by remember(settings.defaultOptions) { mutableStateOf(settings.defaultOptions) }
    var clipboardSuggestion by remember { mutableStateOf("") }

    LaunchedEffect(initialInput) {
        val value = initialInput.trim()
        if (value.isNotBlank()) {
            input = value
            val currentSettings = viewModel.currentSettings()
            options = currentSettings.defaultOptions
            val query = if (Urls.first(value) == null && !value.startsWith("ytsearch")) {
                "ytsearch5:$value"
            } else {
                value
            }
            viewModel.analyze(query, currentSettings.defaultOptions)
            onInitialInputHandled()
        }
    }

    LaunchedEffect(settings.clipboardSuggestions) {
        if (settings.clipboardSuggestions) {
            val text = clipboard.getText()?.text.orEmpty()
            clipboardSuggestion = Urls.first(text).orEmpty()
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
                    viewModel.showMessage("No supported links were found, or the file is larger than 2 MB.")
                } else {
                    bulkInput = links.take(1000).joinToString("\n")
                    homeTab = "bulk"
                }
            }
        }
    }

    val activeTasks = tasks.filter { it.status in setOf("QUEUED", "RUNNING", "PROBING", "SCHEDULED") }
    val recentTasks = tasks.filter { it.status in setOf("COMPLETED", "FAILED", "PAUSED", "INTERRUPTED") }
        .sortedByDescending { it.updatedAtMillis }
        .take(5)
    val detectedUrls = remember(bulkInput) { Urls.extract(bulkInput) }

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
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                            OutlinedButton(onClick = { viewModel.initializeEngine() }) {
                                Text(stringResource(R.string.home_prepare_engine))
                            }
                        }
                    }
                }
            }
        }

        item {
            Column {
                Text(
                    stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            "single" to stringResource(R.string.home_tab_single),
                            "bulk" to stringResource(R.string.home_tab_bulk),
                            "search" to stringResource(R.string.home_tab_search),
                        ).forEach { (tab, label) ->
                            val selected = homeTab == tab
                            Surface(
                                modifier = Modifier.weight(1f).clickable { homeTab = tab },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            ) {
                                Text(
                                    label,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (homeTab == "single") {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.home_link_or_search)) },
                        placeholder = { Text("https://…") },
                        leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                        trailingIcon = {
                            Row {
                                IconButton(
                                    onClick = {
                                        clipboard.getText()?.text?.let { input = it }
                                    },
                                ) {
                                    Icon(Icons.Filled.ContentPaste, contentDescription = stringResource(R.string.home_paste))
                                }
                                if (input.isNotBlank()) {
                                    IconButton(onClick = { input = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.home_clear_link))
                                    }
                                }
                            }
                        },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        supportingText = {
                            Text(
                                when {
                                    Urls.first(input) != null -> stringResource(R.string.home_link_detected)
                                    input.isBlank() -> stringResource(R.string.home_link_hint)
                                    else -> stringResource(R.string.home_search_query_hint)
                                },
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val value = input.trim()
                            val query = if (Urls.first(value) == null && !value.startsWith("ytsearch")) {
                                "ytsearch5:$value"
                            } else {
                                value
                            }
                            viewModel.analyze(query, options)
                        },
                        enabled = input.isNotBlank() && probeState !is ProbeState.Analyzing,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.home_analyze))
                    }
                } else if (homeTab == "bulk") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.bulk_links),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                clipboard.getText()?.text?.let { bulkInput = it }
                            },
                        ) {
                            Icon(
                                Icons.Filled.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.bulk_paste))
                        }
                        if (bulkInput.isNotBlank()) {
                            IconButton(onClick = { bulkInput = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.bulk_clear),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val bulkLinksDescription = stringResource(R.string.bulk_links)
                    OutlinedTextField(
                        value = bulkInput,
                        onValueChange = { bulkInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 168.dp)
                            .semantics { contentDescription = bulkLinksDescription },
                        placeholder = { Text("https://…\nhttps://…\nhttps://…") },
                        minLines = 6,
                        maxLines = 12,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (detectedUrls.isEmpty()) {
                            stringResource(R.string.bulk_one_per_line)
                        } else {
                            stringResource(R.string.bulk_links_detected, detectedUrls.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(R.string.bulk_flow_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    listOf(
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
                    ).forEach { (flow, title, subtitle) ->
                        val selected = bulkFlow == flow
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { bulkFlow = flow },
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            contentColor = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    when (flow) {
                                        "auto_mp3" -> Icons.Filled.AudioFile
                                        "manual" -> Icons.Filled.Terminal
                                        else -> Icons.Filled.VideoFile
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (bulkFlow == "manual") {
                        Spacer(Modifier.height(4.dp))
                        ChoiceGrid(
                            options = DownloadMode.entries,
                            selected = options.mode,
                            label = { mode ->
                                stringResource(
                                    when (mode) {
                                        DownloadMode.VIDEO -> R.string.mode_video
                                        DownloadMode.AUDIO -> R.string.mode_audio
                                        DownloadMode.SUBTITLES -> R.string.mode_subtitles
                                        DownloadMode.CUSTOM -> R.string.mode_custom
                                    },
                                )
                            },
                            onSelect = { mode -> options = options.copy(mode = mode) },
                            columns = 4,
                        )
                        if (options.mode == DownloadMode.VIDEO) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.quality),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(8.dp))
                            ChoiceGrid(
                                options = QualityPreset.entries
                                    .filter { it != QualityPreset.CUSTOM_FORMAT },
                                selected = options.preset,
                                label = { preset ->
                                    when (preset) {
                                        QualityPreset.BEST -> stringResource(R.string.quality_best)
                                        QualityPreset.DATA_SAVER -> stringResource(R.string.quality_data_saver)
                                        QualityPreset.COMPATIBILITY -> stringResource(R.string.quality_compatible)
                                        QualityPreset.CUSTOM_FORMAT -> stringResource(R.string.mode_custom)
                                        QualityPreset.P2160 -> "2160p"
                                        QualityPreset.P1440 -> "1440p"
                                        QualityPreset.P1080 -> "1080p"
                                        QualityPreset.P720 -> "720p"
                                        QualityPreset.P480 -> "480p"
                                        QualityPreset.P360 -> "360p"
                                    }
                                },
                                onSelect = { preset ->
                                    options = options.copy(preset = preset, formatSelector = "")
                                },
                                columns = 3,
                            )
                        }
                        if (options.mode == DownloadMode.AUDIO) {
                            Spacer(Modifier.height(12.dp))
                            ChoiceGrid(
                                options = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav"),
                                selected = options.audioFormat,
                                label = { it.uppercase() },
                                onSelect = { format -> options = options.copy(audioFormat = format) },
                                columns = 3,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                viewModel.enqueueUrls(bulkInput, bulkOptions)
                                onOpenDownloads()
                            },
                            enabled = detectedUrls.isNotEmpty(),
                            modifier = Modifier.weight(1f).height(52.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (detectedUrls.size == 1) {
                                    stringResource(R.string.bulk_start_one)
                                } else {
                                    stringResource(R.string.bulk_start, detectedUrls.size)
                                },
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { batchImportLauncher.launch(arrayOf("text/plain", "text/*")) },
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(52.dp),
                        ) {
                            Icon(
                                Icons.Filled.FileUpload,
                                contentDescription = stringResource(R.string.bulk_import_file),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                } else {
                    val searchSource = SearchSource.entries
                        .firstOrNull { it.name == searchSourceName } ?: SearchSource.YOUTUBE
                    Text(
                        stringResource(R.string.search_source),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    ChoiceGrid(
                        options = SearchSource.entries,
                        selected = searchSource,
                        label = { it.label },
                        onSelect = { searchSourceName = it.name },
                        columns = 2,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.search_query)) },
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.home_clear_link),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.search(searchSource, searchQuery, options) },
                        enabled = searchQuery.isNotBlank() && searchState !is SearchState.Searching,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.search_button))
                    }
                }
            }
        }

        when (val state = probeState) {
            is ProbeState.Analyzing -> item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.analyzing_link),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::cancelProbe) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                    Text(
                        Urls.displayHost(state.url).ifBlank { state.url },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(16.dp))
                    SkeletonList(rows = 3, reduceMotion = settings.reduceMotion)
                }
            }
            is ProbeState.Failed -> item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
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
                            OutlinedButton(onClick = viewModel::clearProbe) {
                                Text(stringResource(R.string.dismiss))
                            }
                        }
                    }
                }
            }
            else -> Unit
        }

        if (homeTab == "search") {
            when (val state = searchState) {
                is SearchState.Searching -> item {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.search_searching),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::cancelSearch) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        SkeletonList(rows = 5, reduceMotion = settings.reduceMotion)
                    }
                }
                is SearchState.Failed -> item {
                    EmptyState(
                        icon = Icons.Filled.ErrorOutline,
                        title = stringResource(R.string.search_failed_title),
                        message = state.message,
                    )
                }
                is SearchState.Results -> {
                    if (state.entries.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Filled.Search,
                                title = stringResource(R.string.search_no_results_title),
                                message = stringResource(R.string.search_no_results_body),
                            )
                        }
                    } else {
                        item { SectionTitle(stringResource(R.string.search_results)) }
                        items(state.entries, key = { it.id.ifBlank { it.url } + it.index }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        val target = when {
                                            entry.url.startsWith("http") -> entry.url
                                            state.source == SearchSource.YOUTUBE && entry.id.isNotBlank() ->
                                                "https://www.youtube.com/watch?v=${entry.id}"
                                            else -> entry.url
                                        }
                                        if (target.isNotBlank()) viewModel.analyze(target, options)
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
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
                SearchState.Idle -> item {
                    EmptyState(
                        icon = Icons.Filled.Search,
                        title = stringResource(R.string.search_empty_title),
                        message = stringResource(R.string.search_empty_body),
                    )
                }
            }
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
                        .clip(RoundedCornerShape(16.dp))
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
                                task.title,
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
                        progress = { task.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            item {
                OutlinedButton(onClick = onOpenDownloads, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.view_queue))
                }
            }
        }

        if (homeTab == "single") {
            item { SectionTitle(stringResource(R.string.recent)) }
            if (recentTasks.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Download,
                        title = stringResource(R.string.recent_empty_title),
                        message = stringResource(R.string.recent_empty_body),
                    )
                }
            } else {
                items(recentTasks, key = { it.id }) { task ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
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
                                task.title,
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
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }

    }

    }

    val readyState = probeState as? ProbeState.Ready
    if (readyState != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::clearProbe,
            sheetState = sheetState,
        ) {
            PreviewContent(
                url = readyState.url,
                metadata = readyState.metadata,
                initialOptions = options,
                cookieProfiles = cookieProfiles,
                templates = templates,
                onDismiss = viewModel::clearProbe,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewContent(
    url: String,
    metadata: MediaMetadata,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.data.CookieProfileEntity>,
    templates: List<com.wyzro.cassandra.core.data.CommandTemplateEntity>,
    onDismiss: () -> Unit,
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
            .heightIn(max = 900.dp)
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

        MediaThumbnail(
            url = metadata.thumbnailUrl,
            contentDescription = metadata.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .heightIn(max = 360.dp),
        )
        Column {
            Text(metadata.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                buildList {
                    if (metadata.uploader.isNotBlank()) add(metadata.uploader)
                    if (metadata.channel.isNotBlank() && metadata.channel != metadata.uploader) add(metadata.channel)
                    if (metadata.durationSeconds > 0) add(Formatting.duration(metadata.durationSeconds))
                    if (metadata.viewCount > 0) add(stringResource(R.string.views_count, Formatting.compactCount(metadata.viewCount)))
                    if (metadata.isLive) add(stringResource(R.string.live))
                    if (metadata.extractor.isNotBlank()) add(metadata.extractor)
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (metadata.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    metadata.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
            OutlinedTextField(
                value = playlistSearch,
                onValueChange = { playlistSearch = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.preview_search_playlist)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        selectedIds.clear()
                        selectedIds.addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
                    },
                    modifier = Modifier.weight(1f).height(44.dp),
                ) { Text(stringResource(R.string.select_all), maxLines = 1) }
                OutlinedButton(
                    onClick = { selectedIds.clear() },
                    modifier = Modifier.weight(1f).height(44.dp),
                ) { Text(stringResource(R.string.select_none), maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        val reversed = selectedEntries.reversed()
                        selectedIds.clear()
                        selectedIds.addAll(reversed.map { it.id.ifBlank { it.url } })
                    },
                    modifier = Modifier.weight(1f).height(44.dp),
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
                                .clip(RoundedCornerShape(16.dp))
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

        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            metadata = metadata,
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = { template ->
                val templateOptions = template.optionsJson.takeIf { it.isNotBlank() }?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                options = (templateOptions ?: options).copy(
                    customArguments = template.arguments,
                )
            },
        )

        SectionTitle(stringResource(R.string.schedule))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { scheduledAt = 0 },
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.schedule_now))
            }
            OutlinedButton(
                onClick = { scheduledAt = System.currentTimeMillis() + 60 * 60 * 1000 },
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.Schedule, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.schedule_in_hour))
            }
            OutlinedButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Text(stringResource(R.string.schedule_pick), maxLines = 1)
            }
        }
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

        Button(
            onClick = {
                onDownload(selectedEntries, options, scheduledAt, wifiOnly, chargingOnly)
            },
            enabled = !metadata.isPlaylist || selectedEntries.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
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
        Spacer(Modifier.height(24.dp))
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
