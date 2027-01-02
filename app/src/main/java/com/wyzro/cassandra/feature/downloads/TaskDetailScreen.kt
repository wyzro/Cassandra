package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.feature.TaskDetailRoute
import com.wyzro.cassandra.feature.launchGuarded
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.DeleteSweep
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.ErrorOutline
import com.wyzro.cassandra.ui.icons.filled.FileUpload
import com.wyzro.cassandra.ui.icons.filled.OpenInNew
import com.wyzro.cassandra.ui.icons.filled.Pause
import com.wyzro.cassandra.ui.icons.filled.Terminal
import kotlinx.coroutines.flow.flowOf

internal class TaskDetailActions(
    val pause: (String) -> Unit,
    val resume: (String) -> Unit,
    val cancel: (String) -> Unit,
    val retry: (String) -> Unit,
    val downloadAgain: (String) -> Unit,
    val remove: (String, Boolean) -> Unit,
    val showMessage: (String) -> Unit,
    val provenanceJson: suspend (String) -> String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailRoute,
    taskId: String,
    onBack: () -> Unit,
    onOpenCookieProfiles: () -> Unit,
    // In a side pane the leading action closes the pane instead of
    // navigating back.
    embedded: Boolean = false,
) {
    var showLogPage by rememberSaveable { mutableStateOf(false) }
    val taskFlow = remember(viewModel, taskId) { viewModel.task(taskId) }
    // Logs are only shown, copied, shared, and exported from the log
    // page, so collecting up to 2,000 rows on the detail page would
    // re-query on every progress tick for nothing.
    val logsFlow = remember(viewModel, taskId, showLogPage) {
        if (showLogPage) {
            viewModel.logs(taskId)
        } else {
            flowOf(emptyList())
        }
    }
    val task by taskFlow.collectAsStateWithLifecycle(initialValue = null)
    val logs by logsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val actions = remember(viewModel) {
        TaskDetailActions(
            pause = viewModel::pause,
            resume = viewModel::resume,
            cancel = viewModel::cancel,
            retry = viewModel::retry,
            downloadAgain = viewModel::downloadAgain,
            remove = viewModel::remove,
            showMessage = viewModel::showMessage,
            provenanceJson = viewModel::provenanceJson,
        )
    }
    val showRemoveDialogState = rememberSaveable { mutableStateOf(false) }
    var showRemoveDialog by showRemoveDialogState
    var removeModeName by rememberSaveable { mutableStateOf("") }

    fun logText(): String = logs
        .filterNot {
            com.wyzro.cassandra.core.model.LogLabel
                .isVerboseNoise(it.message)
        }
        .joinToString("\n") { log ->
            val label = com.wyzro.cassandra.core.model.LogLabel
                .parse(log.level, log.message)
            "${Formatting.dateTime(log.createdAtMillis)} " +
                "[${label.source}/${label.stage}] ${log.message}"
        }

    val exportLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val text = logText()
            scope.launchGuarded(
                onFailure = {
                    viewModel.showMessage(
                        resources.getString(R.string.msg_action_failed),
                    )
                },
            ) {
                val exported = viewModel.exportLog(uri.toString(), text)
                viewModel.showMessage(
                    resources.getString(
                        if (exported) {
                            R.string.ui_task_log_exported
                        } else {
                            R.string.msg_action_failed
                        },
                    ),
                )
            }
        }
    }

    fun openDownload() {
        val currentTask = task ?: return
        if (currentTask.outputUri.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                currentTask.outputUri.toUri(),
                currentTask.outputMimeType.ifBlank { "*/*" },
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                viewModel.showMessage(
                    resources.getString(R.string.ui_no_app_can_open_this_file),
                )
            }
    }

    fun shareDownload() {
        val currentTask = task ?: return
        if (currentTask.outputUri.isBlank()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = currentTask.outputMimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, currentTask.outputUri.toUri())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    intent,
                    resources.getString(R.string.detail_share_download),
                ),
            )
        }
    }

    fun copyLink() {
        val currentTask = task ?: return
        if (currentTask.incognito || currentTask.url.isBlank()) return
        clipboard.setText(AnnotatedString(currentTask.url))
        viewModel.showMessage(resources.getString(R.string.ui_link_copied))
    }

    fun exportProvenance() {
        val currentTask = task ?: return
        scope.launchGuarded(
            onFailure = {
                viewModel.showMessage(
                    resources.getString(R.string.msg_action_failed),
                )
            },
        ) {
            val json = actions.provenanceJson(currentTask.id)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    currentTask.title.ifBlank { "media" } + ".info.json",
                )
                putExtra(Intent.EXTRA_TEXT, json)
            }
            context.startActivity(
                Intent.createChooser(
                    intent,
                    resources.getString(R.string.provenance_export),
                ),
            )
        }
    }

    fun copyLog() {
        clipboard.setText(AnnotatedString(logText()))
        viewModel.showMessage(
            resources.getString(R.string.ui_task_log_copied),
        )
    }

    fun shareLog() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, logText())
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    intent,
                    resources.getString(R.string.log_share),
                ),
            )
        }
    }

    if (showLogPage && task != null) {
        TaskLogPage(
            taskId = taskId,
            logs = logs,
            incognito = task?.incognito == true,
            onBack = { showLogPage = false },
            onCopyLog = ::copyLog,
            onShareLog = ::shareLog,
            onSaveLog = {
                exportLogLauncher.launch(
                    "cassandra-${taskId.take(8)}-log.txt",
                )
            },
        )
        return
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.ui_download_details),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            if (embedded) {
                                Icons.Filled.Close
                            } else {
                                Icons.AutoMirrored.Filled.ArrowBack
                            },
                            contentDescription = stringResource(
                                if (embedded) R.string.dismiss else R.string.ui_back,
                            ),
                        )
                    }
                },
                actions = {
                    val currentTask = task
                    if (currentTask != null) {
                        var menuExpanded by remember {
                            mutableStateOf(false)
                        }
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
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.ui_share))
                                },
                                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                enabled = currentTask.outputUri.isNotBlank(),
                                onClick = {
                                    menuExpanded = false
                                    shareDownload()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.detail_copy_link,
                                        ),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                enabled = !currentTask.incognito &&
                                    currentTask.url.isNotBlank(),
                                onClick = {
                                    menuExpanded = false
                                    copyLink()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.provenance_export,
                                        ),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.FileUpload, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    exportProvenance()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.detail_log),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    showLogPage = true
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.detail_redownload,
                                        ),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                enabled = !currentTask.incognito &&
                                    currentTask.url.isNotBlank(),
                                onClick = {
                                    menuExpanded = false
                                    actions.downloadAgain(currentTask.id)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.ui_delete_file),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                enabled = currentTask.outputUri.isNotBlank(),
                                onClick = {
                                    menuExpanded = false
                                    removeModeName = "delete"
                                    showRemoveDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.detail_delete_history,
                                        ),
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    removeModeName = "history"
                                    showRemoveDialog = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val currentTask = task
        if (currentTask == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Filled.Download,
                    title = stringResource(R.string.ui_download_not_found),
                    message = stringResource(R.string.detail_not_found_body),
                )
            }
            return@Scaffold
        }

        val spec = currentTask.spec
        val cookieProfileName = spec?.options?.cookieProfileId?.let { profileId ->
            cookieProfiles.firstOrNull { it.id == profileId }?.label
        }
        val formatSelector = spec?.options?.formatSelector.orEmpty()
        val formatLabel = if (formatSelector.isNotBlank()) {
            stringResource(R.string.detail_format_value, formatSelector)
        } else {
            ""
        }
        val unavailableLabel = stringResource(R.string.detail_unavailable)
        val modeQualityLabel = spec?.let {
            val mode = com.wyzro.cassandra.feature.options.modeLabel(it.options.mode)
            val quality = when {
                formatLabel.isNotBlank() -> formatLabel
                it.options.mode.name == "AUDIO" -> it.options.audioFormat.uppercase()
                else -> com.wyzro.cassandra.feature.options
                    .presetLabel(it.options.preset)
            }
            "$mode · $quality"
        } ?: unavailableLabel
        val statusLabel = downloadStatusLabel(currentTask.status)
        val playlistIndex = spec?.playlistIndex ?: 0
        val playlistItemLabel = if (playlistIndex > 0) {
            stringResource(R.string.detail_playlist_item, playlistIndex)
        } else {
            ""
        }

        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = layout.pagePadding,
                    vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    TaskDetailHeader(
                        currentTask = currentTask,
                        statusLabel = statusLabel,
                        layout = layout,
                        resources = resources,
                    )
                }

                if (currentTask.status != TaskStatus.CANCELING) {
                    item {
                        TaskDetailActionsRow(
                            currentTask = currentTask,
                            onShowRemoveDialog = {
                                removeModeName = ""
                                showRemoveDialog = true
                            },
                            onOpenDownload = ::openDownload,
                            actions = actions,
                        )
                    }
                }

                if (
                    currentTask.errorKind in setOf(
                        com.wyzro.cassandra.core.model.ErrorKind.AUTH_REQUIRED,
                        com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID,
                        com.wyzro.cassandra.core.model.ErrorKind.BOT_CHECK,
                        com.wyzro.cassandra.core.model.ErrorKind.PO_TOKEN_REQUIRED,
                    )
                ) {
                    item {
                        TaskDetailCookieButton(
                            onOpenCookieProfiles = onOpenCookieProfiles,
                        )
                    }
                }

                item {
                    TaskDetailFlatSections(
                        currentTask = currentTask,
                        spec = spec,
                        cookieProfileName = cookieProfileName,
                        modeQualityLabel = modeQualityLabel,
                        playlistItemLabel = playlistItemLabel,
                        onCopyLink = ::copyLink,
                        onOpenCookieProfiles = onOpenCookieProfiles,
                    )
                }
            }
        }

        TaskDetailRemoveDialog(
            currentTask = currentTask,
            removeMode = removeModeName,
            showRemoveDialog = showRemoveDialog,
            onShowRemoveDialogChange = { showRemoveDialog = it },
            actions = actions,
            onBack = onBack,
        )
    }
}

