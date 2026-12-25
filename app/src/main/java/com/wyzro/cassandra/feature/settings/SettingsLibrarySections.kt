package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.settings.AppSettings

import com.wyzro.cassandra.core.model.TaskSummary

import com.wyzro.cassandra.core.model.CookieProfileUi

import androidx.compose.runtime.MutableState

import androidx.compose.foundation.lazy.LazyListScope

import androidx.activity.compose.ManagedActivityResultLauncher

import android.content.res.Resources

import android.content.Context

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.R
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.theme.AccentChoices
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.SettingsRoute
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.StatusChip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ListItemDefaults



internal fun LazyListScope.settingsTemplatesSection(
    showDownloadsAdvanced: Boolean,
    templates: List<TemplateUi>,
    templateEditorIdState: MutableState<String?>,
    creatingTemplateState: MutableState<Boolean>,
    actions: SettingsActions,
) {
    var templateEditorId by templateEditorIdState
    var creatingTemplate by creatingTemplateState
    if (showDownloadsAdvanced) item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.ui_command_templates))
            }
            FilledTonalButton(onClick = { creatingTemplate = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_add))
            }
        }
    }
    if (showDownloadsAdvanced && templates.isEmpty()) {
        item {
            EmptyState(
                icon = Icons.Filled.Terminal,
                title = stringResource(R.string.ui_no_templates),
                message = "Create one for repeated formats, subtitles, or custom arguments.",
            )
        }
    } else if (showDownloadsAdvanced) {
        items(templates, key = { it.id }) { template ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            template.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            template.arguments.ifBlank {
                                "Saved download options"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { templateEditorId = template.id }) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.ui_edit_template))
                    }
                    IconButton(onClick = { actions.deleteTemplate(template.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.ui_delete_template))
                    }
            }
        }
    }
}

