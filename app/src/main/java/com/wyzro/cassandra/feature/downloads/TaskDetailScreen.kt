package com.wyzro.cassandra.feature.downloads

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.feature.TaskDetailRoute
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.ErrorOutline
import com.wyzro.cassandra.ui.icons.filled.FileDownload
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.Link
import com.wyzro.cassandra.ui.icons.filled.OpenInNew
import com.wyzro.cassandra.ui.icons.filled.Pause
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TaskDetailActions(
    val pause: (String) -> Unit,
    val resume: (String) -> Unit,
    val cancel: (String) -> Unit,
    val retry: (String) -> Unit,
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
) {
    val taskFlow = remember(viewModel, taskId) { viewModel.task(taskId) }
    val logsFlow = remember(viewModel, taskId) { viewModel.logs(taskId) }
    val task by taskFlow.collectAsStateWithLifecycle(initialValue = null)
    val logs by logsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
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
            remove = viewModel::remove,
            showMessage = viewModel::showMessage,
            provenanceJson = viewModel::provenanceJson,
        )
    }
    val showRemoveDialogState = rememberSaveable { mutableStateOf(false) }
    var showRemoveDialog by showRemoveDialogState
    val detailsExpandedState = rememberSaveable { mutableStateOf(false) }
    var detailsExpanded by detailsExpandedState
    val logExpandedState = rememberSaveable { mutableStateOf(false) }
    var logExpanded by logExpandedState

    val exportLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val text = logs.joinToString("\n") { log ->
                "${Formatting.dateTime(log.createdAtMillis)} [${log.level}] ${log.message}"
            }
            scope.launch {
                viewModel.exportLog(uri.toString(), text)
                viewModel.showMessage(resources.getString(R.string.ui_task_log_exported))
            }
        }
    }

    fun openDownload() {
        val currentTask = task ?: return
        if (currentTask.outputUri.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                Uri.parse(currentTask.outputUri),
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
            putExtra(Intent.EXTRA_STREAM, Uri.parse(currentTask.outputUri))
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

    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.ui_download_details),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                },
                actions = {
                    val currentTask = task
                    if (currentTask?.status == TaskStatus.COMPLETED && currentTask.outputUri.isNotBlank()) {
                        IconButton(onClick = ::shareDownload) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = stringResource(R.string.ui_share),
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
            val mode = it.options.mode.name
                .lowercase()
                .replaceFirstChar { char -> char.uppercase() }
            val quality = when {
                formatLabel.isNotBlank() -> formatLabel
                it.options.mode.name == "AUDIO" -> it.options.audioFormat.uppercase()
                else -> it.options.preset.name
                    .replace('_', ' ')
                    .lowercase()
                    .replaceFirstChar { char -> char.uppercase() }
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
                            onShowRemoveDialog = { showRemoveDialog = true },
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
                    TaskDetailDetailsSection(
                        reduceMotion = settings.reduceMotion,
                        context = context,
                        resources = resources,
                        clipboard = clipboard,
                        scope = scope,
                        detailsExpanded = detailsExpanded,
                        onDetailsExpandedChange = { detailsExpanded = it },
                        currentTask = currentTask,
                        spec = spec,
                        cookieProfileName = cookieProfileName,
                        modeQualityLabel = modeQualityLabel,
                        playlistItemLabel = playlistItemLabel,
                        actions = actions,
                        onOpenCookieProfiles = onOpenCookieProfiles,
                    )
                }

                item {
                    TaskDetailLogHeader(
                        logs = logs,
                        reduceMotion = settings.reduceMotion,
                        resources = resources,
                        clipboard = clipboard,
                        logExpanded = logExpanded,
                        onLogExpandedChange = { logExpanded = it },
                        exportLogLauncher = exportLogLauncher,
                        currentTask = currentTask,
                        actions = actions,
                    )
                }

                taskDetailLogSection(
                    logs = logs,
                    currentTask = currentTask,
                    logExpanded = logExpanded,
                )
            }
        }

        TaskDetailRemoveDialog(
            currentTask = currentTask,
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
            currentTask.status in setOf(TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.PROBING)
        ) {
            if (currentTask.progressPercent > 0f) {
                LinearProgressIndicator(
                    progress = {
                        (currentTask.progressPercent / 100f).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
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
internal fun TaskDetailDetailsSection(
    reduceMotion: Boolean,
    context: Context,
    resources: Resources,
    clipboard: ClipboardManager,
    scope: CoroutineScope,
    detailsExpanded: Boolean,
    onDetailsExpandedChange: (Boolean) -> Unit,
    currentTask: TaskDetailUi,
    spec: DownloadSpec?,
    cookieProfileName: String?,
    modeQualityLabel: String,
    playlistItemLabel: String,
    actions: TaskDetailActions,
    onOpenCookieProfiles: () -> Unit,
) {
    Column {
        CollapsibleHeader(
            title = stringResource(R.string.detail_details),
            expanded = detailsExpanded,
            reduceMotion = reduceMotion,
            onToggle = { onDetailsExpandedChange(!detailsExpanded) },
        )
        if (detailsExpanded) {
            Column {
                SectionTitle(stringResource(R.string.provenance_title))
                Text(
                    text = stringResource(R.string.provenance_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val provenanceExportLabel =
                    stringResource(R.string.provenance_export)
                FilledTonalButton(onClick = {
                        scope.launch {
                            val json = actions.provenanceJson(currentTask.id)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(
                                    Intent.EXTRA_SUBJECT,
                                    currentTask.title.ifBlank {
                                        "media"
                                    } + ".info.json",
                                )
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            context.startActivity(
                                Intent.createChooser(
                                    intent,
                                    provenanceExportLabel,
                                ),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.provenance_export))
                }

                SectionTitle(stringResource(R.string.search_source))
                SettingsGroup {
                    if (!currentTask.incognito) {
                        SettingRow(
                            icon = Icons.Filled.Link,
                            title = stringResource(R.string.ui_original_link),
                            subtitle = currentTask.url,
                            onClick = {
                                clipboard.setText(AnnotatedString(currentTask.url))
                                actions.showMessage(
                                    resources.getString(R.string.ui_link_copied),
                                )
                            },
                        )
                    }
                    if (currentTask.extractor.isNotBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_extractor),
                            subtitle = listOf(
                                currentTask.extractor,
                                currentTask.mediaId,
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                        )
                    }
                    if (!spec?.playlistTitle.isNullOrBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Download,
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
                    if (!spec?.uploader.isNullOrBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_creator),
                            subtitle = spec?.uploader.orEmpty(),
                        )
                    }
                    if ((spec?.durationSeconds ?: 0) > 0) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_duration),
                            subtitle = Formatting.duration(
                                spec?.durationSeconds ?: 0,
                            ),
                        )
                    }
                }

                SectionTitle(stringResource(R.string.download_action))
                SettingsGroup {
                    SettingRow(
                        icon = Icons.Filled.FileDownload,
                        title = stringResource(R.string.ui_mode_and_quality),
                        subtitle = modeQualityLabel,
                    )
                    SettingRow(
                        icon = Icons.Filled.FolderOpen,
                        title = stringResource(R.string.ui_destination),
                        subtitle = when {
                            currentTask.outputName.isNotBlank() ->
                                currentTask.outputName
                            !spec?.destinationUri.isNullOrBlank() ->
                                stringResource(R.string.detail_selected_folder)
                            else -> "Download/Cassandra"
                        },
                        value = if (currentTask.outputSizeBytes > 0) {
                            Formatting.bytes(currentTask.outputSizeBytes)
                        } else {
                            ""
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.Cookie,
                        title = stringResource(R.string.cookie_profile),
                        subtitle = cookieProfileName
                            ?: if (spec?.options?.cookieProfileId.isNullOrBlank()) {
                                stringResource(R.string.detail_cookie_default)
                            } else {
                                stringResource(R.string.detail_cookie_missing)
                            },
                        onClick = onOpenCookieProfiles,
                    )
                    SettingRow(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.ui_attempts),
                        subtitle = currentTask.attemptCount.toString(),
                    )
                    if (
                        currentTask.scheduledAtMillis >
                        System.currentTimeMillis()
                    ) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_scheduled_for),
                            subtitle = Formatting.dateTime(
                                currentTask.scheduledAtMillis,
                            ),
                        )
                    }
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = stringResource(R.string.ui_created),
                        subtitle = Formatting.dateTime(
                            currentTask.createdAtMillis,
                        ),
                    )
                    if (currentTask.completedAtMillis > 0) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_finished),
                            subtitle = Formatting.dateTime(
                                currentTask.completedAtMillis,
                            ),
                        )
                    }
                    if (currentTask.incognito) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_incognito),
                            subtitle = stringResource(
                                R.string.ui_logs_and_history_details_are_suppressed,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskDetailLogHeader(
    logs: List<TaskLogUi>,
    reduceMotion: Boolean,
    resources: Resources,
    clipboard: ClipboardManager,
    logExpanded: Boolean,
    onLogExpandedChange: (Boolean) -> Unit,
    exportLogLauncher: ManagedActivityResultLauncher<String, Uri?>,
    currentTask: TaskDetailUi,
    actions: TaskDetailActions,
) {
    CollapsibleHeader(
        title = stringResource(R.string.detail_log),
        expanded = logExpanded,
        reduceMotion = reduceMotion,
        onToggle = { onLogExpandedChange(!logExpanded) },
        trailing = {
            if (logExpanded) {
                IconButton(
                    onClick = {
                        val text = logs.joinToString("\n") { log ->
                            "${Formatting.dateTime(log.createdAtMillis)} " +
                                "[${log.level}] ${log.message}"
                        }
                        clipboard.setText(AnnotatedString(text))
                        actions.showMessage(
                            resources.getString(R.string.ui_task_log_copied),
                        )
                    },
                    enabled = logs.isNotEmpty(),
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.ui_copy_log),
                    )
                }
                IconButton(
                    onClick = {
                        exportLogLauncher.launch(
                            "cassandra-${currentTask.id.take(8)}-log.txt",
                        )
                    },
                    enabled = logs.isNotEmpty(),
                ) {
                    Icon(
                        Icons.Filled.FileDownload,
                        contentDescription = stringResource(
                            R.string.ui_export_log,
                        ),
                    )
                }
            }
        },
    )
}

