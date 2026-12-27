package com.wyzro.cassandra.feature.settings

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.FeatureInfoRow
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDivider
import com.wyzro.cassandra.ui.SettingListRow
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.StatusChip
import com.wyzro.cassandra.ui.icons.filled.Archive
import com.wyzro.cassandra.ui.icons.filled.CleaningServices
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.FileDownload
import com.wyzro.cassandra.ui.icons.filled.FileUpload
import com.wyzro.cassandra.ui.icons.filled.History
import com.wyzro.cassandra.ui.icons.filled.Schedule
import com.wyzro.cassandra.ui.icons.filled.Terminal

/** 40dp tonal icon button that carries a section header's single action. */
@Composable
private fun SectionActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled) {
        Icon(Icons.Filled.Add, contentDescription = label)
    }
}

/** Edit and delete controls for one entry of a list; no chevron, they act in place. */
@Composable
private fun EntryActions(
    editLabel: String,
    deleteLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onEdit) {
            Icon(Icons.Filled.Edit, contentDescription = editLabel)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = deleteLabel)
        }
    }
}

internal fun LazyListScope.settingsTemplatesSection(
    showAdvanced: Boolean,
    templates: List<TemplateUi>,
    onEditTemplate: (String) -> Unit,
    onCreateTemplate: () -> Unit,
    actions: SettingsActions,
) {
    if (!showAdvanced) return
    item(key = "templates-header") {
        SectionTitle(
            stringResource(R.string.ui_command_templates),
            action = {
                SectionActionButton(
                    label = stringResource(R.string.ui_add),
                    onClick = onCreateTemplate,
                )
            },
        )
    }
    item(key = "templates-info") {
        FeatureInfoRow(
            title = stringResource(R.string.info_templates_title),
            body = stringResource(R.string.info_templates_body),
        )
    }
    if (templates.isEmpty()) {
        item(key = "templates-empty") {
            Column(modifier = Modifier.fillMaxWidth()) {
                EmptyState(
                    icon = Icons.Filled.Terminal,
                    title = stringResource(R.string.ui_no_templates),
                    message = "Create one for repeated formats, subtitles, or custom arguments.",
                )
            }
        }
    } else {
        item(key = "templates-list") {
            Column(modifier = Modifier.fillMaxWidth()) {
                templates.forEachIndexed { index, template ->
                    if (index > 0) SettingDivider()
                    // Entries have no leading icon: the name and arguments need the width.
                    SettingListRow(
                        title = template.name,
                        subtitle = template.arguments.ifBlank {
                            "Saved download options"
                        },
                        trailing = {
                            EntryActions(
                                editLabel = stringResource(R.string.ui_edit_template),
                                deleteLabel = stringResource(R.string.ui_delete_template),
                                onEdit = { onEditTemplate(template.id) },
                                onDelete = { actions.deleteTemplate(template.id) },
                            )
                        },
                    )
                }
            }
        }
    }
}

internal fun LazyListScope.settingsObservedSourcesSection(
    showAdvanced: Boolean,
    observedSources: List<ObservedSourceUi>,
    onEditObservedSource: (String) -> Unit,
    onCreateObservedSource: () -> Unit,
    actions: SettingsActions,
) {
    if (!showAdvanced) return
    item(key = "observed-header") {
        val checkLabel = stringResource(R.string.ui_check_observed_sources_now)
        SectionTitle(
            stringResource(R.string.ui_observed_sources),
            action = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // List-level actions live in the header: check every source, add a source.
                    FilledTonalIconButton(
                        onClick = actions.checkObservedSourcesNow,
                        enabled = observedSources.any { it.enabled },
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = checkLabel)
                    }
                    SectionActionButton(
                        label = stringResource(R.string.ui_add),
                        onClick = onCreateObservedSource,
                    )
                }
            },
        )
    }
    item(key = "observed-info") {
        FeatureInfoRow(
            title = stringResource(R.string.info_observed_title),
            body = stringResource(R.string.info_observed_body),
        )
    }
    if (observedSources.isEmpty()) {
        item(key = "observed-empty") {
            Column(modifier = Modifier.fillMaxWidth()) {
                EmptyState(
                    icon = Icons.Filled.Schedule,
                    title = stringResource(R.string.ui_no_observed_sources),
                    message = "The first check records existing items; later checks " +
                        "queue only new uploads.",
                )
            }
        }
    } else {
        item(key = "observed-list") {
            Column(modifier = Modifier.fillMaxWidth()) {
                observedSources.forEachIndexed { index, source ->
                    if (index > 0) SettingDivider()
                    ObservedSourceEntry(
                        source = source,
                        onEdit = { onEditObservedSource(source.id) },
                        onDelete = { actions.deleteObservedSource(source.id) },
                    )
                }
            }
        }
    }
}

