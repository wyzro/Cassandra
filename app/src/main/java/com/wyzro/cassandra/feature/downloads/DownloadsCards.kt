package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.FloatingActionSurface
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.ui.extractorDisplayName
import com.wyzro.cassandra.ui.icons.filled.Cancel
import com.wyzro.cassandra.ui.icons.filled.Checklist
import com.wyzro.cassandra.ui.icons.filled.ExpandLess
import com.wyzro.cassandra.ui.icons.filled.ExpandMore
import com.wyzro.cassandra.ui.icons.filled.History
import com.wyzro.cassandra.ui.icons.filled.OpenInNew
import com.wyzro.cassandra.ui.icons.filled.Pause

@Composable
internal fun SelectionBar(
    selectedCount: Int,
    canPause: Boolean,
    canResume: Boolean,
    canCancel: Boolean,
    canRetry: Boolean,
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
            text = pluralStringResource(R.plurals.downloads_selected_count, selectedCount, selectedCount),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (canPause) IconButton(onClick = onPause) {
            Icon(
                Icons.Filled.Pause,
                contentDescription = stringResource(R.string.ui_pause_selected),
            )
        }
        if (canResume) IconButton(onClick = onResume) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.ui_resume_selected),
            )
        }
        if (canCancel) IconButton(onClick = onCancel) {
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
                    leadingIcon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                    enabled = visibleCount > 0,
                    onClick = {
                        menuExpanded = false
                        onSelectAll()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.downloads_clear_selection)) },
                    leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null) },
                    enabled = selectedCount > 0,
                    onClick = {
                        menuExpanded = false
                        onClearSelection()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_retry_selected)) },
                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                    enabled = canRetry,
                    onClick = {
                        menuExpanded = false
                        onRetry()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ui_remove_selected)) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                    enabled = selectedCount > 0,
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
                if (isQueueTab) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_move_up)) },
                        leadingIcon = { Icon(Icons.Filled.ExpandLess, contentDescription = null) },
                        enabled = singleSelectedId != null,
                        onClick = {
                            menuExpanded = false
                            singleSelectedId?.let { onMove(it, -1) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_move_down)) },
                        leadingIcon = { Icon(Icons.Filled.ExpandMore, contentDescription = null) },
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
                        leadingIcon = { Icon(Icons.Filled.Pause, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPauseAll()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.downloads_resume_all)) },
                        leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onResumeAll()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ui_cancel_all)) },
                        leadingIcon = { Icon(Icons.Filled.Cancel, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCancelAll()
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.downloads_clear_history)) },
                        leadingIcon = { Icon(Icons.Filled.History, contentDescription = null) },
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
internal fun TaskRow(
    task: TaskSummary,
    selectionMode: Boolean,
    selected: Boolean,
    onSelectionChange: (String, Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (TaskSummary) -> Unit,
    layout: AdaptiveLayout,
    compact: Boolean,
    showThumbnail: Boolean,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onRetry: (String) -> Unit,
    reduceMotion: Boolean = false,
    // Resolved by the caller from the live queue environment, so an
    // environment change that leaves this card's reason untouched
    // does not recompose the card.
    blockedReason: QueueBlockReason? = null,
) {
    val context = LocalContext.current
    val statusLabel = downloadStatusLabel(task.status)
    // Incognito titles are masked on screen; action descriptions
    // must not announce the real title to a screen reader either.
    val actionTitleSuffix = if (task.incognito) {
        ""
    } else {
        task.title.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
    }
    val blockedLabel = if (blockedReason != null) {
        com.wyzro.cassandra.ui.queueBlockReasonLabel(blockedReason)
    } else {
        null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selectionMode) {
                    // In selection mode the card itself is the
                    // checkbox, so the title and checked state are
                    // announced together. This only adds semantics
                    // to the combined-clickable node below, keeping
                    // the long-press action that enters selection.
                    Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = if (selected) {
                            ToggleableState.On
                        } else {
                            ToggleableState.Off
                        }
                    }
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                onClick = {
                    if (selectionMode) onSelectionChange(task.id, !selected) else onOpen(task.id)
                },
                onLongClick = { onLongPress(task) },
            )
            .padding(
                horizontal = 12.dp,
                vertical = if (compact) 10.dp else 14.dp,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onSelectionChange(task.id, it) },
                        // The card carries the checkbox semantics;
                        // the box itself adds no separate stop.
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                if (showThumbnail) {
                    MediaThumbnail(
                        url = task.thumbnailUrl,
                        localPath = task.localThumbnailPath,
                        contentDescription = null,
                        // Medium widths show two narrower cards, so
                        // the thumbnail shrinks to leave the title
                        // and status text room.
                        modifier = Modifier.size(
                            width = when {
                                layout.width < 360.dp || layout.isMedium -> 72.dp
                                compact -> 76.dp
                                else -> 88.dp
                            },
                            height = when {
                                layout.width < 360.dp || layout.isMedium -> 44.dp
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
                            MediaTitles.resolve(
                                task.title,
                                task.url,
                                MediaTitles.fromOutputName(task.outputName),
                            ).ifBlank { task.url }
                        },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildList {
                            add(statusLabel)
                            if (blockedLabel != null &&
                                blockedReason !=
                                com.wyzro.cassandra.core.model.QueueBlockReason.SCHEDULED
                            ) {
                                add(blockedLabel)
                            }
                            if (task.extractor.isNotBlank()) {
                                add(extractorDisplayName(task.extractor))
                            }
                            val extension = task.outputName
                                .substringAfterLast('.', "")
                                .lowercase()
                            if (extension in setOf(
                                    "mp3", "m4a", "opus", "ogg",
                                    "flac", "wav", "srt", "vtt",
                                    "ass", "lrc",
                                )
                            ) {
                                add(extension.uppercase())
                            }
                            if (task.outputSizeBytes > 0) {
                                add(Formatting.bytes(task.outputSizeBytes))
                            }
                            if (task.scheduledAtMillis > System.currentTimeMillis()) {
                                add(Formatting.dateTime(task.scheduledAtMillis))
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!selectionMode) {
                    when (task.status) {
                        TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.PROBING -> IconButton(
                            onClick = { onPause(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.Pause,
                                tint = if (task.status == TaskStatus.RUNNING) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                contentDescription = stringResource(R.string.ui_pause_download) +
                                    actionTitleSuffix,
                            )
                        }
                        TaskStatus.PAUSED, TaskStatus.INTERRUPTED, TaskStatus.SCHEDULED -> IconButton(
                            onClick = { onResume(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.ui_resume_download) +
                                    actionTitleSuffix,
                            )
                        }
                        TaskStatus.FAILED, TaskStatus.CANCELED -> IconButton(
                            onClick = { onRetry(task.id) },
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.ui_retry_download) +
                                    actionTitleSuffix,
                            )
                        }
                        TaskStatus.COMPLETED -> if (task.outputUri.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(
                                            task.outputUri.toUri(),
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
                                    ) + actionTitleSuffix,
                                )
                            }
                        }
                        TaskStatus.DRAFT, TaskStatus.READY, TaskStatus.CANCELING -> Unit
                    }
                }
            }

            if (task.status in setOf(TaskStatus.RUNNING, TaskStatus.PAUSED, TaskStatus.INTERRUPTED) ||
                (task.status in setOf(TaskStatus.QUEUED, TaskStatus.PROBING) &&
                    (task.progressPercent > 0f || task.downloadedBytes > 0))
            ) {
                Spacer(Modifier.height(12.dp))
                val effectivePercent = if (task.totalBytes > 0 &&
                    task.downloadedBytes > 0
                ) {
                    maxOf(
                        task.progressPercent,
                        task.downloadedBytes.toFloat() / task.totalBytes.toFloat() * 100f,
                    )
                } else {
                    task.progressPercent
                }.coerceIn(0f, 100f)
                val knownProgress = task.totalBytes > 0 || effectivePercent > 0f
                val animatedProgress by animateFloatAsState(
                    targetValue = effectivePercent / 100f,
                    animationSpec = if (reduceMotion) {
                        snap()
                    } else {
                        tween(durationMillis = 250)
                    },
                    label = "downloadProgress",
                )
                if (knownProgress) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth(),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else if (task.status == TaskStatus.RUNNING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { 0f },
                        modifier = Modifier.fillMaxWidth(),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildList {
                        if (knownProgress) add(Formatting.percent(effectivePercent))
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
                    color = if (task.status == TaskStatus.RUNNING) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (task.errorMessage.isNotBlank() && task.status == TaskStatus.FAILED) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        start = if (showThumbnail) {
                            when {
                                layout.width < 360.dp || layout.isMedium -> 84.dp
                                compact -> 88.dp
                                else -> 100.dp
                            }
                        } else {
                            0.dp
                        },
                    ),
                )
            }
        }
    }
    }
}
