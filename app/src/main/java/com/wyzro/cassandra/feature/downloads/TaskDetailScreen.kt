package com.wyzro.cassandra.feature.downloads

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingsCard
import com.wyzro.cassandra.ui.StatusChip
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
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var showRemoveDialog by remember { mutableStateOf(false) }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ui_download_details), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ui_back),
                        )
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
                    message = "It may have been removed from history.",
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

        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = layout.pagePadding,
                vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentTask.title.ifBlank { "Untitled media" },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(8.dp))
                                StatusChip(
                                    text = currentTask.status
                                        .replace('_', ' ')
                                        .lowercase()
                                        .replaceFirstChar { it.uppercase() },
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        if (currentTask.status == "RUNNING" || currentTask.status == "QUEUED") {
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
                                add(
                                    currentTask.phase
                                        .replace('_', ' ')
                                        .lowercase()
                                        .replaceFirstChar { it.uppercase() },
                                )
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
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (currentTask.errorMessage.isNotBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            currentTask.errorMessage,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (currentTask.errorKind != "NONE") {
                                            Text(
                                                currentTask.errorKind
                                                    .replace('_', ' ')
                                                    .lowercase()
                                                    .replaceFirstChar { it.uppercase() },
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (currentTask.status) {
                        "RUNNING", "QUEUED", "SCHEDULED" -> {
                            FilledTonalButton(
                                onClick = { viewModel.pause(currentTask.id) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.bulk_pause))
                            }
                            OutlinedButton(
                                onClick = { viewModel.cancel(currentTask.id) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Cancel, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.cancel))
                            }
                        }
                        "PAUSED", "INTERRUPTED", "CANCELED" -> {
                            Button(
                                onClick = { viewModel.resume(currentTask.id) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.bulk_resume))
                            }
                            OutlinedButton(
                                onClick = { showRemoveDialog = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.ui_remove))
                            }
                        }
                        "FAILED" -> {
                            Button(
                                onClick = { viewModel.retry(currentTask.id) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.retry))
                            }
                            OutlinedButton(
                                onClick = { showRemoveDialog = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.ui_remove))
                            }
                        }
                        "COMPLETED" -> {
                            if (currentTask.outputUri.isNotBlank()) {
                                Button(
                                    onClick = {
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
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.ui_open))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = currentTask.outputMimeType.ifBlank { "*/*" }
                                            putExtra(
                                                Intent.EXTRA_STREAM,
                                                Uri.parse(currentTask.outputUri),
                                            )
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(intent, "Share download"),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.ui_share))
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Cookie, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_manage_cookie_profiles))
                    }
                }
            }

            item {
                SectionTitle(stringResource(R.string.provenance_title))
                Text(
                    stringResource(R.string.provenance_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val provenanceExportLabel = stringResource(R.string.provenance_export)
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val json = viewModel.provenanceJson(currentTask.id)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, currentTask.title + ".info.json")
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
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.provenance_export))
                }
            }

            item {
                SectionTitle(stringResource(R.string.search_source))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Link,
                        title = stringResource(R.string.ui_original_link),
                        subtitle = currentTask.url,
                        onClick = {
                            clipboard.setText(AnnotatedString(currentTask.url))
                            viewModel.showMessage(resources.getString(R.string.ui_link_copied))
                        },
                    )
                    if (currentTask.extractor.isNotBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_extractor),
                            subtitle = listOf(currentTask.extractor, currentTask.mediaId)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                        )
                    }
                    if (!spec?.playlistTitle.isNullOrBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Download,
                            title = stringResource(R.string.ui_playlist),
                            subtitle = buildString {
                                append(spec?.playlistTitle.orEmpty())
                                if ((spec?.playlistIndex ?: 0) > 0) {
                                    append(" · item ${spec?.playlistIndex}")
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
                            subtitle = Formatting.duration(spec?.durationSeconds ?: 0),
                        )
                    }
                }
            }

            item {
                SectionTitle(stringResource(R.string.download_action))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.FileDownload,
                        title = stringResource(R.string.ui_mode_and_quality),
                        subtitle = spec?.let {
                            val mode = it.options.mode.name
                                .lowercase()
                                .replaceFirstChar { char -> char.uppercase() }
                            val quality = when {
                                it.options.formatSelector.isNotBlank() ->
                                    "format ${it.options.formatSelector}"
                                it.options.mode.name == "AUDIO" ->
                                    it.options.audioFormat.uppercase()
                                else -> it.options.preset.name
                                    .replace('_', ' ')
                                    .lowercase()
                                    .replaceFirstChar { char -> char.uppercase() }
                            }
                            "$mode · $quality"
                        } ?: "Unavailable",
                    )
                    SettingRow(
                        icon = Icons.Filled.FolderOpen,
                        title = stringResource(R.string.ui_destination),
                        subtitle = when {
                            currentTask.outputName.isNotBlank() -> currentTask.outputName
                            !spec?.destinationUri.isNullOrBlank() -> "Selected folder"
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
                                "Site default or none"
                            } else {
                                "Profile no longer exists"
                            },
                        onClick = onOpenCookieProfiles,
                    )
                    SettingRow(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.ui_attempts),
                        subtitle = currentTask.attemptCount.toString(),
                    )
                    if (currentTask.scheduledAtMillis > System.currentTimeMillis()) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_scheduled_for),
                            subtitle = Formatting.dateTime(currentTask.scheduledAtMillis),
                        )
                    }
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = stringResource(R.string.ui_created),
                        subtitle = Formatting.dateTime(currentTask.createdAtMillis),
                    )
                    if (currentTask.completedAtMillis > 0) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_finished),
                            subtitle = Formatting.dateTime(currentTask.completedAtMillis),
                        )
                    }
                    if (currentTask.incognito) {
                        SettingRow(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.ui_incognito),
                            subtitle = stringResource(R.string.ui_logs_and_history_details_are_suppressed),
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        SectionTitle(
                            title = stringResource(R.string.ui_task_log),
                            subtitle = stringResource(R.string.ui_secrets_and_signed_links_are_redacted),
                        )
                    }
                    IconButton(
                        onClick = {
                            val text = logs.joinToString("\n") { log ->
                                "${Formatting.dateTime(log.createdAtMillis)} " +
                                    "[${log.level}] ${log.message}"
                            }
                            clipboard.setText(AnnotatedString(text))
                            viewModel.showMessage(resources.getString(R.string.ui_task_log_copied))
                        },
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.ui_copy_log))
                    }
                    IconButton(
                        onClick = {
                            exportLogLauncher.launch(
                                "cassandra-${currentTask.id.take(8)}-log.txt",
                            )
                        },
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.ui_export_log))
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Terminal,
                        title = stringResource(R.string.ui_no_log_entries),
                        message = if (currentTask.incognito) {
                            "Incognito downloads do not store logs."
                        } else {
                            "Engine output will appear here while the download runs."
                        },
                    )
                }
            } else {
                items(logs, key = { it.id }) { log ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    ) {
                        SelectionContainer {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "${Formatting.dateTime(log.createdAtMillis)} · ${log.level}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }

            if (currentTask.status == "COMPLETED") {
                item {
                    OutlinedButton(
                        onClick = { showRemoveDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_remove_from_history_or_delete_file))
                    }
                }
            }
        }
        }

        if (showRemoveDialog) {
            AlertDialog(
                onDismissRequest = { showRemoveDialog = false },
                title = { Text(stringResource(R.string.ui_remove_download)) },
                text = {
                    Text(
                        "Remove only the Cassandra history entry, or also delete the " +
                            "downloaded file from storage.",
                    )
                },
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
