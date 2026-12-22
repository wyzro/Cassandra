package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: CassandraViewModel,
    taskId: String,
    onBack: () -> Unit,
    onOpenCookieProfiles: () -> Unit,
) {
    val task by viewModel.task(taskId).collectAsState(initial = null)
    val logs by viewModel.logs(taskId).collectAsState(initial = emptyList())
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var showRemoveDialog by remember { mutableStateOf(false) }
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    var logExpanded by rememberSaveable { mutableStateOf(false) }

    val exportLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val text = logs.joinToString("\n") { log ->
                "${Formatting.dateTime(log.createdAtMillis)} [${log.level}] ${log.message}"
            }
            scope.launch {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.bufferedWriter()?.use {
                        it.write(text)
                    }
                }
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
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.ui_download_details),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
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
                    if (currentTask?.status == "COMPLETED" && currentTask.outputUri.isNotBlank()) {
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

        val spec = remember(currentTask.specJson) {
            runCatching { Json.decodeFromString<DownloadSpec>(currentTask.specJson) }.getOrNull()
        }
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
                    Column {
                        Row(verticalAlignment = Alignment.Top) {
                            MediaThumbnail(
                                url = currentTask.thumbnailUrl,
                                contentDescription = null,
                                modifier = Modifier.size(
                                    width = if (layout.width < 380.dp) 84.dp else 112.dp,
                                    height = if (layout.width < 380.dp) 56.dp else 72.dp,
                                ),
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = currentTask.title.ifBlank {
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
                            currentTask.status in setOf("RUNNING", "QUEUED", "PROBING")
                        ) {
                            if (currentTask.progressPercent > 0f) {
                                LinearProgressIndicator(
                                    progress = {
                                        (currentTask.progressPercent / 100f).coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(
                            text = buildList {
                                add(statusLabel)
                                if (
                                    currentTask.phase.isNotBlank() &&
                                    currentTask.phase != currentTask.status
                                ) {
                                    add(
                                        currentTask.phase
                                            .replace('_', ' ')
                                            .lowercase()
                                            .replaceFirstChar { it.uppercase() },
                                    )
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
                                    if (currentTask.errorKind != "NONE") {
                                        Text(
                                            text = currentTask.errorKind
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

                if (currentTask.status != "CANCELING") {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when (currentTask.status) {
                                "RUNNING", "QUEUED", "SCHEDULED", "PROBING" -> {
                                    Button(
                                        onClick = { viewModel.pause(currentTask.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Filled.Pause, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.bulk_pause))
                                    }
                                    TextButton(
                                        onClick = { viewModel.cancel(currentTask.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.cancel))
                                    }
                                }
                                "PAUSED", "INTERRUPTED" -> {
                                    Button(
                                        onClick = { viewModel.resume(currentTask.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.bulk_resume))
                                    }
                                    TextButton(
                                        onClick = { showRemoveDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.ui_remove))
                                    }
                                }
                                "FAILED", "CANCELED" -> {
                                    Button(
                                        onClick = { viewModel.retry(currentTask.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.retry))
                                    }
                                    TextButton(
                                        onClick = { showRemoveDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.ui_remove))
                                    }
                                }
                                "COMPLETED" -> {
                                    if (currentTask.outputUri.isNotBlank()) {
                                        Button(
                                            onClick = ::openDownload,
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
                                    TextButton(
                                        onClick = { showRemoveDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.ui_remove))
                                    }
                                }
                            }
                        }
                    }
                }

                if (
                    currentTask.errorKind in setOf(
                        "AUTH_REQUIRED",
                        "COOKIE_INVALID",
                        "BOT_CHECK",
                        "PO_TOKEN_REQUIRED",
                    )
                ) {
                    item {
                        OutlinedButton(
                            onClick = onOpenCookieProfiles,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Filled.Cookie, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_manage_cookie_profiles))
                        }
                    }
                }

                item {
                    Column {
                        CollapsibleHeader(
                            title = stringResource(R.string.detail_details),
                            expanded = detailsExpanded,
                            reduceMotion = settings.reduceMotion,
                            onToggle = { detailsExpanded = !detailsExpanded },
                        )
                        AnimatedVisibility(
                            visible = detailsExpanded,
                            enter = fadeIn(tween(if (settings.reduceMotion) 0 else 220)) +
                                expandVertically(tween(if (settings.reduceMotion) 0 else 220)),
                            exit = fadeOut(tween(if (settings.reduceMotion) 0 else 200)) +
                                shrinkVertically(tween(if (settings.reduceMotion) 0 else 200)),
                        ) {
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
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val json = viewModel.provenanceJson(currentTask.id)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/json"
                                                putExtra(
                                                    Intent.EXTRA_SUBJECT,
                                                    currentTask.title + ".info.json",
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
                                    SettingRow(
                                        icon = Icons.Filled.Link,
                                        title = stringResource(R.string.ui_original_link),
                                        subtitle = currentTask.url,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(currentTask.url))
                                            viewModel.showMessage(
                                                resources.getString(R.string.ui_link_copied),
                                            )
                                        },
                                    )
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

                item {
                    CollapsibleHeader(
                        title = stringResource(R.string.detail_log),
                        expanded = logExpanded,
                        reduceMotion = settings.reduceMotion,
                        onToggle = { logExpanded = !logExpanded },
                        trailing = {
                            if (logExpanded) {
                                IconButton(
                                    onClick = {
                                        val text = logs.joinToString("\n") { log ->
                                            "${Formatting.dateTime(log.createdAtMillis)} " +
                                                "[${log.level}] ${log.message}"
                                        }
                                        clipboard.setText(AnnotatedString(text))
                                        viewModel.showMessage(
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
                        items(logs, key = { it.id }) { log ->
                            SelectionContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "${Formatting.dateTime(log.createdAtMillis)}" +
                                            " · ${log.level}",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = log.message,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showRemoveDialog) {
            AlertDialog(
                onDismissRequest = { showRemoveDialog = false },
                title = { Text(stringResource(R.string.ui_remove_download)) },
                text = { Text(stringResource(R.string.detail_remove_body)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.remove(currentTask.id, deleteFile = false)
                            showRemoveDialog = false
                            onBack()
                        },
                    ) {
                        Text(stringResource(R.string.ui_remove_history))
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { showRemoveDialog = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                        TextButton(
                            onClick = {
                                viewModel.remove(currentTask.id, deleteFile = true)
                                showRemoveDialog = false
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
}

@Composable
private fun CollapsibleHeader(
    title: String,
    expanded: Boolean,
    reduceMotion: Boolean,
    onToggle: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 200),
        label = "collapsibleChevron",
    )
    val stateLabel = stringResource(
        if (expanded) R.string.detail_expanded else R.string.detail_collapsed,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .semantics { stateDescription = stateLabel }
                .clickable(role = Role.Button, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.ExpandMore,
                contentDescription = null,
                modifier = Modifier.rotate(rotation),
            )
        }
        trailing()
    }
}
