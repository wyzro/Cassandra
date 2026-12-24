package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.FloatingActionSurface
@Composable
internal fun SelectionBar(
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
internal fun TaskCard(
    task: TaskSummary,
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

internal fun taskComparator(): Comparator<TaskSummary> {
    return compareBy<TaskSummary> { statusOrder(it.status) }
        .thenBy { it.sortOrder }
        .thenByDescending { it.updatedAtMillis }
}

internal fun statusOrder(status: String): Int {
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
