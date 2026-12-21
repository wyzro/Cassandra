package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.StatusChip

private enum class DownloadTab {
    QUEUE,
    HISTORY,
    ALL,
}

@Composable
fun DownloadsScreen(
    viewModel: CassandraViewModel,
    onOpenTask: (String) -> Unit,
) {
    val tasks by viewModel.tasks.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var selectedTab by remember { mutableStateOf(DownloadTab.QUEUE) }
    var search by remember { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    var showClearHistory by remember { mutableStateOf(false) }

    val visibleTasks = tasks
        .filter { task ->
            when (selectedTab) {
                DownloadTab.QUEUE -> task.status in setOf(
                    "QUEUED",
                    "RUNNING",
                    "PROBING",
                    "SCHEDULED",
                    "PAUSED",
                    "INTERRUPTED",
                    "CANCELING",
                )
                DownloadTab.HISTORY -> task.status in setOf("COMPLETED", "FAILED", "CANCELED") && !task.incognito
                DownloadTab.ALL -> true
            }
        }
        .filter {
            search.isBlank() ||
                it.title.contains(search, ignoreCase = true) ||
                it.url.contains(search, ignoreCase = true) ||
                it.extractor.contains(search, ignoreCase = true)
        }
        .sortedWith(
            compareBy<DownloadTaskEntity> { statusOrder(it.status) }
                .thenBy { it.sortOrder }
                .thenByDescending { it.updatedAtMillis },
        )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text("Downloads", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${tasks.count { it.status == "RUNNING" }} active · ${tasks.count { it.status == "QUEUED" }} queued · ${tasks.count { it.status == "COMPLETED" }} completed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                DownloadTab.entries.forEach { tab ->
                    Tab(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        text = { Text(tab.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search downloads") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectionMode,
                    onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds.clear()
                    },
                    label = {
                        Text(
                            if (selectionMode) "${selectedIds.size} selected" else "Select",
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
                OutlinedButton(
                    onClick = viewModel::pauseAll,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("Pause", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = viewModel::resumeAll,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("Resume", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = viewModel::cancelAll,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        }
        if (selectionMode && selectedIds.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            selectedIds.forEach(viewModel::pause)
                            selectedIds.clear()
                        },
                    ) { Text("Pause selected") }
                    OutlinedButton(
                        onClick = {
                            selectedIds.forEach(viewModel::resume)
                            selectedIds.clear()
                        },
                    ) { Text("Resume selected") }
                    OutlinedButton(
                        onClick = {
                            selectedIds.forEach { viewModel.remove(it, deleteFile = false) }
                            selectedIds.clear()
                        },
                    ) { Text("Remove selected") }
                }
            }
        }
        if (selectedTab == DownloadTab.HISTORY && visibleTasks.isNotEmpty()) {
            item {
                OutlinedButton(
                    onClick = { showClearHistory = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Clear history")
                }
            }
        }

        if (visibleTasks.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Filled.Download,
                    title = when (selectedTab) {
                        DownloadTab.QUEUE -> "Queue is empty"
                        DownloadTab.HISTORY -> "No history yet"
                        DownloadTab.ALL -> "No downloads yet"
                    },
                    message = "Paste or share a link from Home to start a download.",
                )
            }
        } else {
            items(visibleTasks, key = { it.id }) { task ->
                TaskCard(
                    task = task,
                    selectionMode = selectionMode,
                    selected = selectedIds.contains(task.id),
                    onSelectionChange = { selected ->
                        if (selected) selectedIds.add(task.id) else selectedIds.remove(task.id)
                    },
                    onOpen = { onOpenTask(task.id) },
                    compact = settings.compactCards,
                    showThumbnail = settings.showThumbnails,
                    viewModel = viewModel,
                )
            }
        }
    }

    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            title = { Text("Clear download history?") },
            text = { Text("Downloaded files will not be deleted.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        showClearHistory = false
                    },
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun TaskCard(
    task: DownloadTaskEntity,
    selectionMode: Boolean,
    selected: Boolean,
    onSelectionChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    compact: Boolean,
    showThumbnail: Boolean,
    viewModel: CassandraViewModel,
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Card(
        onClick = {
            if (selectionMode) onSelectionChange(!selected) else onOpen()
        },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(if (compact) 12.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = onSelectionChange)
                }
                if (showThumbnail) {
                    MediaThumbnail(
                        url = task.thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier.size(
                            width = if (compact) 68.dp else 96.dp,
                            height = if (compact) 42.dp else 58.dp,
                        ),
                    )
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        task.title.ifBlank { task.url },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildList {
                            add(task.status.lowercase().replaceFirstChar { it.uppercase() })
                            if (task.extractor.isNotBlank()) add(task.extractor)
                            if (task.outputSizeBytes > 0) add(Formatting.bytes(task.outputSizeBytes))
                            if (task.scheduledAtMillis > System.currentTimeMillis()) {
                                add(Formatting.dateTime(task.scheduledAtMillis))
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BoxMenu(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    task = task,
                    viewModel = viewModel,
                    onDelete = { showDeleteDialog = true },
                )
            }

            if (task.status in setOf("RUNNING", "QUEUED", "PROBING", "PAUSED", "INTERRUPTED")) {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { task.progressPercent.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        buildList {
                            add(task.phase.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() })
                            add(Formatting.percent(task.progressPercent))
                            if (task.downloadedBytes > 0) {
                                add(
                                    if (task.totalBytes > 0) {
                                        "${Formatting.bytes(task.downloadedBytes)} / ${Formatting.bytes(task.totalBytes)}"
                                    } else {
                                        Formatting.bytes(task.downloadedBytes)
                                    },
                                )
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildList {
                            Formatting.speed(task.speedBytesPerSecond).takeIf { it.isNotBlank() }?.let(::add)
                            Formatting.eta(task.etaSeconds).takeIf { it.isNotBlank() }?.let(::add)
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            if (task.errorMessage.isNotBlank() && task.status == "FAILED") {
                Spacer(Modifier.height(10.dp))
                Text(
                    task.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(task.status.replace('_', ' '))
                Spacer(Modifier.weight(1f))
                when (task.status) {
                    "RUNNING", "QUEUED", "PROBING" -> {
                        IconButton(onClick = { viewModel.pause(task.id) }) {
                            Icon(Icons.Filled.Pause, contentDescription = "Pause download")
                        }
                        IconButton(onClick = { viewModel.cancel(task.id) }) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel download")
                        }
                    }
                    "PAUSED", "INTERRUPTED", "SCHEDULED" -> {
                        IconButton(onClick = { viewModel.resume(task.id) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Resume download")
                        }
                        IconButton(onClick = { viewModel.cancel(task.id) }) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel download")
                        }
                    }
                    "FAILED", "CANCELED" -> {
                        IconButton(onClick = { viewModel.retry(task.id) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Retry download")
                        }
                    }
                    "COMPLETED" -> {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (task.outputUri.isNotBlank()) {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(
                                            Uri.parse(task.outputUri),
                                            task.outputMimeType.ifBlank { "*/*" },
                                        )
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            },
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = "Open downloaded file")
                        }
                        IconButton(
                            onClick = {
                                if (task.outputUri.isNotBlank()) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = task.outputMimeType.ifBlank { "*/*" }
                                        putExtra(Intent.EXTRA_STREAM, Uri.parse(task.outputUri))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share file"))
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share downloaded file")
                        }
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Remove download?") },
            text = {
                Text("Remove this item from Cassandra, or delete the downloaded file as well.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.remove(task.id, deleteFile = true)
                        showDeleteDialog = false
                    },
                ) { Text("Delete file") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            viewModel.remove(task.id, deleteFile = false)
                            showDeleteDialog = false
                        },
                    ) { Text("Remove only") }
                }
            },
        )
    }
}

@Composable
private fun BoxMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    task: DownloadTaskEntity,
    viewModel: CassandraViewModel,
    onDelete: () -> Unit,
) {
    androidx.compose.foundation.layout.Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Download actions")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            DropdownMenuItem(
                text = { Text("Move up") },
                onClick = {
                    viewModel.reorder(task.id, -1)
                    onExpandedChange(false)
                },
            )
            DropdownMenuItem(
                text = { Text("Move down") },
                onClick = {
                    viewModel.reorder(task.id, 1)
                    onExpandedChange(false)
                },
            )
            DropdownMenuItem(
                text = { Text("Retry") },
                onClick = {
                    viewModel.retry(task.id)
                    onExpandedChange(false)
                },
            )
            DropdownMenuItem(
                text = { Text("Remove") },
                onClick = {
                    onExpandedChange(false)
                    onDelete()
                },
            )
        }
    }
}

private fun statusOrder(status: String): Int {
    return when (status) {
        "RUNNING", "PROBING" -> 0
        "QUEUED" -> 1
        "SCHEDULED" -> 2
        "PAUSED", "INTERRUPTED" -> 3
        "FAILED" -> 4
        "COMPLETED" -> 5
        "CANCELED" -> 6
        else -> 7
    }
}
