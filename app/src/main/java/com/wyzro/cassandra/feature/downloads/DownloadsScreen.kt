package com.wyzro.cassandra.feature.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.DownloadsRoute
import com.wyzro.cassandra.feature.TaskDetailRoute
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.extractorDisplayName
import com.wyzro.cassandra.ui.icons.filled.Checklist
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.DeleteSweep
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.FilterList
import com.wyzro.cassandra.ui.icons.filled.History
import com.wyzro.cassandra.ui.icons.filled.Pause

internal enum class DownloadTab { QUEUE, HISTORY }

private enum class DownloadsConfirm {
    DELETE_COMPLETED,
    CLEAR_FAILED,
    REMOVE_DUPLICATES,
    CLEAR_HISTORY,
    CANCEL_ALL,
    REMOVE_SELECTED,
}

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    viewModel: DownloadsRoute,
    onBack: () -> Unit = {},
    onOpenTask: (String) -> Unit,
    onOpenHome: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    // Expanded widths show the selected task beside the list when a
    // detail route is supplied; without one, opening a task always
    // navigates to the full detail page.
    detailViewModel: TaskDetailRoute? = null,
    onOpenCookieProfiles: () -> Unit = {},
) {
    var selectedTab by rememberSaveable { mutableStateOf(DownloadTab.QUEUE) }
    // Only the selected tab's list stays subscribed: the hidden
    // list would rerun its 1,000-row query on every progress tick
    // for rows nobody sees. The last list is retained across tab
    // switches, so switching back shows it immediately.
    val queueTasksFlow = remember(viewModel, selectedTab) {
        viewModel.queueTasksForTab(selectedTab == DownloadTab.QUEUE)
    }
    val queueTasks by queueTasksFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.queueTasksSnapshot(),
    )
    val taskListCounts by viewModel.taskListCounts.collectAsStateWithLifecycle()
    val historyTasksFlow = remember(viewModel, selectedTab) {
        viewModel.historyTasksForTab(selectedTab == DownloadTab.HISTORY)
    }
    val historyTasks by historyTasksFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.historyTasksSnapshot(),
    )
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // History aggregates are only shown on the history tab; the
    // queue tab collects an empty flow so the storage projection
    // behind them can unsubscribe while downloads progress.
    // The last history value is retained across tab switches.
    val historyDerivedFlow = remember(viewModel, selectedTab) {
        viewModel.historyDerivedForTab(selectedTab == DownloadTab.HISTORY)
    }
    val historyDerived by historyDerivedFlow.collectAsStateWithLifecycle(
        initialValue = DownloadsDerived(),
    )
    var search by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val selectionModeState = rememberSaveable { mutableStateOf(false) }
    var selectionMode by selectionModeState
    val selectedIds = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { mutableStateListOf<String>().apply { addAll(it) } },
        ),
    ) { mutableStateListOf<String>() }
    var statusFilterName by rememberSaveable {
        mutableStateOf(DownloadStatusFilter.ALL.name)
    }
    var typeFilterName by rememberSaveable {
        mutableStateOf(DownloadTypeFilter.ALL.name)
    }
    var sourceFilter by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(DownloadSort.NEWEST.name) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var detailTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmName by rememberSaveable { mutableStateOf<String?>(null) }
    val confirm = DownloadsConfirm.entries.firstOrNull { it.name == confirmName }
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
    val filter = DownloadsFilterState(
        status = DownloadStatusFilter.entries.firstOrNull { it.name == statusFilterName }
            ?: DownloadStatusFilter.ALL,
        type = DownloadTypeFilter.entries.firstOrNull { it.name == typeFilterName }
            ?: DownloadTypeFilter.ALL,
        source = sourceFilter,
        sort = DownloadSort.entries.firstOrNull { it.name == sortName }
            ?: DownloadSort.NEWEST,
    )
    val tabTasks = if (selectedTab == DownloadTab.QUEUE) queueTasks else historyTasks
    val visibleFlow = remember(viewModel, selectedTab, search, filter) {
        viewModel.visibleTasks(selectedTab == DownloadTab.QUEUE, search, filter)
    }
    // Keyed by tab: an unkeyed collector retains the previous
    // tab's rows until the new flow emits, flashing (and making
    // tappable) the wrong tab's tasks after a switch.
    val visibleTasks = key(selectedTab) {
        val collected by visibleFlow.collectAsStateWithLifecycle(
            initialValue = tabTasks,
        )
        collected
    }
    val onTaskLongPress = remember(selectedIds, selectionModeState) {
        { task: TaskSummary ->
            selectionModeState.value = true
            if (!selectedIds.contains(task.id)) {
                selectedIds.add(task.id)
            }
        }
    }
    val duplicateRemovable = historyDerived.duplicateRemovable

    fun exitSelection() {
        selectionMode = false
        selectedIds.clear()
    }

    com.wyzro.cassandra.ui.PredictiveBack(
        enabled = selectionMode || searchExpanded || detailTaskId != null,
    ) {
        when {
            selectionMode -> exitSelection()
            searchExpanded -> searchExpanded = false
            else -> detailTaskId = null
        }
    }

    fun clearFilters() {
        search = ""
        statusFilterName = DownloadStatusFilter.ALL.name
        typeFilterName = DownloadTypeFilter.ALL.name
        sourceFilter = ""
        sortName = DownloadSort.NEWEST.name
    }

    // Selection belongs to the selected tab (switching tabs clears
    // it), so only that tab's list prunes it. The detail pane
    // observes its task by id: a task that finishes and leaves the
    // queue list keeps its pane, and a removed task shows the
    // not-found state instead of stale details.
    LaunchedEffect(tabTasks, taskListCounts, selectedTab) {
        if (selectedIds.isEmpty()) return@LaunchedEffect
        // An empty list whose count says otherwise has not loaded
        // yet; pruning now would wipe a restored selection.
        val tabCount = if (selectedTab == DownloadTab.QUEUE) {
            taskListCounts.queue
        } else {
            taskListCounts.history
        }
        if (tabTasks.isEmpty() && tabCount > 0) return@LaunchedEffect
        val ids = tabTasks.mapTo(mutableSetOf()) { it.id }
        if (selectedIds.any { it !in ids }) selectedIds.retainAll(ids)
    }

    Scaffold(
        topBar = {
            DownloadsTopBar(
                onBack = onBack,
                selectedTab = selectedTab,
                selectionMode = selectionMode,
                hasTasks = tabTasks.isNotEmpty(),
                filterActive = filter.isActive,
                completedCount = taskListCounts.completed,
                failedCount = taskListCounts.failed,
                duplicateCount = duplicateRemovable.size,
                historyCount = taskListCounts.history,
                queueCount = taskListCounts.queue,
                onToggleSearch = { searchExpanded = !searchExpanded },
                onOpenFilter = { showFilterSheet = true },
                onSelect = { selectionMode = true },
                onPauseAll = actions.pauseAll,
                onResumeAll = actions.resumeAll,
                onConfirm = { confirmName = it.name },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            AdaptivePage(expandedMaxWidth = 1200.dp) { layout ->
                // Expanded widths keep the list and the selected
                // task's detail side by side; compact and medium
                // widths keep the single-page flow.
                val twoPane = layout.isExpanded && detailViewModel != null
                Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(
                            start = layout.pagePadding,
                            end = layout.pagePadding,
                            top = if (layout.isLandscape && layout.isCompact) {
                                12.dp
                            } else {
                                16.dp
                            },
                        ),
                ) {
                    if (selectionMode) {
                        val selectedTasks = tabTasks.filter { it.id in selectedIds }
                        val availability = com.wyzro.cassandra.core.util
                            .SelectionActions.availability(
                                selectedTasks.map { it.status },
                            )
                        SelectionBar(
                            selectedCount = selectedIds.size,
                            canPause = availability.canPause,
                            canResume = availability.canResume,
                            canCancel = availability.canCancel,
                            canRetry = availability.canRetry,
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
                                selectedTasks.filter {
                                    com.wyzro.cassandra.core.util.SelectionActions.canPause(it.status)
                                }.forEach { actions.pause(it.id) }
                                exitSelection()
                            },
                            onResume = {
                                selectedTasks.filter {
                                    com.wyzro.cassandra.core.util.SelectionActions.canResume(it.status)
                                }.forEach { actions.resume(it.id) }
                                exitSelection()
                            },
                            onCancel = {
                                selectedTasks.filter {
                                    com.wyzro.cassandra.core.util.SelectionActions.canCancel(it.status)
                                }.forEach { actions.cancel(it.id) }
                                exitSelection()
                            },
                            onRetry = {
                                selectedTasks.filter {
                                    com.wyzro.cassandra.core.util.SelectionActions.canRetry(it.status)
                                }.forEach { actions.retry(it.id) }
                                exitSelection()
                            },
                            onRemove = {
                                confirmName = DownloadsConfirm.REMOVE_SELECTED.name
                            },
                            onMove = { taskId, direction ->
                                actions.reorder(taskId, direction)
                            },
                            onPauseAll = {
                                actions.pauseAll()
                                exitSelection()
                            },
                            onResumeAll = {
                                actions.resumeAll()
                                exitSelection()
                            },
                            onCancelAll = {
                                confirmName = DownloadsConfirm.CANCEL_ALL.name
                            },
                            onClearHistory = {
                                confirmName = DownloadsConfirm.CLEAR_HISTORY.name
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    // One flat segmented bar for the two top-level views.
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DownloadTab.entries.forEachIndexed { index, tab ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = DownloadTab.entries.size,
                                ),
                                onClick = {
                                    if (selectedTab != tab) {
                                        selectedTab = tab
                                        detailTaskId = null
                                        exitSelection()
                                    }
                                },
                                selected = selectedTab == tab,
                                // Flat stock roles: selected accent
                                // container, unselected tonal surface,
                                // no border line.
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor =
                                        MaterialTheme.colorScheme.secondaryContainer,
                                    activeContentColor =
                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                    activeBorderColor =
                                        androidx.compose.ui.graphics.Color.Transparent,
                                    inactiveContainerColor =
                                        MaterialTheme.colorScheme.surfaceContainerHigh,
                                    inactiveContentColor =
                                        MaterialTheme.colorScheme.onSurface,
                                    inactiveBorderColor =
                                        androidx.compose.ui.graphics.Color.Transparent,
                                ),
                                icon = {},
                                label = {
                                    Text(
                                        stringResource(
                                            when (tab) {
                                                DownloadTab.QUEUE ->
                                                    R.string.downloads_tab_queue
                                                DownloadTab.HISTORY ->
                                                    R.string.downloads_tab_history
                                            },
                                        ) + when (tab) {
                                            DownloadTab.QUEUE ->
                                                taskListCounts.queue
                                            DownloadTab.HISTORY ->
                                                taskListCounts.history
                                        }.takeIf { it > 0 }
                                            ?.let { " · $it" }.orEmpty(),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }

                    if (searchExpanded) {
                        Spacer(Modifier.height(12.dp))
                        StockSearchField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            autoFocus = true,
                            placeholder = stringResource(R.string.downloads_search),
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                IconButton(onClick = {
                                    search = ""
                                    searchExpanded = false
                                }) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(
                                            R.string.downloads_clear_search,
                                        ),
                                    )
                                }
                            },
                        )
                    }

                    if (tabTasks.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        DownloadsSummaryStrip(
                            selectedTab = selectedTab,
                            visibleCount = visibleTasks.size,
                            totalCount = if (selectedTab == DownloadTab.QUEUE) {
                                taskListCounts.queue
                            } else {
                                taskListCounts.history
                            },
                            savedBytes = historyDerived.savedBytes,
                            duplicateCount = duplicateRemovable.size,
                            filterActive = filter.isActive || search.isNotBlank(),
                            onClearFilters = ::clearFilters,
                        )
                    }

                    DownloadsTaskGrid(
                        compactCards = settings.compactCards,
                        showThumbnails = settings.showThumbnails,
                        meteredAllowed = settings.meteredAllowed,
                        reduceMotion = com.wyzro.cassandra.ui
                            .rememberEffectiveReduceMotion(settings.reduceMotion),
                        selectedTab = selectedTab,
                        hasAnyTasks = tabTasks.isNotEmpty(),
                        selectionMode = selectionMode,
                        selectedIds = selectedIds,
                        visibleTasks = visibleTasks,
                        layout = layout,
                        actions = actions,
                        detailTaskId = if (twoPane) detailTaskId else null,
                        onOpenTask = { taskId ->
                            if (twoPane && !selectionMode) {
                                detailTaskId = taskId
                            } else {
                                onOpenTask(taskId)
                            }
                        },
                        onLongPress = onTaskLongPress,
                        onClearFilters = ::clearFilters,
                        onOpenHome = onOpenHome,
                        onOpenSearch = onOpenSearch,
                    )
                }
                if (twoPane) {
                    Box(
                        modifier = Modifier
                            .width(400.dp)
                            .fillMaxSize(),
                    ) {
                        val paneTaskId = detailTaskId
                        val paneViewModel = detailViewModel
                        if (paneTaskId == null || paneViewModel == null) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                EmptyState(
                                    icon = Icons.Filled.Download,
                                    title = stringResource(
                                        R.string.downloads_detail_placeholder,
                                    ),
                                    message = "",
                                )
                            }
                        } else {
                            TaskDetailScreen(
                                viewModel = paneViewModel,
                                taskId = paneTaskId,
                                onBack = { detailTaskId = null },
                                onOpenCookieProfiles = onOpenCookieProfiles,
                                embedded = true,
                            )
                        }
                    }
                }
                }
            }
        }
    }

    if (showFilterSheet) {
        DownloadsFilterSheet(
            filter = filter,
            sources = DownloadsFilter.sources(tabTasks),
            onFilterChange = { next ->
                statusFilterName = next.status.name
                typeFilterName = next.type.name
                sourceFilter = next.source
                sortName = next.sort.name
            },
            onReset = ::clearFilters,
            onDismiss = { showFilterSheet = false },
        )
    }

    DownloadsConfirmDialog(
        confirm = confirm,
        selectedCount = selectedIds.size,
        completedCount = taskListCounts.completed,
        failedCount = taskListCounts.failed,
        duplicateCount = duplicateRemovable.size,
        onDismiss = { confirmName = null },
        onConfirm = {
            when (confirm) {
                DownloadsConfirm.DELETE_COMPLETED ->
                    historyDerived.completedIds.forEach {
                        actions.remove(it, false)
                    }
                DownloadsConfirm.CLEAR_FAILED ->
                    historyDerived.failedIds.forEach {
                        actions.remove(it, false)
                    }
                DownloadsConfirm.REMOVE_DUPLICATES ->
                    duplicateRemovable.forEach { actions.remove(it.id, true) }
                DownloadsConfirm.CLEAR_HISTORY -> actions.clearHistory()
                DownloadsConfirm.CANCEL_ALL -> actions.cancelAll()
                DownloadsConfirm.REMOVE_SELECTED ->
                    selectedIds.toList().forEach { actions.remove(it, false) }
                null -> Unit
            }
            confirmName = null
            exitSelection()
        },
    )
}