/** One watched source: name and address, status and schedule, then the last error if any. */
@Composable
private fun ObservedSourceEntry(
    source: ObservedSourceUi,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingListRow(
            title = source.label,
            subtitle = source.url,
            trailing = {
                EntryActions(
                    editLabel = stringResource(R.string.ui_edit),
                    deleteLabel = stringResource(R.string.ui_delete),
                    onEdit = onEdit,
                    onDelete = onDelete,
                )
            },
        )
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(
                    text = if (source.enabled) "Enabled" else "Paused",
                )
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
            }
            if (source.lastError.isNotBlank()) {
                Text(
                    source.lastError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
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
        SectionTitle(stringResource(R.string.storage_usage))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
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
                val kept = (downloaded - reclaimable).coerceAtLeast(0)
                val total = downloaded + queueEstimate
                if (total == 0L) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                }
                if (total > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        StorageSegment(kept, total, MaterialTheme.colorScheme.primary)
                        StorageSegment(reclaimable, total, MaterialTheme.colorScheme.tertiary)
                        StorageSegment(queueEstimate, total, MaterialTheme.colorScheme.secondary)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StorageLegend(
                            MaterialTheme.colorScheme.primary,
                            stringResource(R.string.storage_kept),
                            Modifier.weight(1f),
                        )
                        StorageLegend(
                            MaterialTheme.colorScheme.tertiary,
                            stringResource(R.string.storage_reclaim),
                            Modifier.weight(1f),
                        )
                        StorageLegend(
                            MaterialTheme.colorScheme.secondary,
                            stringResource(R.string.storage_queue_estimate),
                            Modifier.weight(1f),
                        )
                    }
                }
                if (storageBudgetGb > 0) {
                    val budgetBytes = storageBudgetGb * 1024L * 1024L * 1024L
                    val usedBytes = downloaded + queueEstimate
                    val fraction = (usedBytes.toFloat() / budgetBytes.toFloat()).coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                stringResource(
                                    R.string.storage_budget_value,
                                    Formatting.bytes(usedBytes),
                                    Formatting.bytes(budgetBytes),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                when {
                                    fraction > 0f && fraction < 0.01f -> "<1%"
                                    else -> "${kotlin.math.round(fraction * 100).toInt()}%"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            if (usedBytes <= budgetBytes) {
                                stringResource(
                                    R.string.storage_budget_left,
                                    Formatting.bytes(budgetBytes - usedBytes),
                                )
                            } else {
                                stringResource(
                                    R.string.storage_budget_over,
                                    Formatting.bytes(usedBytes - budgetBytes),
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (usedBytes > budgetBytes) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }
            }
        }
        if (duplicateGroups.isNotEmpty()) {
            SectionTitle(
                stringResource(R.string.duplicates_title),
                subtitle = androidx.compose.ui.res.pluralStringResource(
                    R.plurals.duplicates_body,
                    duplicateGroups.size,
                    duplicateGroups.size,
                    Formatting.bytes(reclaimable),
                ),
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                FeatureInfoRow(
                    title = stringResource(R.string.info_duplicates_title),
                    body = stringResource(R.string.info_duplicates_body),
                )
                duplicateGroups.take(5).forEachIndexed { index, group ->
                    if (index > 0) SettingDivider()
                    SettingListRow(
                        icon = Icons.Filled.ContentCopy,
                        title = group.keep.title,
                        subtitle = androidx.compose.ui.res.pluralStringResource(
                            R.plurals.duplicate_copies,
                            group.tasks.size,
                            group.tasks.size,
                            Formatting.bytes(group.reclaimableBytes),
                        ),
                        trailing = {},
                    )
                }
                SettingActions {
                    action { modifier ->
                        FilledTonalButton(
                            onClick = {
                                duplicateGroups.forEach { group ->
                                    group.removable.forEach {
                                        actions.remove(it.id, false)
                                    }
                                }
                            },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.duplicates_keep_best), maxLines = 1)
                        }
                    }
                    action { modifier ->
                        FilledTonalButton(
                            onClick = onShowDeleteDuplicates,
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                        }
                    }
                }
            }
        }
        if (insights.failedIds.isNotEmpty() || retention.isNotEmpty()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingActions {
                    action { modifier ->
                        FilledTonalButton(
                            onClick = {
                                insights.failedIds.forEach { actions.remove(it, false) }
                            },
                            enabled = insights.failedIds.isNotEmpty(),
                            modifier = modifier,
                        ) {
                            Text(
                                stringResource(R.string.storage_cleanup_failed) +
                                    if (insights.failedIds.isNotEmpty()) {
                                        " (${insights.failedIds.size})"
                                    } else {
                                        ""
                                    },
                                maxLines = 1,
                            )
                        }
                    }
                    action { modifier ->
                        FilledTonalButton(
                            onClick = {
                                retention.forEach { actions.remove(it.id, false) }
                            },
                            enabled = retention.isNotEmpty(),
                            modifier = modifier,
                        ) {
                            Text(
                                stringResource(R.string.storage_apply_retention) +
                                    if (retention.isNotEmpty()) {
                                        " (${retention.size} · " +
                                            Formatting.bytes(
                                                retention.sumOf { it.outputSizeBytes },
                                            ) + ")"
                                    } else {
                                        ""
                                    },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun androidx.compose.foundation.layout.RowScope.StorageSegment(
    bytes: Long,
    total: Long,
    color: Color,
) {
    if (bytes <= 0) return
    Box(
        modifier = Modifier
            .weight((bytes.toFloat() / total.toFloat()).coerceAtLeast(0.01f))
            .height(10.dp)
            .background(color),
    )
}

@Composable
private fun StorageLegend(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(8.dp).clip(CircleShape).background(color),
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SettingsBackupSection(
    backupExportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    backupImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    actions: SettingsActions,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        listOf(
            R.string.backup_includes_settings,
            R.string.backup_includes_templates,
            R.string.backup_includes_sources,
        ).forEach { label ->
            SettingListRow(
                icon = Icons.Filled.Check,
                title = stringResource(label),
                trailing = {},
            )
        }
        SettingRow(
            icon = Icons.Filled.FileUpload,
            title = stringResource(R.string.ui_export_backup),
            chevron = false,
            subtitle = stringResource(R.string.ui_settings_templates_and_observed_sources_cookies),
            onClick = {
                actions.prepareBackupExport {
                    backupExportLauncher.launch("cassandra-backup.json")
                }
            },
        )
        SettingRow(
            icon = Icons.Filled.FileDownload,
            title = stringResource(R.string.ui_restore_backup),
            chevron = false,
            onClick = {
                backupImportLauncher.launch(
                    arrayOf("application/json", "text/plain", "text/*"),
                )
            },
        )
    }
}

@Composable
internal fun SettingsCleanupSection(
    onClearAction: (ClearAction) -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_section_cleanup))
    Column(modifier = Modifier.fillMaxWidth()) {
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
