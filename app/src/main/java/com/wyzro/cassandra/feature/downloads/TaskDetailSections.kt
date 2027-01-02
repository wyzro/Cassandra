package com.wyzro.cassandra.feature.downloads

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.LogLabel
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.options.exactSizeLabel
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.FeatureInfoButton
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.FileDownload
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.Link
import com.wyzro.cassandra.ui.icons.filled.Terminal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Flat source and file rows; no card wraps the information. */
@Composable
internal fun TaskDetailFlatSections(
    currentTask: TaskDetailUi,
    spec: DownloadSpec?,
    cookieProfileName: String?,
    modeQualityLabel: String,
    playlistItemLabel: String,
    onCopyLink: () -> Unit,
    onOpenCookieProfiles: () -> Unit,
) {
    Column {
        SectionTitle(stringResource(R.string.search_source))
        if (!currentTask.incognito && currentTask.url.isNotBlank()) {
            DetailRow(
                icon = { Icon(Icons.Filled.Link, contentDescription = null) },
                title = stringResource(R.string.ui_original_link),
                subtitle = currentTask.url,
                onClick = onCopyLink,
                onClickLabel = stringResource(R.string.ui_copy_link),
            )
        }
        if (!spec?.uploader.isNullOrBlank() ||
            currentTask.extractor.isNotBlank()
        ) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.ui_creator),
                subtitle = listOf(
                    spec?.uploader.orEmpty(),
                    currentTask.extractor,
                ).filter { it.isNotBlank() }.joinToString(" · "),
            )
        }
        if ((spec?.durationSeconds ?: 0) > 0) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.ui_duration),
                subtitle = Formatting.duration(spec?.durationSeconds ?: 0),
            )
        }
        if (!spec?.playlistTitle.isNullOrBlank()) {
            DetailRow(
                icon = {
                    Icon(Icons.Filled.Download, contentDescription = null)
                },
                title = stringResource(R.string.ui_playlist),
                subtitle = buildString {
                    append(spec?.playlistTitle.orEmpty())
                    if (playlistItemLabel.isNotBlank()) {
                        append(" · ")
                        append(playlistItemLabel)
                    }
                },
            )
        }

        SectionTitle(stringResource(R.string.detail_file))
        DetailRow(
            icon = {
                Icon(Icons.Filled.FileDownload, contentDescription = null)
            },
            title = stringResource(R.string.detail_format),
            subtitle = modeQualityLabel,
        )
        if (currentTask.outputSizeBytes > 0) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.detail_size),
                subtitle = exactSizeLabel(currentTask.outputSizeBytes),
            )
        }
        DetailRow(
            icon = {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
            },
            title = stringResource(R.string.detail_location),
            subtitle = when {
                currentTask.outputName.isNotBlank() -> currentTask.outputName
                !spec?.destinationUri.isNullOrBlank() ->
                    stringResource(R.string.detail_selected_folder)
                else -> "Download/Cassandra"
            },
        )
        DetailRow(
            icon = { Icon(Icons.Filled.Info, contentDescription = null) },
            title = stringResource(R.string.provenance_title),
            subtitle = stringResource(R.string.provenance_body),
            trailing = {
                FeatureInfoButton(
                    FeatureInfo(
                        title = stringResource(R.string.info_provenance_title),
                        body = stringResource(R.string.info_provenance_body),
                    ),
                )
            },
        )
        DetailRow(
            icon = { Icon(Icons.Filled.Cookie, contentDescription = null) },
            title = stringResource(R.string.cookie_profile),
            subtitle = cookieProfileName
                ?: if (spec?.options?.cookieProfileId.isNullOrBlank()) {
                    stringResource(R.string.detail_cookie_default)
                } else {
                    stringResource(R.string.detail_cookie_missing)
                },
            onClick = onOpenCookieProfiles,
        )
        DetailRow(
            icon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
            title = stringResource(R.string.ui_attempts),
            subtitle = currentTask.attemptCount.toString(),
        )
        if (currentTask.scheduledAtMillis > System.currentTimeMillis()) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.ui_scheduled_for),
                subtitle = Formatting.dateTime(currentTask.scheduledAtMillis),
            )
        }
        DetailRow(
            icon = { Icon(Icons.Filled.Info, contentDescription = null) },
            title = stringResource(R.string.ui_created),
            subtitle = Formatting.dateTime(currentTask.createdAtMillis),
        )
        if (currentTask.completedAtMillis > 0) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.ui_finished),
                subtitle = Formatting.dateTime(currentTask.completedAtMillis),
            )
        }
        if (currentTask.incognito) {
            DetailRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.ui_incognito),
                subtitle = stringResource(
                    R.string.ui_logs_and_history_details_are_suppressed,
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = ListItemDefaults.colors(
        containerColor = Color.Transparent,
        headlineColor = MaterialTheme.colorScheme.onSurfaceVariant,
        supportingColor = MaterialTheme.colorScheme.onSurface,
        leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (onClick != null) {
        ListItem(
            headlineContent = {
                Text(title, style = MaterialTheme.typography.bodyMedium)
            },
            supportingContent = {
                Text(subtitle, style = MaterialTheme.typography.bodyLarge)
            },
            leadingContent = icon,
            trailingContent = trailing,
            colors = colors,
            modifier = Modifier.fillMaxWidth()
                .clickable(
                    role = Role.Button,
                    onClickLabel = onClickLabel,
                    onClick = onClick,
                ),
        )
    } else {
        ListItem(
            headlineContent = {
                Text(title, style = MaterialTheme.typography.bodyMedium)
            },
            supportingContent = {
                Text(subtitle, style = MaterialTheme.typography.bodyLarge)
            },
            leadingContent = icon,
            trailingContent = trailing,
            colors = colors,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal enum class LogFilter { ALL, ERRORS, PROGRESS }

private val progressLogStages =
    setOf("download", "probe", "post", "publish", "retry", "engine")

internal fun logMatchesFilter(
    log: TaskLogUi,
    filter: LogFilter,
    query: String = "",
    source: String = "",
): Boolean {
    if (LogLabel.isVerboseNoise(log.message)) return false
    val label = LogLabel.parse(log.level, log.message)
    return logLabelMatches(log, label, filter, query, source)
}

private fun logLabelMatches(
    log: TaskLogUi,
    label: LogLabel,
    filter: LogFilter,
    query: String,
    source: String,
): Boolean {
    if (source.isNotBlank() && label.source != source) return false
    if (query.isNotBlank() &&
        !log.message.contains(query, ignoreCase = true) &&
        !label.source.contains(query, ignoreCase = true) &&
        !label.stage.contains(query, ignoreCase = true)
    ) {
        return false
    }
    val isError = label.severity == "error" || label.severity == "warning"
    return when (filter) {
        LogFilter.ALL -> true
        LogFilter.ERRORS -> isError
        LogFilter.PROGRESS -> !isError && label.stage in progressLogStages
    }
}

/**
 * Visible rows and the total error count in one pass, so a streaming
 * log parses each label once instead of once per derivation.
 */
internal fun filterTaskLogs(
    logs: List<TaskLogUi>,
    filter: LogFilter,
    query: String,
    source: String,
): Pair<List<TaskLogUi>, Int> {
    val visible = ArrayList<TaskLogUi>(logs.size)
    var errorCount = 0
    for (log in logs) {
        if (LogLabel.isVerboseNoise(log.message)) continue
        val label = LogLabel.parse(log.level, log.message)
        if (label.severity == "error" || label.severity == "warning") {
            errorCount++
        }
        if (logLabelMatches(log, label, filter, query, source)) {
            visible += log
        }
    }
    return visible to errorCount
}

/**
 * Whether the observed log window is full, so older lines may exist
 * beyond what this page can show. The window loads at most
 * [LoadCaps.MAX_LOG_ROWS_OBSERVED] newest rows, so the notice keys
 * on that cap, not on the larger storage cap.
 */
internal fun logViewIsTruncated(observedCount: Int): Boolean =
    observedCount >= LoadCaps.MAX_LOG_ROWS_OBSERVED

/** Full log page with its own back arrow and overflow actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskLogPage(
    taskId: String,
    logs: List<TaskLogUi>,
    incognito: Boolean,
    onBack: () -> Unit,
    onCopyLog: () -> Unit,
    onShareLog: () -> Unit,
    onSaveLog: () -> Unit,
) {
    com.wyzro.cassandra.ui.PredictiveBack(onBack = onBack)
    var filterName by rememberSaveable { mutableStateOf(LogFilter.ALL.name) }
    val filter = LogFilter.entries.firstOrNull { it.name == filterName }
        ?: LogFilter.ALL
    var menuExpanded by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var follow by rememberSaveable { mutableStateOf(true) }
    var wrap by rememberSaveable { mutableStateOf(true) }
    // Filtering parses every observed line, so it runs off the main
    // thread; the previous result stays on screen until the new one
    // lands instead of flashing an empty list per keystroke or batch.
    // Keyed by task so a task switch never shows the previous
    // task's lines while the new filter runs.
    var filtered by remember(taskId) {
        mutableStateOf<Pair<List<TaskLogUi>, Int>?>(null)
    }
    LaunchedEffect(taskId, logs, filter, query, source) {
        filtered = withContext(Dispatchers.Default) {
            filterTaskLogs(logs, filter, query, source)
        }
    }
    val visible = filtered?.first ?: emptyList()
    val errorCount = filtered?.second ?: 0
    val listState = rememberLazyListState()
    LaunchedEffect(visible.size, follow) {
        if (follow && visible.isNotEmpty()) {
            // Instant, not animated: batches arrive while streaming,
            // and restarting an animation per batch only adds jank.
            listState.scrollToItem(visible.lastIndex)
        }
    }
    val timeFormat = remember {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }
    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.log_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = logs.isNotEmpty(),
                    ) {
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
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_copy_log)) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onCopyLog()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.log_share)) },
                            leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShareLog()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.log_save)) },
                            leadingIcon = { Icon(Icons.Filled.FileDownload, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onSaveLog()
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = layout.pagePadding),
            ) {
                // Sticky filter header: severity segmented control,
                // search, then source and view chips on one scroll row.
                Column(
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LogFilter.entries.forEachIndexed { index, item ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = LogFilter.entries.size,
                                ),
                                onClick = { filterName = item.name },
                                selected = filter == item,
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme
                                        .colorScheme.secondaryContainer,
                                    activeContentColor = MaterialTheme
                                        .colorScheme.onSecondaryContainer,
                                    activeBorderColor = Color.Transparent,
                                    inactiveContainerColor = MaterialTheme
                                        .colorScheme.surfaceContainerHigh,
                                    inactiveContentColor = MaterialTheme
                                        .colorScheme.onSurface,
                                    inactiveBorderColor = Color.Transparent,
                                ),
                                icon = {},
                                label = {
                                    Text(
                                        when (item) {
                                            LogFilter.ALL -> stringResource(
                                                R.string.log_filter_all,
                                            )
                                            LogFilter.ERRORS ->
                                                stringResource(
                                                    R.string.log_filter_errors,
                                                ) + if (errorCount > 0) {
                                                    " · $errorCount"
                                                } else {
                                                    ""
                                                }
                                            LogFilter.PROGRESS ->
                                                stringResource(
                                                    R.string.log_filter_progress,
                                                )
                                        },
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                    StockSearchField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = stringResource(
                            R.string.log_filter_search,
                        ),
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(
                                            R.string.bulk_clear_selection,
                                        ),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(
                            rememberScrollState(),
                        ),
                    ) {
                        listOf("", "app", "yt-dlp", "ffmpeg", "aria2c")
                            .forEach { item ->
                                LogFilterChip(
                                    label = if (item.isBlank()) {
                                        stringResource(R.string.log_filter_all)
                                    } else {
                                        item
                                    },
                                    selected = source == item,
                                ) { source = item }
                            }
                        LogFilterChip(
                            label = stringResource(R.string.log_follow),
                            selected = follow,
                        ) { follow = !follow }
                        LogFilterChip(
                            label = stringResource(R.string.log_wrap),
                            selected = wrap,
                        ) { wrap = !wrap }
                    }
                    if (logViewIsTruncated(logs.size)) {
                        Text(
                            stringResource(R.string.log_truncated),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                if (visible.isEmpty() && filtered != null) {
                    item {
                        if (logs.isNotEmpty()) {
                            EmptyState(
                                icon = Icons.Filled.Terminal,
                                title = stringResource(
                                    R.string.log_filter_empty_title,
                                ),
                                message = stringResource(
                                    R.string.log_filter_empty_message,
                                ),
                                primaryActionLabel = stringResource(
                                    R.string.log_filter_clear,
                                ),
                                onPrimaryAction = {
                                    filterName = LogFilter.ALL.name
                                    query = ""
                                    source = ""
                                },
                            )
                        } else {
                            EmptyState(
                                icon = Icons.Filled.Terminal,
                                title = stringResource(
                                    if (incognito) {
                                        R.string.detail_log_empty_incognito
                                    } else {
                                        R.string.detail_log_empty
                                    },
                                ),
                                message = "",
                            )
                        }
                    }
                } else {
                    items(visible, key = { it.id }) { log ->
                        val label = LogLabel.parse(log.level, log.message)
                        val color = when (label.severity) {
                            "error" -> MaterialTheme.colorScheme.error
                            "warning" -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        SelectionContainer {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = timeFormat.format(
                                        Date(log.createdAtMillis),
                                    ),
                                    style = MaterialTheme.typography.bodySmall
                                        .copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                                Text(
                                    text = "  [${label.source}/${label.stage}] ${log.message}",
                                    softWrap = wrap,
                                    style = MaterialTheme.typography.bodySmall
                                        .copy(fontFamily = FontFamily.Monospace),
                                    color = color,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun LogFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        border = null,
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}
