package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.FloatingActionSurface

private enum class DownloadTab {
    QUEUE,
    HISTORY,
}

private const val SEARCH_ITEM_THRESHOLD = 8

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    viewModel: CassandraViewModel,
    onOpenTask: (String) -> Unit,
) {
    val tasks by viewModel.tasks.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(DownloadTab.QUEUE) }
    var search by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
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
    val searchFocusRequester = remember { FocusRequester() }

    val queueTasks = tasks
        .filter {
            it.status in setOf(
                "QUEUED",
                "RUNNING",
                "PROBING",
                "SCHEDULED",
                "PAUSED",
                "INTERRUPTED",
                "CANCELING",
            )
        }
        .sortedWith(taskComparator())
    val historyTasks = tasks
        .filter { it.status in setOf("COMPLETED", "FAILED", "CANCELED") && !it.incognito }
        .sortedWith(taskComparator())
    val tabTasks = when (selectedTab) {
        DownloadTab.QUEUE -> queueTasks
        DownloadTab.HISTORY -> historyTasks
    }
    val visibleTasks = tabTasks.filter {
        search.isBlank() ||
            it.title.contains(search, ignoreCase = true) ||
            it.url.contains(search, ignoreCase = true) ||
            it.extractor.contains(search, ignoreCase = true)
    }
    val showSearch = tabTasks.size >= SEARCH_ITEM_THRESHOLD || search.isNotBlank()

    fun exitSelection() {
        selectionMode = false
        selectedIds.clear()
    }

    LaunchedEffect(showSearch) {
        if (!showSearch) searchExpanded = false
    }
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(tasks) {
        val taskIds = tasks.mapTo(mutableSetOf()) { it.id }
        if (selectedIds.any { it !in taskIds }) {
            selectedIds.retainAll(taskIds)
        }
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.nav_downloads),
                actions = {
                    if (!selectionMode && showSearch) {
                        IconButton(onClick = { searchExpanded = !searchExpanded }) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = stringResource(R.string.downloads_search),
                            )
                        }
                    }
                    if (!selectionMode && tabTasks.isNotEmpty()) {
                        IconButton(onClick = { selectionMode = true }) {
                            Icon(
                                Icons.Filled.Checklist,
                                contentDescription = stringResource(
                                    R.string.downloads_select_tasks,
                                ),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
    AdaptivePage { layout ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = layout.pagePadding,
                    end = layout.pagePadding,
                    top = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
                ),
        ) {
            if (selectionMode) {
                SelectionBar(
                    selectedCount = selectedIds.size,
                    visibleCount = visibleTasks.size,
                    isQueueTab = selectedTab == DownloadTab.QUEUE,
                    singleSelectedId = selectedIds.singleOrNull(),
                    onClose = ::exitSelection,
                    onSelectAll = {
                        selectedIds.clear()
                        selectedIds.addAll(visibleTasks.map { it.id })
                    },
                    onClearSelection = { selectedIds.clear() },
                    onPause = {
                        selectedIds.toList().forEach(viewModel::pause)
                        exitSelection()
                    },
                    onResume = {
                        selectedIds.toList().forEach(viewModel::resume)
                        exitSelection()
                    },
                    onCancel = {
                        selectedIds.toList().forEach(viewModel::cancel)
                        exitSelection()
                    },
                    onRetry = {
                        selectedIds.toList().forEach(viewModel::retry)
                        exitSelection()
                    },
                    onRemove = { showRemoveSelected = true },
                    onMove = { taskId, direction -> viewModel.reorder(taskId, direction) },
                    onPauseAll = {
                        viewModel.pauseAll()
                        exitSelection()
                    },
                    onResumeAll = {
                        viewModel.resumeAll()
                        exitSelection()
                    },
                    onCancelAll = { showCancelAll = true },
                    onClearHistory = { showClearHistory = true },
                )
            }

            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                DownloadTab.entries.forEachIndexed { index, tab ->
                    SegmentedButton(
                        selected = selectedTab == tab,
                        onClick = {
                            if (selectedTab != tab) {
                                selectedTab = tab
                                exitSelection()
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = DownloadTab.entries.size,
                        ),
                        icon = {},
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            activeBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                            inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            inactiveBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                when (tab) {
                                    DownloadTab.QUEUE -> R.string.downloads_tab_queue
                                    DownloadTab.HISTORY -> R.string.downloads_tab_history
                                },
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (searchExpanded && showSearch) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                        placeholder = { Text(stringResource(R.string.downloads_search)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    search = ""
                                    searchExpanded = false
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(
                                        R.string.downloads_clear_search,
                                    ),
                                )
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    )
                }
            }

            if (visibleTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = stringResource(
                            when {
                                search.isNotBlank() -> R.string.downloads_no_results
                                selectedTab == DownloadTab.QUEUE ->
                                    R.string.downloads_empty_queue_title
                                else -> R.string.downloads_empty_history_title
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 32.dp, start = 16.dp, end = 16.dp),
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(
                        minSize = if (layout.isExpanded) 340.dp else 320.dp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleTasks, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            selectionMode = selectionMode,
                            selected = selectedIds.contains(task.id),
                            onSelectionChange = { selected ->
                                if (selected) {
                                    if (!selectedIds.contains(task.id)) selectedIds.add(task.id)
                                } else {
                                    selectedIds.remove(task.id)
                                }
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
        }
    }
    }
    }

    if (showCancelAll) {
        AlertDialog(
            onDismissRequest = { showCancelAll = false },
            title = { Text(stringResource(R.string.ui_cancel_all_active_downloads)) },
            text = {
                Text(
                    stringResource(R.string.ui_this_affects_the_whole_queue_not_only_visible_it),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.cancelAll()
                        showCancelAll = false
                        exitSelection()
                    },
                ) { Text(stringResource(R.string.ui_cancel_all)) }
            },
            dismissButton = {
                TextButton(onClick = { showCancelAll = false }) {
                    Text(stringResource(R.string.ui_keep_downloads))
                }
            },
        )
    }

    if (showRemoveSelected) {
        AlertDialog(
            onDismissRequest = { showRemoveSelected = false },
            title = { Text(stringResource(R.string.audit_remove_downloads, selectedIds.size)) },
            text = {
                Text(
                    stringResource(R.string.ui_items_will_be_removed_from_cassandra_downloaded),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        selectedIds.toList().forEach { viewModel.remove(it, deleteFile = false) }
                        exitSelection()
                        showRemoveSelected = false
                    },
                ) { Text(stringResource(R.string.ui_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveSelected = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            title = { Text(stringResource(R.string.ui_clear_download_history_2)) },
            text = { Text(stringResource(R.string.ui_downloaded_files_will_not_be_deleted)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        showClearHistory = false
                        exitSelection()
                    },
                ) { Text(stringResource(R.string.downloads_clear_history)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SelectionBar(
    selectedCount: Int,
    visibleCount: Int,
    isQueueTab: Boolean,
    singleSelectedId: String?,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onMove: (String, Int) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit,
    onClearHistory: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    FloatingActionSurface(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.ui_exit_selection_mode),
            )
        }
        Text(
            text = stringResource(R.string.downloads_selected_count, selectedCount),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onPause, enabled = selectedCount > 0) {
            Icon(
                Icons.Filled.Pause,
                contentDescription = stringResource(R.string.ui_pause_selected),
            )
        }
        IconButton(onClick = onResume, enabled = selectedCount > 0) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.ui_resume_selected),
            )
        }
        IconButton(onClick = onCancel, enabled = selectedCount > 0) {
            Icon(
                Icons.Filled.Cancel,
                contentDescription = stringResource(R.string.ui_cancel_selected),
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.ui_more_bulk_actions),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.select_all)) },
                    enabled = visibleCount > 0,
                    onClick = {
                        menuExpanded = false
                        onSelectAll()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.downloads_clear_selection)) },
                    enabled = selectedCount > 0,
                    onClick = {
                        menuExpanded = false
                        onClearSelection()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_retry_selected)) },
                    enabled = selectedCount > 0,
                    onClick = {
                        menuExpanded = false
                        onRetry()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_remove_selected)) },
                    enabled = selectedCount > 0,
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
                if (isQueueTab) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_move_up)) },
                        enabled = singleSelectedId != null,
                        onClick = {
                            menuExpanded = false
                            singleSelectedId?.let { onMove(it, -1) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_move_down)) },
                        enabled = singleSelectedId != null,
                        onClick = {
                            menuExpanded = false
                            singleSelectedId?.let { onMove(it, 1) }
                        },
                    )
                }
                if (isQueueTab) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.downloads_pause_all)) },
                        onClick = {
                            menuExpanded = false
                            onPauseAll()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.downloads_resume_all)) },
                        onClick = {
                            menuExpanded = false
                            onResumeAll()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_cancel_all)) },
                        onClick = {
                            menuExpanded = false
                            onCancelAll()
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.downloads_clear_history)) },
                        onClick = {
                            menuExpanded = false
                            onClearHistory()
                        },
                    )
                }
            }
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
    val statusLabel = downloadStatusLabel(task.status)
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (selectionMode) onSelectionChange(!selected) else onOpen()
                },
                onLongClick = onLongPress,
            ),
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
                        text = if (task.incognito) {
                            stringResource(R.string.detail_untitled)
                        } else {
                            task.title.ifBlank { task.url }
                        },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildList {
                            add(statusLabel)
                            if (task.extractor.isNotBlank()) add(task.extractor)
                            if (task.outputSizeBytes > 0) {
                                add(Formatting.bytes(task.outputSizeBytes))
                            }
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
                if (!selectionMode) {
                    when (task.status) {
                        "RUNNING", "QUEUED", "PROBING" -> FilledTonalIconButton(
                            onClick = { viewModel.pause(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.Pause,
                                contentDescription = stringResource(R.string.ui_pause_download),
                            )
                        }
                        "PAUSED", "INTERRUPTED", "SCHEDULED" -> FilledTonalIconButton(
                            onClick = { viewModel.resume(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.ui_resume_download),
                            )
                        }
                        "FAILED", "CANCELED" -> FilledTonalIconButton(
                            onClick = { viewModel.retry(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.ui_retry_download),
                            )
                        }
                        "COMPLETED" -> if (task.outputUri.isNotBlank()) {
                            FilledTonalIconButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(
                                            Uri.parse(task.outputUri),
                                            task.outputMimeType.ifBlank { "*/*" },
                                        )
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.OpenInNew,
                                    contentDescription = stringResource(
                                        R.string.ui_open_downloaded_file,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (task.status in setOf("RUNNING", "PAUSED", "INTERRUPTED") ||
                (task.status in setOf("QUEUED", "PROBING") &&
                    (task.progressPercent > 0f || task.downloadedBytes > 0))
            ) {
                Spacer(Modifier.height(12.dp))
                val animatedProgress by animateFloatAsState(
                    targetValue = task.progressPercent.coerceIn(0f, 100f) / 100f,
                    animationSpec = tween(durationMillis = 250),
                    label = "downloadProgress",
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = if (task.status == "RUNNING") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildList {
                        add(Formatting.percent(task.progressPercent))
                        if (task.downloadedBytes > 0) {
                            add(
                                if (task.totalBytes > 0) {
                                    "${Formatting.bytes(task.downloadedBytes)} / " +
                                        Formatting.bytes(task.totalBytes)
                                } else {
                                    Formatting.bytes(task.downloadedBytes)
                                },
                            )
                        }
                        Formatting.speed(task.speedBytesPerSecond)
                            .takeIf { it.isNotBlank() }
                            ?.let(::add)
                        Formatting.eta(task.etaSeconds)
                            .takeIf { it.isNotBlank() }
                            ?.let(::add)
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (task.status == "RUNNING") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (task.errorMessage.isNotBlank() && task.status == "FAILED") {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun downloadStatusLabel(status: String): String {
    return stringResource(
        when (status) {
            "QUEUED" -> R.string.downloads_status_queued
            "RUNNING" -> R.string.downloads_status_running
            "PROBING" -> R.string.downloads_status_probing
            "SCHEDULED" -> R.string.downloads_status_scheduled
            "PAUSED" -> R.string.downloads_status_paused
            "INTERRUPTED" -> R.string.downloads_status_interrupted
            "CANCELING" -> R.string.downloads_status_canceling
            "COMPLETED" -> R.string.downloads_status_completed
            "FAILED" -> R.string.downloads_status_failed
            "CANCELED" -> R.string.downloads_status_canceled
            else -> return status.replace('_', ' ').lowercase()
                .replaceFirstChar { it.uppercase() }
        },
    )
}

private fun taskComparator(): Comparator<DownloadTaskEntity> {
    return compareBy<DownloadTaskEntity> { statusOrder(it.status) }
        .thenBy { it.sortOrder }
        .thenByDescending { it.updatedAtMillis }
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
