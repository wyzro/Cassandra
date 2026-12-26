package com.wyzro.cassandra.feature.settings

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.launch

internal fun LazyListScope.settingsTemplatesSection(
    showDownloadsAdvanced: Boolean,
    templates: List<TemplateUi>,
    onEditTemplate: (String) -> Unit,
    onCreateTemplate: () -> Unit,
    actions: SettingsActions,
) {
    if (showDownloadsAdvanced) item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.ui_command_templates))
            }
            FilledTonalButton(onClick = onCreateTemplate) {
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
                    IconButton(onClick = { onEditTemplate(template.id) }) {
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
    onEditObservedSource: (String) -> Unit,
    onCreateObservedSource: () -> Unit,
    actions: SettingsActions,
) {
    if (showDownloadsAdvanced) item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.ui_observed_sources))
            }
            FilledTonalButton(onClick = onCreateObservedSource) {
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
                        FilledTonalButton(onClick = { onEditObservedSource(source.id) }) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_edit))
                        }
                        FilledTonalButton(onClick = { actions.deleteObservedSource(source.id) }) {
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
    storageBudgetGb: Int,
    insightsFlow: kotlinx.coroutines.flow.StateFlow<
        com.wyzro.cassandra.feature.downloads.StorageInsights,
        >,
    onShowDeleteDuplicates: () -> Unit,
    actions: SettingsActions,
) {
    val insights by insightsFlow.collectAsStateWithLifecycle()
    val duplicateGroups = insights.duplicateGroups
    val downloaded = insights.downloadedBytes
    val queueEstimate = insights.queuedEstimateBytes
    val reclaimable = insights.reclaimableBytes
    val retention = insights.retentionCandidates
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
        if (storageBudgetGb > 0) {
            val budgetBytes = storageBudgetGb * 1024L * 1024L * 1024L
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
                FilledTonalButton(onClick = onShowDeleteDuplicates,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                    insights.failedIds.forEach { actions.remove(it, false) }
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
    onClearAction: (ClearAction) -> Unit,
    backupExportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    backupImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    actions: SettingsActions,
) {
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
            onClick = { onClearAction(ClearAction.HISTORY) },
        )
        SettingRow(
            icon = Icons.Filled.Terminal,
            title = stringResource(R.string.ui_clear_all_task_logs),
            onClick = { onClearAction(ClearAction.LOGS) },
        )
        SettingRow(
            icon = Icons.Filled.Archive,
            title = stringResource(R.string.ui_clear_download_archive),
            subtitle = stringResource(R.string.ui_observed_and_archive_enabled_downloads_may_repea),
            onClick = { onClearAction(ClearAction.ARCHIVE) },
        )
        SettingRow(
            icon = Icons.Filled.CleaningServices,
            title = stringResource(R.string.ui_clear_cache_and_finished_temporary_files),
            subtitle = stringResource(R.string.ui_partial_files_for_paused_and_active_downloads_ar),
            onClick = { onClearAction(ClearAction.TEMPORARY) },
        )
    }
}

internal class SettingsDialogState(
    val templateEditorId: String?,
    val onTemplateEditorIdChange: (String?) -> Unit,
    val creatingTemplate: Boolean,
    val onCreatingTemplateChange: (Boolean) -> Unit,
    val observedEditorId: String?,
    val onObservedEditorIdChange: (String?) -> Unit,
    val creatingObserved: Boolean,
    val onCreatingObservedChange: (Boolean) -> Unit,
    val onClearActionNameChange: (String?) -> Unit,
    val showDeleteDuplicates: Boolean,
    val onShowDeleteDuplicatesChange: (Boolean) -> Unit,
    val showLicense: Boolean,
    val onShowLicenseChange: (Boolean) -> Unit,
    val showNotices: Boolean,
    val onShowNoticesChange: (Boolean) -> Unit,
)
