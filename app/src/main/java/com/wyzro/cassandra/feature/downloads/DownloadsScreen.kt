package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageHeader
import com.wyzro.cassandra.ui.StatusChip

private enum class DownloadTab {
    QUEUE,
    HISTORY,
    ALL,
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    viewModel: CassandraViewModel,
    onOpenTask: (String) -> Unit,
) {
    val tasks by viewModel.tasks.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(DownloadTab.QUEUE) }
    var search by rememberSaveable { mutableStateOf("") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    val selectedIds = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { mutableStateListOf<String>().apply { addAll(it) } },
        ),
    ) { mutableStateListOf<String>() }
    var showClearHistory by remember { mutableStateOf(false) }
    var showRemoveSelected by remember { mutableStateOf(false) }
    var showCancelAll by remember { mutableStateOf(false) }
    var showDeleteDuplicates by remember { mutableStateOf(false) }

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

    AdaptivePage { layout ->
    Box(modifier = Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (layout.isExpanded) 340.dp else 320.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = layout.pagePadding,
            end = layout.pagePadding,
            top = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
            bottom = if (selectionMode) 112.dp else 24.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            PageHeader(
                title = "Downloads",
                subtitle = "${tasks.count { it.status == "RUNNING" }} active · ${tasks.count { it.status == "QUEUED" }} queued · ${tasks.count { it.status == "PAUSED" }} paused · ${tasks.count { it.status == "COMPLETED" }} completed",
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DownloadTab.entries.forEach { tab ->
                        val selected = selectedTab == tab
                        Surface(
                            modifier = Modifier.weight(1f).clickable { selectedTab = tab },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                tab.name.lowercase().replaceFirstChar { it.uppercase() },
                                modifier = Modifier.padding(vertical = 10.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.downloads_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (search.isNotBlank()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.downloads_clear_search))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            val duplicateGroups = LibraryInsights.duplicateGroups(tasks)
            val downloaded = LibraryInsights.downloadedBytes(tasks)
            val queueEstimate = LibraryInsights.queuedEstimateBytes(tasks)
            val reclaimable = duplicateGroups.sumOf { it.reclaimableBytes }
            val retention = LibraryInsights.retentionCandidates(
                tasks,
                settings.retentionDays,
                System.currentTimeMillis(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.storage_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageStat(
                        label = stringResource(R.string.storage_downloaded),
                        value = if (downloaded == 0L) "0 B" else Formatting.bytes(downloaded),
                        modifier = Modifier.weight(1f),
                    )
                    StorageStat(
                        label = stringResource(R.string.storage_queue_estimate),
                        value = if (queueEstimate == 0L) "0 B" else Formatting.bytes(queueEstimate),
                        modifier = Modifier.weight(1f),
                    )
                    StorageStat(
                        label = stringResource(R.string.storage_reclaim),
                        value = if (reclaimable == 0L) "0 B" else Formatting.bytes(reclaimable),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (settings.storageBudgetGb > 0) {
                    val budgetBytes = settings.storageBudgetGb * 1024L * 1024L * 1024L
                    Text(
                        stringResource(
                            R.string.storage_budget_value,
                            Formatting.bytes(downloaded),
                            Formatting.bytes(budgetBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(
                        progress = {
                            (downloaded.toFloat() / budgetBytes.toFloat()).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (duplicateGroups.isNotEmpty()) {
                    Text(
                        stringResource(R.string.duplicates_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(
                            R.string.duplicates_body,
                            duplicateGroups.size,
                            Formatting.bytes(reclaimable),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    duplicateGroups.take(5).forEach { group ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    group.keep.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${group.tasks.size} copies · ${Formatting.bytes(group.reclaimableBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                duplicateGroups.forEach { group ->
                                    group.removable.forEach {
                                        viewModel.remove(it.id, deleteFile = false)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Text(stringResource(R.string.duplicates_keep_best), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showDeleteDuplicates = true },
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            tasks
                                .filter { it.status in setOf("FAILED", "CANCELED") }
                                .forEach { viewModel.remove(it.id, deleteFile = false) }
                        },
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Text(stringResource(R.string.storage_cleanup_failed), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            retention.forEach { viewModel.remove(it.id, deleteFile = false) }
                        },
                        enabled = retention.isNotEmpty(),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Text(
                            stringResource(R.string.storage_apply_retention) +
                                if (retention.isNotEmpty()) " (${retention.size})" else "",
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (!selectionMode) item(span = { GridItemSpan(maxLineSpan) }) {
            BulkToolbar(
                selectionMode = selectionMode,
                selectedCount = selectedIds.size,
                visibleCount = visibleTasks.size,
                onToggleSelection = {
                    selectionMode = !selectionMode
                    if (!selectionMode) selectedIds.clear()
                },
                onSelectAll = {
                    selectionMode = true
                    selectedIds.clear()
                    selectedIds.addAll(visibleTasks.map { it.id })
                },
                onClearSelection = { selectedIds.clear() },
                onPauseAll = viewModel::pauseAll,
                onResumeAll = viewModel::resumeAll,
                onCancelAll = { showCancelAll = true },
            )
        }
        if (selectedTab == DownloadTab.HISTORY && visibleTasks.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(
                    onClick = { showClearHistory = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.downloads_clear_history))
                }
            }
        }

        if (visibleTasks.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    icon = Icons.Filled.Download,
                    title = when (selectedTab) {
                        DownloadTab.QUEUE -> stringResource(R.string.downloads_empty_queue_title)
                        DownloadTab.HISTORY -> stringResource(R.string.downloads_empty_history_title)
                        DownloadTab.ALL -> stringResource(R.string.downloads_empty_all_title)
                    },
                    message = stringResource(R.string.downloads_empty_body),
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
                    onLongPress = {
                        selectionMode = true
                        if (!selectedIds.contains(task.id)) selectedIds.add(task.id)
                    },
                    layout = layout,
                    compact = settings.compactCards,
                    showThumbnail = settings.showThumbnails,
                    viewModel = viewModel,
                )
            }
        }
    }

    if (selectionMode) {
        BulkSelectionBar(
            selectedCount = selectedIds.size,
            visibleCount = visibleTasks.size,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = layout.pagePadding, vertical = 14.dp),
            onSelectAll = {
                selectedIds.clear()
                selectedIds.addAll(visibleTasks.map { it.id })
            },
            onPause = {
                selectedIds.toList().forEach(viewModel::pause)
                selectedIds.clear()
            },
            onResume = {
                selectedIds.toList().forEach(viewModel::resume)
                selectedIds.clear()
            },
            onRetry = {
                selectedIds.toList().forEach(viewModel::retry)
                selectedIds.clear()
            },
            onCancel = {
                selectedIds.toList().forEach(viewModel::cancel)
                selectedIds.clear()
            },
            onRemove = { showRemoveSelected = true },
            onClose = {
                selectionMode = false
                selectedIds.clear()
            },
        )
    }
    }
    }

    if (showDeleteDuplicates) {
        AlertDialog(
            onDismissRequest = { showDeleteDuplicates = false },
            title = { Text(stringResource(R.string.duplicates_confirm_title)) },
            text = { Text(stringResource(R.string.duplicates_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        LibraryInsights.duplicateGroups(tasks).forEach { group ->
                            group.removable.forEach {
                                viewModel.remove(it.id, deleteFile = true)
                            }
                        }
                        showDeleteDuplicates = false
                    },
                ) { Text(stringResource(R.string.duplicates_delete_others)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDuplicates = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showCancelAll) {
        AlertDialog(
            onDismissRequest = { showCancelAll = false },
            title = { Text("Cancel all active downloads?") },
            text = { Text("This affects the whole queue, not only visible items. Partial files are kept for resume where possible.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.cancelAll()
                        showCancelAll = false
                    },
                ) { Text("Cancel all") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelAll = false }) { Text("Keep downloads") }
            },
        )
    }

    if (showRemoveSelected) {
        AlertDialog(
            onDismissRequest = { showRemoveSelected = false },
            title = { Text("Remove ${selectedIds.size} downloads?") },
            text = { Text("Items will be removed from Cassandra. Downloaded files will stay on the device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        selectedIds.toList().forEach { viewModel.remove(it, deleteFile = false) }
                        selectedIds.clear()
                        selectionMode = false
                        showRemoveSelected = false
                    },
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveSelected = false }) { Text("Cancel") }
            },
        )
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
private fun StorageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun BulkToolbar(
    selectionMode: Boolean,
    selectedCount: Int,
    visibleCount: Int,
    onToggleSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.bulk_actions),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (selectionMode) stringResource(R.string.bulk_selected_of, selectedCount, visibleCount) else stringResource(R.string.bulk_visible, visibleCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.bulk_selection),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onToggleSelection,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (selectionMode) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.background
                    },
                    contentColor = if (selectionMode) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                ),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (selectionMode) stringResource(R.string.bulk_selecting) else stringResource(R.string.bulk_select),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            OutlinedButton(
                onClick = onSelectAll,
                enabled = visibleCount > 0,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.select_all), maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                    onClick = onClearSelection,
                    enabled = selectedCount > 0,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.bulk_clear_selection), maxLines = 1, softWrap = false)
            }
        }
        Text(
            stringResource(R.string.bulk_queue),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onPauseAll,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.bulk_pause), maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onResumeAll,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.bulk_resume), maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onCancelAll,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.cancel), maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun BulkSelectionBar(
    selectedCount: Int,
    visibleCount: Int,
    modifier: Modifier = Modifier,
    onSelectAll: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.widthIn(max = 760.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "$selectedCount selected",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    "$visibleCount visible",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.75f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            IconButton(onClick = onSelectAll, enabled = visibleCount > 0) {
                Icon(Icons.Filled.DoneAll, contentDescription = "Select all visible")
            }
            IconButton(onClick = onPause, enabled = selectedCount > 0) {
                Icon(Icons.Filled.Pause, contentDescription = "Pause selected")
            }
            IconButton(onClick = onResume, enabled = selectedCount > 0) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Resume selected")
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More bulk actions")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Retry selected") },
                        enabled = selectedCount > 0,
                        onClick = { menuExpanded = false; onRetry() },
                    )
                    DropdownMenuItem(
                        text = { Text("Cancel selected") },
                        enabled = selectedCount > 0,
                        onClick = { menuExpanded = false; onCancel() },
                    )
                    DropdownMenuItem(
                        text = { Text("Remove selected") },
                        enabled = selectedCount > 0,
                        onClick = { menuExpanded = false; onRemove() },
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Exit selection mode")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskCard(
    task: DownloadTaskEntity,
    selectionMode: Boolean,
    selected: Boolean,
    onSelectionChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    layout: AdaptiveLayout,
    compact: Boolean,
    showThumbnail: Boolean,
    viewModel: CassandraViewModel,
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (selectionMode) onSelectionChange(!selected) else onOpen()
                },
                onLongClick = onLongPress,
            ),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        tonalElevation = if (selected) 2.dp else 0.dp,
    ) {
        Column(modifier = Modifier.padding(if (compact) 12.dp else 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = onSelectionChange)
                }
                if (showThumbnail) {
                    MediaThumbnail(
                        url = task.thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier.size(
                            width = when {
                                layout.width < 360.dp -> 72.dp
                                compact -> 76.dp
                                else -> 88.dp
                            },
                            height = when {
                                layout.width < 360.dp -> 44.dp
                                compact -> 46.dp
                                else -> 52.dp
                            },
                        ),
                    )
                    Spacer(Modifier.width(12.dp))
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
                            if (task.extractor.isNotBlank()) add(task.extractor)
                            else add(task.status.lowercase().replaceFirstChar { it.uppercase() })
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
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { task.progressPercent.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        buildList {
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
                            Formatting.speed(task.speedBytesPerSecond).takeIf { it.isNotBlank() }?.let(::add)
                            Formatting.eta(task.etaSeconds).takeIf { it.isNotBlank() }?.let(::add)
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    task.status.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                when (task.status) {
                    "RUNNING", "QUEUED", "PROBING" -> {
                        FilledTonalIconButton(onClick = { viewModel.pause(task.id) }, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                            Icon(Icons.Filled.Pause, contentDescription = "Pause download")
                        }
                        IconButton(onClick = { viewModel.cancel(task.id) }) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel download")
                        }
                    }
                    "PAUSED", "INTERRUPTED", "SCHEDULED" -> {
                        FilledTonalIconButton(onClick = { viewModel.resume(task.id) }, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Resume download")
                        }
                        IconButton(onClick = { viewModel.cancel(task.id) }) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel download")
                        }
                    }
                    "FAILED", "CANCELED" -> {
                        FilledTonalIconButton(onClick = { viewModel.retry(task.id) }, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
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
                        FilledTonalIconButton(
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
                        FilledTonalIconButton(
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