internal fun LazyListScope.taskDetailLogSection(
    logs: List<TaskLogUi>,
    currentTask: TaskDetailUi,
    logExpanded: Boolean,
) {
    if (logExpanded) {
        if (logs.isEmpty()) {
            item {
                Text(
                    text = stringResource(
                        if (currentTask.incognito) {
                            R.string.detail_log_empty_incognito
                        } else {
                            R.string.detail_log_empty
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                val colorScheme = MaterialTheme.colorScheme
                val timeFormat = remember {
                    SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                }
                // One card holds the whole log: each entry is a single
                // line (time, level, message) with no divider rules,
                // so the list reads as one contained log block. Full
                // untruncated text stays available via copy/export.
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = colorScheme.surfaceContainerLow,
                        contentColor = colorScheme.onSurface,
                    ),
                ) {
                    SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            logs.forEachIndexed { index, log ->
                                val levelColor = when (log.level.lowercase(Locale.ROOT)) {
                                    "error" -> colorScheme.error
                                    "warning" -> colorScheme.tertiary
                                    "engine" -> colorScheme.primary
                                    else -> colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(color = colorScheme.onSurfaceVariant),
                                        ) {
                                            append(
                                                timeFormat.format(
                                                    Date(log.createdAtMillis),
                                                ),
                                            )
                                        }
                                        append("  ")
                                        withStyle(
                                            SpanStyle(
                                                color = levelColor,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        ) {
                                            append("● ${log.level.uppercase(Locale.ROOT)}")
                                        }
                                        append("  ")
                                        append(log.message)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (index < logs.lastIndex) {
                                    Spacer(Modifier.height(6.dp))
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
internal fun TaskDetailRemoveDialog(
    currentTask: TaskDetailUi,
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
                TextButton(onClick = {
                        actions.remove(currentTask.id, false)
                        onShowRemoveDialogChange(false)
                        onBack()
                    },
                ) {
                    Text(stringResource(R.string.ui_remove_history))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onShowRemoveDialogChange(false) }) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(onClick = {
                            actions.remove(currentTask.id, true)
                            onShowRemoveDialogChange(false)
                            onBack()
                        },
                    ) {
                        Text(stringResource(R.string.ui_delete_file))
                    }
                }
            },
        )
    }
}