@Composable
private fun DownloadsTopBar(
    onBack: () -> Unit,
    selectedTab: DownloadTab,
    selectionMode: Boolean,
    hasTasks: Boolean,
    filterActive: Boolean,
    completedCount: Int,
    failedCount: Int,
    duplicateCount: Int,
    historyCount: Int,
    queueCount: Int,
    onToggleSearch: () -> Unit,
    onOpenFilter: () -> Unit,
    onSelect: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onConfirm: (DownloadsConfirm) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    PageTopBar(
        title = stringResource(R.string.nav_downloads),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.ui_back),
                )
            }
        },
        actions = {
            if (!selectionMode) {
                IconButton(onClick = onToggleSearch) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = stringResource(R.string.downloads_search),
                    )
                }
                IconButton(onClick = onOpenFilter) {
                    BadgedBox(
                        badge = {
                            if (filterActive) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.FilterList,
                            contentDescription = stringResource(R.string.downloads_filter),
                        )
                    }
                }
                if (hasTasks) {
                    IconButton(onClick = onSelect) {
                        Icon(
                            Icons.Filled.Checklist,
                            contentDescription = stringResource(
                                R.string.downloads_select_tasks,
                            ),
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(
                                R.string.downloads_more_actions,
                            ),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        if (selectedTab == DownloadTab.QUEUE) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_pause_all)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Pause, contentDescription = null)
                                },
                                enabled = queueCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onPauseAll()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_resume_all)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                },
                                enabled = queueCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onResumeAll()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.ui_cancel_all)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Close, contentDescription = null)
                                },
                                enabled = queueCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onConfirm(DownloadsConfirm.CANCEL_ALL)
                                },
                            )
                        } else {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.downloads_delete_completed,
                                        ) + " ($completedCount)",
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                                },
                                enabled = completedCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onConfirm(DownloadsConfirm.DELETE_COMPLETED)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.downloads_remove_duplicates,
                                        ) + " ($duplicateCount)",
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null)
                                },
                                enabled = duplicateCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onConfirm(DownloadsConfirm.REMOVE_DUPLICATES)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.downloads_clear_failed,
                                        ) + " ($failedCount)",
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                                },
                                enabled = failedCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onConfirm(DownloadsConfirm.CLEAR_FAILED)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_clear_history)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Delete, contentDescription = null)
                                },
                                enabled = historyCount > 0,
                                onClick = {
                                    menuExpanded = false
                                    onConfirm(DownloadsConfirm.CLEAR_HISTORY)
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun DownloadsSummaryStrip(
    selectedTab: DownloadTab,
    visibleCount: Int,
    totalCount: Int,
    savedBytes: Long,
    duplicateCount: Int,
    filterActive: Boolean,
    onClearFilters: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (selectedTab == DownloadTab.HISTORY) {
                    pluralStringResource(
                        R.plurals.downloads_storage_summary,
                        totalCount,
                        totalCount,
                        Formatting.bytes(savedBytes),
                    )
                } else {
                    stringResource(
                        R.string.downloads_queue_summary,
                        visibleCount,
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (duplicateCount > 0 && selectedTab == DownloadTab.HISTORY) {
                Text(
                    stringResource(R.string.downloads_remove_duplicates) +
                        " · $duplicateCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (filterActive) {
            TextButton(onClick = onClearFilters) {
                Text(stringResource(R.string.downloads_clear_filters))
            }
        }
    }
}

/**
 * Minimum card width for the downloads grid. Medium widths cap the
 * content column at 640 dp, so after page padding the grid is at
 * most 592 dp wide: a 300 dp minimum can never fit two columns
 * there, while 280 dp fits two from a 572 dp grid up. Expanded
 * widths keep the wider card.
 */
internal fun downloadsGridMinSize(layout: AdaptiveLayout): Dp =
    if (layout.isExpanded) 320.dp else 280.dp

@Composable
private fun ColumnScope.DownloadsTaskGrid(
    compactCards: Boolean,
    showThumbnails: Boolean,
    meteredAllowed: Boolean,
    reduceMotion: Boolean,
    selectedTab: DownloadTab,
    hasAnyTasks: Boolean,
    selectionMode: Boolean,
    selectedIds: MutableList<String>,
    visibleTasks: List<TaskSummary>,
    layout: AdaptiveLayout,
    actions: DownloadsActions,
    detailTaskId: String? = null,
    onOpenTask: (String) -> Unit,
    onLongPress: (TaskSummary) -> Unit,
    onClearFilters: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    // Read here rather than in the screen body, so a connectivity or
    // battery change recomposes the grid alone; each card receives
    // only its resolved block reason and skips when it is unchanged.
    val queueEnvironment = com.wyzro.cassandra.ui.rememberQueueEnvironment()
    if (visibleTasks.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            when {
                hasAnyTasks -> EmptyState(
                    icon = Icons.Filled.FilterList,
                    title = stringResource(R.string.downloads_filtered_empty_title),
                    message = stringResource(R.string.downloads_filtered_empty_body),
                    primaryActionLabel = stringResource(
                        R.string.downloads_clear_filters,
                    ),
                    onPrimaryAction = onClearFilters,
                )
                selectedTab == DownloadTab.QUEUE -> EmptyState(
                    icon = Icons.Filled.Download,
                    title = stringResource(R.string.downloads_empty_queue_title),
                    message = "",
                    primaryActionLabel = stringResource(R.string.downloads_add_link),
                    onPrimaryAction = onOpenHome,
                )
                else -> EmptyState(
                    icon = Icons.Filled.History,
                    title = stringResource(R.string.downloads_empty_history_title),
                    message = "",
                    primaryActionLabel = stringResource(R.string.downloads_add_link),
                    onPrimaryAction = onOpenHome,
                )
            }
        }
    } else {
        // One stable callback for every card: a fresh lambda per item
        // would defeat skipping for cards whose task did not change.
        val onSelectionChange: (String, Boolean) -> Unit = remember(selectedIds) {
            { taskId: String, selected: Boolean ->
                if (selected) {
                    if (!selectedIds.contains(taskId)) selectedIds.add(taskId)
                } else {
                    selectedIds.remove(taskId)
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(
                minSize = downloadsGridMinSize(layout),
            ),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                visibleTasks,
                key = { it.id },
                contentType = { "task" },
            ) { task ->
                TaskRow(
                    task = task,
                    selectionMode = selectionMode,
                    // Outside selection mode the highlight marks the
                    // task shown in the detail pane.
                    selected = if (selectionMode) {
                        selectedIds.contains(task.id)
                    } else {
                        task.id == detailTaskId
                    },
                    onSelectionChange = onSelectionChange,
                    onOpen = onOpenTask,
                    onLongPress = onLongPress,
                    layout = layout,
                    compact = compactCards,
                    showThumbnail = showThumbnails,
                    onPause = actions.pause,
                    onResume = actions.resume,
                    onRetry = actions.retry,
                    reduceMotion = reduceMotion,
                    blockedReason = com.wyzro.cassandra.ui.queueBlockReason(
                        task,
                        meteredAllowed,
                        queueEnvironment,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsFilterSheet(
    filter: DownloadsFilterState,
    sources: List<String>,
    onFilterChange: (DownloadsFilterState) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val allLabel = stringResource(R.string.downloads_filter_all)
    val statusLabels = mapOf(
        DownloadStatusFilter.ACTIVE to stringResource(R.string.downloads_filter_active),
        DownloadStatusFilter.PAUSED to stringResource(R.string.downloads_status_paused),
        DownloadStatusFilter.COMPLETED to
            stringResource(R.string.downloads_status_completed),
        DownloadStatusFilter.FAILED to stringResource(R.string.downloads_status_failed),
    )
    val typeLabels = mapOf(
        DownloadTypeFilter.VIDEO to stringResource(R.string.downloads_filter_video),
        DownloadTypeFilter.AUDIO to stringResource(R.string.downloads_filter_audio),
        DownloadTypeFilter.SUBTITLES to
            stringResource(R.string.downloads_filter_subtitles),
        DownloadTypeFilter.OTHER to stringResource(R.string.downloads_filter_other),
    )
    val sortLabels = mapOf(
        DownloadSort.NEWEST to stringResource(R.string.downloads_sort_newest),
        DownloadSort.OLDEST to stringResource(R.string.downloads_sort_oldest),
        DownloadSort.NAME to stringResource(R.string.downloads_sort_name),
        DownloadSort.SIZE to stringResource(R.string.downloads_sort_size),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.downloads_filter),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.dismiss),
                    )
                }
            }

            DropdownField(
                label = stringResource(R.string.downloads_filter_status),
                value = filter.status,
                options = DownloadStatusFilter.entries,
                optionLabel = { status ->
                    when (status) {
                        DownloadStatusFilter.ALL -> allLabel
                        DownloadStatusFilter.ACTIVE ->
                            statusLabels[DownloadStatusFilter.ACTIVE].orEmpty()
                        DownloadStatusFilter.PAUSED ->
                            statusLabels[DownloadStatusFilter.PAUSED].orEmpty()
                        DownloadStatusFilter.COMPLETED ->
                            statusLabels[DownloadStatusFilter.COMPLETED].orEmpty()
                        DownloadStatusFilter.FAILED ->
                            statusLabels[DownloadStatusFilter.FAILED].orEmpty()
                    }
                },
                onValueChange = { onFilterChange(filter.copy(status = it)) },
            )
            DropdownField(
                label = stringResource(R.string.downloads_filter_type),
                value = filter.type,
                options = DownloadTypeFilter.entries,
                optionLabel = { type ->
                    when (type) {
                        DownloadTypeFilter.ALL -> allLabel
                        DownloadTypeFilter.VIDEO ->
                            typeLabels[DownloadTypeFilter.VIDEO].orEmpty()
                        DownloadTypeFilter.AUDIO ->
                            typeLabels[DownloadTypeFilter.AUDIO].orEmpty()
                        DownloadTypeFilter.SUBTITLES ->
                            typeLabels[DownloadTypeFilter.SUBTITLES].orEmpty()
                        DownloadTypeFilter.OTHER ->
                            typeLabels[DownloadTypeFilter.OTHER].orEmpty()
                    }
                },
                onValueChange = { onFilterChange(filter.copy(type = it)) },
            )
            DropdownField(
                label = stringResource(R.string.downloads_filter_source),
                value = filter.source,
                options = listOf("") + sources,
                optionLabel = { source ->
                    if (source.isBlank()) {
                        allLabel
                    } else {
                        extractorDisplayName(source)
                    }
                },
                onValueChange = { onFilterChange(filter.copy(source = it)) },
            )
            DropdownField(
                label = stringResource(R.string.downloads_sort),
                value = filter.sort,
                options = DownloadSort.entries,
                optionLabel = { sort ->
                    when (sort) {
                        DownloadSort.NEWEST -> sortLabels[DownloadSort.NEWEST].orEmpty()
                        DownloadSort.OLDEST -> sortLabels[DownloadSort.OLDEST].orEmpty()
                        DownloadSort.NAME -> sortLabels[DownloadSort.NAME].orEmpty()
                        DownloadSort.SIZE -> sortLabels[DownloadSort.SIZE].orEmpty()
                    }
                },
                onValueChange = { onFilterChange(filter.copy(sort = it)) },
            )

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text(stringResource(R.string.downloads_filter_reset))
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text(stringResource(R.string.downloads_done))
                }
            }
        }
    }
}

@Composable
private fun DownloadsConfirmDialog(
    confirm: DownloadsConfirm?,
    selectedCount: Int,
    completedCount: Int,
    failedCount: Int,
    duplicateCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    if (confirm == null) return
    val title = when (confirm) {
        DownloadsConfirm.DELETE_COMPLETED ->
            stringResource(R.string.downloads_confirm_delete_completed_title)
        DownloadsConfirm.CLEAR_FAILED ->
            stringResource(R.string.downloads_confirm_clear_failed_title)
        DownloadsConfirm.REMOVE_DUPLICATES ->
            stringResource(R.string.duplicates_confirm_title)
        DownloadsConfirm.CLEAR_HISTORY ->
            stringResource(R.string.ui_clear_download_history_2)
        DownloadsConfirm.CANCEL_ALL ->
            stringResource(R.string.ui_cancel_all_active_downloads)
        DownloadsConfirm.REMOVE_SELECTED ->
            pluralStringResource(
                R.plurals.confirm_remove_downloads,
                selectedCount,
                selectedCount,
            )
    }
    val body = when (confirm) {
        DownloadsConfirm.DELETE_COMPLETED -> pluralStringResource(
            R.plurals.downloads_confirm_delete_completed_body,
            completedCount,
            completedCount,
        )
        DownloadsConfirm.CLEAR_FAILED -> pluralStringResource(
            R.plurals.downloads_confirm_clear_failed_body,
            failedCount,
            failedCount,
        )
        DownloadsConfirm.REMOVE_DUPLICATES -> pluralStringResource(
            R.plurals.downloads_confirm_duplicates_body,
            duplicateCount,
            duplicateCount,
        )
        DownloadsConfirm.CLEAR_HISTORY ->
            stringResource(R.string.ui_downloaded_files_will_not_be_deleted)
        DownloadsConfirm.CANCEL_ALL ->
            stringResource(R.string.ui_this_affects_the_whole_queue_not_only_visible_it)
        DownloadsConfirm.REMOVE_SELECTED ->
            stringResource(R.string.ui_items_will_be_removed_from_cassandra_downloaded)
    }
    val confirmLabel = when (confirm) {
        DownloadsConfirm.DELETE_COMPLETED ->
            stringResource(R.string.downloads_delete_completed)
        DownloadsConfirm.CLEAR_FAILED ->
            stringResource(R.string.downloads_clear_failed)
        DownloadsConfirm.REMOVE_DUPLICATES ->
            stringResource(R.string.downloads_remove_duplicates)
        DownloadsConfirm.CLEAR_HISTORY ->
            stringResource(R.string.downloads_clear_history)
        DownloadsConfirm.CANCEL_ALL -> stringResource(R.string.ui_cancel_all)
        DownloadsConfirm.REMOVE_SELECTED -> stringResource(R.string.ui_remove)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
