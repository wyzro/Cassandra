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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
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
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val templates by viewModel.templates.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var input by remember { mutableStateOf("") }
    var bulkInput by remember { mutableStateOf("") }
    var bulkMode by rememberSaveable { mutableStateOf(false) }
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
                    bulkMode = true
                    viewModel.enqueueUrls(bulkInput, options)
                    onOpenDownloads()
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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Column(modifier = Modifier.padding(if (layout.isCompact) 16.dp else 20.dp)) {
                        Text("Finish setup", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Downloads save to ${settings.destinationLabel}. Notification permission is requested when the first download starts.",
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
                                Text("Ready")
                            }
                            OutlinedButton(onClick = { viewModel.initializeEngine() }) {
                                Text("Prepare engine")
                            }
                        }
                    }
                }
            }
        }

        item {
            Column {
                Text(
                    "Download",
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
                        listOf(false to "Single", true to "Bulk").forEach { (isBulk, label) ->
                            val selected = bulkMode == isBulk
                            Surface(
                                modifier = Modifier.weight(1f).clickable { bulkMode = isBulk },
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
                if (!bulkMode) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Link or search") },
                        placeholder = { Text("https://…") },
                        leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                        trailingIcon = {
                            Row {
                                IconButton(
                                    onClick = {
                                        clipboard.getText()?.text?.let { input = it }
                                    },
                                ) {
                                    Icon(Icons.Filled.ContentPaste, contentDescription = "Paste from clipboard")
                                }
                                if (input.isNotBlank()) {
                                    IconButton(onClick = { input = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear link")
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
                                    Urls.first(input) != null -> "Link detected."
                                    input.isBlank() -> "Video, audio, playlist, channel, or search."
                                    else -> "Search query."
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
                        Text("Analyze")
                    }
                } else {
                    OutlinedTextField(
                        value = bulkInput,
                        onValueChange = { bulkInput = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 168.dp),
                        label = { Text("Links") },
                        placeholder = { Text("https://…\nhttps://…\nhttps://…") },
                        trailingIcon = {
                            Column {
                                IconButton(
                                    onClick = {
                                        clipboard.getText()?.text?.let { bulkInput = it }
                                    },
                                ) {
                                    Icon(Icons.Filled.ContentPaste, contentDescription = "Paste links from clipboard")
                                }
                                if (bulkInput.isNotBlank()) {
                                    IconButton(onClick = { bulkInput = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear links")
                                    }
                                }
                            }
                        },
                        minLines = 6,
                        maxLines = 12,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        supportingText = {
                            Text(
                                if (detectedUrls.isEmpty()) {
                                    "One link per line."
                                } else {
                                    "${detectedUrls.size} links detected."
                                },
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                viewModel.enqueueUrls(bulkInput, options.copy(mode = DownloadMode.VIDEO))
                                onOpenDownloads()
                            },
                            enabled = detectedUrls.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) {
                            Icon(Icons.Filled.VideoFile, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Video", maxLines = 1, softWrap = false)
                        }
                        FilledTonalButton(
                            onClick = {
                                viewModel.enqueueUrls(bulkInput, options.copy(mode = DownloadMode.AUDIO))
                                onOpenDownloads()
                            },
                            enabled = detectedUrls.isNotEmpty(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) {
                            Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Audio", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { batchImportLauncher.launch(arrayOf("text/plain", "text/*")) },
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(50.dp),
                        ) {
                            Icon(Icons.Filled.FileUpload, contentDescription = "Import links file", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        when (val state = probeState) {
            is ProbeState.Analyzing -> item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))) {
                    Row(
                        modifier = Modifier.padding(if (layout.isCompact) 16.dp else 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Analyzing link", style = MaterialTheme.typography.titleMedium)
                            Text(
                                Urls.displayHost(state.url).ifBlank { state.url },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = viewModel::cancelProbe) { Text("Cancel") }
                    }
                }
            }
            is ProbeState.Failed -> item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Column(modifier = Modifier.padding(if (layout.isCompact) 16.dp else 22.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text("Could not analyze this link", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(state.message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { viewModel.analyze(state.url, options) }) {
                                Text("Retry")
                            }
                            OutlinedButton(onClick = viewModel::clearProbe) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }
            else -> Unit
        }

        if (activeTasks.isNotEmpty()) {
            item {
                SectionTitle("Active downloads", subtitle = "${activeTasks.size} in queue")
            }
            items(activeTasks.take(3), key = { it.id }) { task ->
                Card(
                    onClick = { onOpenTask(task.id) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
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
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { task.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item {
                OutlinedButton(onClick = onOpenDownloads, modifier = Modifier.fillMaxWidth()) {
                    Text("View download queue")
                }
            }
        }

        if (recentTasks.isNotEmpty()) {
            item { SectionTitle("Recent") }
            items(recentTasks, key = { it.id }) { task ->
                Card(
                    onClick = { onOpenTask(task.id) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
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
                if (metadata.isPlaylist) "Playlist preview" else "Media preview",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Close preview")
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
                    if (metadata.viewCount > 0) add("${Formatting.compactCount(metadata.viewCount)} views")
                    if (metadata.isLive) add("Live")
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
                "Items",
                subtitle = "${selectedEntries.size} of ${metadata.playlistEntries.size} selected",
            )
            OutlinedTextField(
                value = playlistSearch,
                onValueChange = { playlistSearch = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search playlist") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        selectedIds.clear()
                        selectedIds.addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
                    },
                ) { Text("Select all") }
                OutlinedButton(onClick = { selectedIds.clear() }) { Text("Select none") }
                OutlinedButton(
                    onClick = {
                        val reversed = selectedEntries.reversed()
                        selectedIds.clear()
                        selectedIds.addAll(reversed.map { it.id.ifBlank { it.url } })
                    },
                ) { Text("Reverse") }
            }
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                visibleEntries.forEach { entry ->
                    val key = entry.id.ifBlank { entry.url }
                    Card(
                        onClick = {
                            if (selectedIdSet.contains(key)) selectedIds.remove(key) else if (!selectedIds.contains(key)) selectedIds.add(key)
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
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

        SectionTitle("Schedule")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { scheduledAt = 0 }) {
                Icon(Icons.Filled.Bolt, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Now")
            }
            OutlinedButton(
                onClick = { scheduledAt = System.currentTimeMillis() + 60 * 60 * 1000 },
            ) {
                Icon(Icons.Filled.Schedule, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("In 1 hour")
            }
            OutlinedButton(onClick = { showDatePicker = true }) {
                Text("Pick time")
            }
        }
        if (scheduledAt > 0) {
            Text(
                "Scheduled for ${Formatting.dateTime(scheduledAt)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Wi-Fi only", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Use the setting default when unchanged.",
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
                Text("Charging only", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Wait until the device is charging.",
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
                    scheduledAt > 0 -> "Schedule download"
                    metadata.isPlaylist -> "Download ${selectedEntries.size} items"
                    options.mode == DownloadMode.AUDIO -> "Download audio"
                    options.mode == DownloadMode.SUBTITLES -> "Download subtitles"
                    options.mode == DownloadMode.CUSTOM -> "Run custom download"
                    else -> "Download"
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
                ) { Text("Next") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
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
            title = { Text("Choose time") },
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
                ) { Text("Schedule") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
        )
    }
}