internal fun LazyListScope.settingsObservedSourcesSection(
    showDownloadsAdvanced: Boolean,
    observedSources: List<ObservedSourceUi>,
    observedEditorIdState: MutableState<String?>,
    creatingObservedState: MutableState<Boolean>,
    actions: SettingsActions,
) {
    var observedEditorId by observedEditorIdState
    var creatingObserved by creatingObservedState
    if (showDownloadsAdvanced) item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.ui_observed_sources))
            }
            FilledTonalButton(onClick = { creatingObserved = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_add))
            }
        }
        FilledTonalButton(onClick = actions.checkObservedSourcesNow,
            enabled = observedSources.any { it.enabled },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ui_check_observed_sources_now))
        }
    }
    if (showDownloadsAdvanced && observedSources.isEmpty()) {
        item {
            EmptyState(
                icon = Icons.Filled.Schedule,
                title = stringResource(R.string.ui_no_observed_sources),
                message = "The first check records existing items; later checks " +
                    "queue only new uploads.",
            )
        }
    } else if (showDownloadsAdvanced) {
        items(observedSources, key = { it.id }) { source ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                source.label,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                source.url,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        StatusChip(
                            text = if (source.enabled) "Enabled" else "Paused",
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        buildList {
                            add("every ${source.intervalMinutes / 60} hours")
                            if (source.wifiOnly) add("Wi-Fi only")
                            if (source.chargingOnly) add("charging only")
                            if (source.lastCheckedAtMillis > 0) {
                                add(
                                    "checked " +
                                        Formatting.dateTime(source.lastCheckedAtMillis),
                                )
                            } else {
                                add("baseline pending")
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (source.lastError.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            source.lastError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { observedEditorId = source.id }) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_edit))
                        }
                        FilledTonalButton(onClick = { actions.deleteObservedSource(source.id) },
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsStorageSection(
    settings: AppSettings,
    tasks: List<TaskSummary>,
    showDeleteDuplicatesState: MutableState<Boolean>,
    actions: SettingsActions,
) {
    var showDeleteDuplicates by showDeleteDuplicatesState
    val duplicateGroups = remember(tasks) {
        LibraryInsights.duplicateGroups(tasks)
    }
    val downloaded = remember(tasks) {
        LibraryInsights.downloadedBytes(tasks)
    }
    val queueEstimate = remember(tasks) {
        LibraryInsights.queuedEstimateBytes(tasks)
    }
    val reclaimable = remember(duplicateGroups) {
        duplicateGroups.sumOf { it.reclaimableBytes }
    }
    val retention = remember(tasks, settings.retentionDays) {
        LibraryInsights.retentionCandidates(
            tasks,
            settings.retentionDays,
            System.currentTimeMillis(),
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.storage_title))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StorageStat(
                label = stringResource(R.string.storage_downloaded),
                value = if (downloaded == 0L) "0 B" else Formatting.bytes(downloaded),
                modifier = Modifier.weight(1f),
            )
            StorageStat(
                label = stringResource(R.string.storage_queue_estimate),
                value = if (queueEstimate == 0L) "0 B" else Formatting.bytes(queueEstimate),
                modifier = Modifier.weight(1f),
            )
            StorageStat(
                label = stringResource(R.string.storage_reclaim),
                value = if (reclaimable == 0L) "0 B" else Formatting.bytes(reclaimable),
                modifier = Modifier.weight(1f),
            )
        }
        if (settings.storageBudgetGb > 0) {
            val budgetBytes = settings.storageBudgetGb * 1024L * 1024L * 1024L
            Text(
                stringResource(
                    R.string.storage_budget_value,
                    Formatting.bytes(downloaded),
                    Formatting.bytes(budgetBytes),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = {
                    (downloaded.toFloat() / budgetBytes.toFloat()).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (duplicateGroups.isNotEmpty()) {
            Text(
                stringResource(R.string.duplicates_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(
                    R.string.duplicates_body,
                    duplicateGroups.size,
                    Formatting.bytes(reclaimable),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            duplicateGroups.take(5).forEach { group ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        group.keep.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${group.tasks.size} copies · ${Formatting.bytes(group.reclaimableBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                        duplicateGroups.forEach { group ->
                            group.removable.forEach {
                                actions.remove(it.id, false)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text(stringResource(R.string.duplicates_keep_best), maxLines = 1)
                }
                FilledTonalButton(onClick = { showDeleteDuplicates = true },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                    tasks
                        .filter { it.status in setOf(TaskStatus.FAILED, TaskStatus.CANCELED) }
                        .forEach { actions.remove(it.id, false) }
                },
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Text(stringResource(R.string.storage_cleanup_failed), maxLines = 1)
            }
            FilledTonalButton(onClick = {
                    retention.forEach { actions.remove(it.id, false) }
                },
                enabled = retention.isNotEmpty(),
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Text(
                    stringResource(R.string.storage_apply_retention) +
                        if (retention.isNotEmpty()) " (${retention.size})" else "",
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun SettingsBackupSection(
    clearActionNameState: MutableState<String?>,
    backupExportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    backupImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    actions: SettingsActions,
) {
    var clearActionName by clearActionNameState
    SectionTitle(stringResource(R.string.ui_backup_and_data))
    SettingsGroup {
        SettingRow(
            icon = Icons.Filled.FileDownload,
            title = stringResource(R.string.ui_export_backup),
            subtitle = stringResource(R.string.ui_settings_templates_and_observed_sources_cookies),
            onClick = {
                actions.prepareBackupExport {
                    backupExportLauncher.launch("cassandra-backup.json")
                }
            },
        )
        SettingRow(
            icon = Icons.Filled.FileUpload,
            title = stringResource(R.string.ui_restore_backup),
            onClick = {
                backupImportLauncher.launch(
                    arrayOf("application/json", "text/plain", "text/*"),
                )
            },
        )
        SettingRow(
            icon = Icons.Filled.History,
            title = stringResource(R.string.ui_clear_download_history),
            subtitle = stringResource(R.string.ui_downloaded_files_are_not_deleted),
            onClick = { clearActionName = ClearAction.HISTORY.name },
        )
        SettingRow(
            icon = Icons.Filled.Terminal,
            title = stringResource(R.string.ui_clear_all_task_logs),
            onClick = { clearActionName = ClearAction.LOGS.name },
        )
        SettingRow(
            icon = Icons.Filled.Archive,
            title = stringResource(R.string.ui_clear_download_archive),
            subtitle = stringResource(R.string.ui_observed_and_archive_enabled_downloads_may_repea),
            onClick = { clearActionName = ClearAction.ARCHIVE.name },
        )
        SettingRow(
            icon = Icons.Filled.CleaningServices,
            title = stringResource(R.string.ui_clear_cache_and_finished_temporary_files),
            subtitle = stringResource(R.string.ui_partial_files_for_paused_and_active_downloads_ar),
            onClick = { clearActionName = ClearAction.TEMPORARY.name },
        )
    }
}

internal class SettingsDialogState(
    val templateEditorId: MutableState<String?>,
    val creatingTemplate: MutableState<Boolean>,
    val observedEditorId: MutableState<String?>,
    val creatingObserved: MutableState<Boolean>,
    val clearActionName: MutableState<String?>,
    val showDeleteDuplicates: MutableState<Boolean>,
    val showLicense: MutableState<Boolean>,
    val showNotices: MutableState<Boolean>,
)

