package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.core.settings.AppSettings

import androidx.compose.runtime.MutableState

import androidx.compose.foundation.layout.ColumnScope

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.FloatingActionSurface

internal enum class DownloadTab {
    QUEUE,
    HISTORY,
}

private const val SEARCH_ITEM_THRESHOLD = 8

internal class DownloadsActions(
    val pause: (String) -> Unit,
    val resume: (String) -> Unit,
    val cancel: (String) -> Unit,
    val retry: (String) -> Unit,
    val reorder: (String, Int) -> Unit,
    val pauseAll: () -> Unit,
    val resumeAll: () -> Unit,
    val cancelAll: () -> Unit,
    val clearHistory: () -> Unit,
    val remove: (String, Boolean) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    viewModel: CassandraViewModel,
    onOpenTask: (String) -> Unit,
) {
    val queueTasksRaw by viewModel.queueTasks.collectAsStateWithLifecycle()
    val historyTasksRaw by viewModel.historyTasks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedTabState = rememberSaveable { mutableStateOf(DownloadTab.QUEUE) }
    var selectedTab by selectedTabState
    val searchState = rememberSaveable { mutableStateOf("") }
    var search by searchState
    val searchExpandedState = rememberSaveable { mutableStateOf(false) }
    var searchExpanded by searchExpandedState
    val selectionModeState = rememberSaveable { mutableStateOf(false) }
    var selectionMode by selectionModeState
    val selectedIds = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { mutableStateListOf<String>().apply { addAll(it) } },
        ),
    ) { mutableStateListOf<String>() }
    val showClearHistoryState = rememberSaveable { mutableStateOf(false) }
    var showClearHistory by showClearHistoryState
    val showRemoveSelectedState = rememberSaveable { mutableStateOf(false) }
    var showRemoveSelected by showRemoveSelectedState
    val showCancelAllState = rememberSaveable { mutableStateOf(false) }
    var showCancelAll by showCancelAllState
    val searchFocusRequester = remember { FocusRequester() }
    val actions = remember(viewModel) {
        DownloadsActions(
            pause = viewModel::pause,
            resume = viewModel::resume,
            cancel = viewModel::cancel,
            retry = viewModel::retry,
            reorder = viewModel::reorder,
            pauseAll = viewModel::pauseAll,
            resumeAll = viewModel::resumeAll,
            cancelAll = viewModel::cancelAll,
            clearHistory = viewModel::clearHistory,
            remove = viewModel::remove,
        )
    }

    val queueTasks = remember(queueTasksRaw) {
        queueTasksRaw.sortedWith(taskComparator())
    }
    val historyTasks = remember(historyTasksRaw) {
        historyTasksRaw.sortedWith(taskComparator())
    }
    val tabTasks = when (selectedTab) {
        DownloadTab.QUEUE -> queueTasks
        DownloadTab.HISTORY -> historyTasks
    }
    val visibleTasks = remember(tabTasks, search) {
        tabTasks.filter {
            search.isBlank() ||
                it.title.contains(search, ignoreCase = true) ||
                it.url.contains(search, ignoreCase = true) ||
                it.extractor.contains(search, ignoreCase = true)
        }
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
    LaunchedEffect(queueTasksRaw, historyTasksRaw) {
        val taskIds = (queueTasksRaw + historyTasksRaw).mapTo(mutableSetOf()) { it.id }
        if (selectedIds.any { it !in taskIds }) {
            selectedIds.retainAll(taskIds)
        }
    }

    Scaffold(
        topBar = {
            DownloadsTopBar(
                searchExpandedState = searchExpandedState,
                selectionModeState = selectionModeState,
                tabTasks = tabTasks,
                showSearch = showSearch,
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
            DownloadsSelectionSection(
                selectionMode = selectionMode,
                selectedTab = selectedTab,
                selectedIds = selectedIds,
                visibleTasks = visibleTasks,
                showClearHistoryState = showClearHistoryState,
                showRemoveSelectedState = showRemoveSelectedState,
                showCancelAllState = showCancelAllState,
                onExitSelection = ::exitSelection,
                actions = actions,
            )

            DownloadsTabsAndSearch(
                selectedTabState = selectedTabState,
                searchState = searchState,
                searchExpandedState = searchExpandedState,
                searchFocusRequester = searchFocusRequester,
                showSearch = showSearch,
                onExitSelection = ::exitSelection,
            )

            DownloadsTaskGrid(
                settings = settings,
                selectedTab = selectedTab,
                search = search,
                selectionModeState = selectionModeState,
                selectedIds = selectedIds,
                visibleTasks = visibleTasks,
                layout = layout,
                actions = actions,
                onOpenTask = onOpenTask,
            )
        }
    }
    }
    }

    DownloadsDialogs(
        selectedIds = selectedIds,
        showClearHistoryState = showClearHistoryState,
        showRemoveSelectedState = showRemoveSelectedState,
        showCancelAllState = showCancelAllState,
        onExitSelection = ::exitSelection,
        actions = actions,
    )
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