@Composable
internal fun TaskDetailHeader(
    currentTask: TaskDetailUi,
    statusLabel: String,
    layout: AdaptiveLayout,
    resources: Resources,
) {
    val phaseLabel = com.wyzro.cassandra.ui.downloadPhaseLabel(currentTask.phase)
    Column {
        Row(verticalAlignment = Alignment.Top) {
            MediaThumbnail(
                url = currentTask.thumbnailUrl,
                localPath = currentTask.localThumbnailPath,
                contentDescription = null,
                modifier = Modifier.size(
                    width = if (layout.width < 380.dp) 84.dp else 112.dp,
                    height = if (layout.width < 380.dp) 56.dp else 72.dp,
                ),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = MediaTitles.resolve(
                    currentTask.title,
                    currentTask.url,
                    MediaTitles.fromOutputName(currentTask.outputName),
                ).ifBlank {
                    resources.getString(R.string.detail_untitled)
                },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        if (
            currentTask.status in setOf(
                TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.PROBING,
                TaskStatus.PAUSED, TaskStatus.INTERRUPTED,
            )
        ) {
            if (currentTask.progressPercent > 0f) {
                LinearProgressIndicator(
                    progress = {
                        (currentTask.progressPercent / 100f).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            } else if (currentTask.status == TaskStatus.PAUSED ||
                currentTask.status == TaskStatus.INTERRUPTED
            ) {
                LinearProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.fillMaxWidth(),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    gapSize = 0.dp,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Text(
            text = buildList {
                add(statusLabel)
                if (currentTask.phase.name != currentTask.status.name) {
                    add(phaseLabel)
                }
                if (currentTask.progressPercent > 0f) {
                    add(Formatting.percent(currentTask.progressPercent))
                }
                Formatting.speed(currentTask.speedBytesPerSecond)
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
                Formatting.eta(currentTask.etaSeconds)
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
                if (currentTask.totalBytes > 0) {
                    add(
                        "${Formatting.bytes(currentTask.downloadedBytes)} / " +
                            Formatting.bytes(currentTask.totalBytes),
                    )
                }
            }.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (currentTask.errorMessage.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentTask.errorMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (currentTask.errorKind !=
                        com.wyzro.cassandra.core.model.ErrorKind.NONE
                    ) {
                        Text(
                            text = currentTask.errorKind.name
                                .replace('_', ' ')
                                .lowercase()
                                .replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskDetailActionsRow(
    currentTask: TaskDetailUi,
    onShowRemoveDialog: () -> Unit,
    onOpenDownload: () -> Unit,
    actions: TaskDetailActions,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (currentTask.status) {
            TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.SCHEDULED, TaskStatus.PROBING -> {
                Button(onClick = { actions.pause(currentTask.id) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bulk_pause))
                }
                TextButton(onClick = { actions.cancel(currentTask.id) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
            TaskStatus.PAUSED, TaskStatus.INTERRUPTED -> {
                Button(onClick = { actions.resume(currentTask.id) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bulk_resume))
                }
                TextButton(onClick = { onShowRemoveDialog() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.ui_remove))
                }
            }
            TaskStatus.FAILED, TaskStatus.CANCELED -> {
                Button(onClick = { actions.retry(currentTask.id) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.retry))
                }
                TextButton(onClick = { onShowRemoveDialog() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.ui_remove))
                }
            }
            TaskStatus.COMPLETED -> {
                if (currentTask.outputUri.isNotBlank()) {
                    Button(onClick = onOpenDownload,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_open))
                    }
                }
                TextButton(onClick = { onShowRemoveDialog() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_remove))
                }
            }
            TaskStatus.DRAFT, TaskStatus.READY, TaskStatus.CANCELING -> Unit
        }
    }
}

@Composable
internal fun TaskDetailCookieButton(
    onOpenCookieProfiles: () -> Unit,
) {
    FilledTonalButton(onClick = onOpenCookieProfiles,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Icon(Icons.Filled.Cookie, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.ui_manage_cookie_profiles))
    }
}

@Composable
internal fun TaskDetailRemoveDialog(
    currentTask: TaskDetailUi,
    removeMode: String = "",
    showRemoveDialog: Boolean,
    onShowRemoveDialogChange: (Boolean) -> Unit,
    actions: TaskDetailActions,
    onBack: () -> Unit,
) {
    if (showRemoveDialog) {
        AlertDialog(
            onDismissRequest = { onShowRemoveDialogChange(false) },
            title = { Text(stringResource(R.string.ui_remove_download)) },
            text = { Text(stringResource(R.string.detail_remove_body)) },
            confirmButton = {
                if (removeMode != "delete") {
                    TextButton(onClick = {
                            actions.remove(currentTask.id, false)
                            onShowRemoveDialogChange(false)
                            onBack()
                        },
                    ) {
                        Text(stringResource(R.string.ui_remove_history))
                    }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onShowRemoveDialogChange(false) }) {
                        Text(stringResource(R.string.cancel))
                    }
                    if (removeMode != "history") {
                        TextButton(onClick = {
                                actions.remove(currentTask.id, true)
                                onShowRemoveDialogChange(false)
                                onBack()
                            },
                        ) {
                            Text(stringResource(R.string.ui_delete_file))
                        }
                    }
                }
            },
        )
    }
}