@Composable
internal fun DownloadsTopBar(
    searchExpandedState: MutableState<Boolean>,
    selectionModeState: MutableState<Boolean>,
    tabTasks: List<TaskSummary>,
    showSearch: Boolean,
) {
    var searchExpanded by searchExpandedState
    var selectionMode by selectionModeState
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
}

@Composable
internal fun DownloadsSelectionSection(
    selectionMode: Boolean,
    selectedTab: DownloadTab,
    selectedIds: MutableList<String>,
    visibleTasks: List<TaskSummary>,
    showClearHistoryState: MutableState<Boolean>,
    showRemoveSelectedState: MutableState<Boolean>,
    showCancelAllState: MutableState<Boolean>,
    onExitSelection: () -> Unit,
    actions: DownloadsActions,
) {
    var showClearHistory by showClearHistoryState
    var showRemoveSelected by showRemoveSelectedState
    var showCancelAll by showCancelAllState
    if (selectionMode) {
        SelectionBar(
            selectedCount = selectedIds.size,
            visibleCount = visibleTasks.size,
            isQueueTab = selectedTab == DownloadTab.QUEUE,
            singleSelectedId = selectedIds.singleOrNull(),
            onClose = onExitSelection,
            onSelectAll = {
                selectedIds.clear()
                selectedIds.addAll(visibleTasks.map { it.id })
            },
            onClearSelection = { selectedIds.clear() },
            onPause = {
                selectedIds.toList().forEach(actions.pause)
                onExitSelection()
            },
            onResume = {
                selectedIds.toList().forEach(actions.resume)
                onExitSelection()
            },
            onCancel = {
                selectedIds.toList().forEach(actions.cancel)
                onExitSelection()
            },
            onRetry = {
                selectedIds.toList().forEach(actions.retry)
                onExitSelection()
            },
            onRemove = { showRemoveSelected = true },
            onMove = { taskId, direction -> actions.reorder(taskId, direction) },
            onPauseAll = {
                actions.pauseAll()
                onExitSelection()
            },
            onResumeAll = {
                actions.resumeAll()
                onExitSelection()
            },
            onCancelAll = { showCancelAll = true },
            onClearHistory = { showClearHistory = true },
        )
    }
}

@Composable
internal fun DownloadsTabsAndSearch(
    selectedTabState: MutableState<DownloadTab>,
    searchState: MutableState<String>,
    searchExpandedState: MutableState<Boolean>,
    searchFocusRequester: FocusRequester,
    showSearch: Boolean,
    onExitSelection: () -> Unit,
) {
    var selectedTab by selectedTabState
    var search by searchState
    var searchExpanded by searchExpandedState
    Spacer(Modifier.height(12.dp))
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        DownloadTab.entries.forEachIndexed { index, tab ->
            SegmentedButton(
                selected = selectedTab == tab,
                onClick = {
                    if (selectedTab != tab) {
                        selectedTab = tab
                        onExitSelection()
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
}

@Composable
internal fun ColumnScope.DownloadsTaskGrid(
    settings: AppSettings,
    selectedTab: DownloadTab,
    search: String,
    selectionModeState: MutableState<Boolean>,
    selectedIds: MutableList<String>,
    visibleTasks: List<TaskSummary>,
    layout: AdaptiveLayout,
    actions: DownloadsActions,
    onOpenTask: (String) -> Unit,
) {
    var selectionMode by selectionModeState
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
                    onPause = { actions.pause(task.id) },
                    onResume = { actions.resume(task.id) },
                    onRetry = { actions.retry(task.id) },
                )
            }
        }
    }
}

@Composable
internal fun DownloadsDialogs(
    selectedIds: MutableList<String>,
    showClearHistoryState: MutableState<Boolean>,
    showRemoveSelectedState: MutableState<Boolean>,
    showCancelAllState: MutableState<Boolean>,
    onExitSelection: () -> Unit,
    actions: DownloadsActions,
) {
    var showClearHistory by showClearHistoryState
    var showRemoveSelected by showRemoveSelectedState
    var showCancelAll by showCancelAllState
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
                        actions.cancelAll()
                        showCancelAll = false
                        onExitSelection()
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
                        selectedIds.toList().forEach { actions.remove(it, false) }
                        onExitSelection()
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
                        actions.clearHistory()
                        showClearHistory = false
                        onExitSelection()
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
