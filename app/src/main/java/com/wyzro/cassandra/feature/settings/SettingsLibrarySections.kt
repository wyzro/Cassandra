package com.wyzro.cassandra.feature.settings

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.wyzro.cassandra.ui.LocalReduceMotion
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDivider
import com.wyzro.cassandra.ui.SettingListRow
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.StatusChip
import com.wyzro.cassandra.ui.icons.filled.Archive
import com.wyzro.cassandra.ui.icons.filled.Link
import com.wyzro.cassandra.ui.icons.filled.Checklist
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
    val partial = insights.partialBytes
    val retention = insights.retentionCandidates
    var showRetentionConfirm by remember { mutableStateOf(false) }
    var showMissingConfirm by remember { mutableStateOf(false) }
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
                val kept = (downloaded - reclaimable).coerceAtLeast(0)
                val total = downloaded + partial + queueEstimate
                StorageDonut(
                    kept = kept,
                    reclaimable = reclaimable,
                    partial = partial,
                    queueEstimate = queueEstimate,
                    duplicateCount = duplicateGroups.size,
                    budgetBytes = if (storageBudgetGb > 0) {
                        storageBudgetGb * 1024L * 1024L * 1024L
                    } else {
                        0L
                    },
                )
                Text(
                    stringResource(R.string.storage_scope_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (insights.queuedUnknownCount > 0) {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(
                            R.plurals.storage_unknown_sizes,
                            insights.queuedUnknownCount,
                            insights.queuedUnknownCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (insights.missingIds.isNotEmpty()) {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(
                            R.plurals.storage_missing_files,
                            insights.missingIds.size,
                            insights.missingIds.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FilledTonalButton(
                        onClick = { showMissingConfirm = true },
                    ) {
                        Text(
                            stringResource(
                                R.string.storage_remove_missing_history,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                if (storageBudgetGb > 0) {
                    val budgetBytes = storageBudgetGb * 1024L * 1024L * 1024L
                    val usedBytes = downloaded + partial + queueEstimate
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
                            Text(stringResource(R.string.duplicates_history_only), maxLines = 1)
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
                            onClick = { showRetentionConfirm = true },
                            enabled = retention.isNotEmpty(),
                            modifier = modifier,
                        ) {
                            Text(
                                stringResource(R.string.storage_apply_retention) +
                                    if (retention.isNotEmpty()) {
                                        " (${retention.size} · " +
                                            Formatting.bytes(
                                                retention.sumOf {
                                                    it.outputSizeBytes +
                                                        it.sidecarBytes
                                                },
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
    if (showMissingConfirm) {
        AlertDialog(
            onDismissRequest = { showMissingConfirm = false },
            title = {
                Text(
                    stringResource(
                        R.string.storage_remove_missing_history,
                    ),
                )
            },
            text = {
                Text(
                    androidx.compose.ui.res.pluralStringResource(
                        R.plurals.storage_missing_files,
                        insights.missingIds.size,
                        insights.missingIds.size,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMissingConfirm = false
                        insights.missingIds.forEach {
                            actions.remove(it, true)
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            R.string.storage_remove_missing_history,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showMissingConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (showRetentionConfirm) {
        AlertDialog(
            onDismissRequest = { showRetentionConfirm = false },
            title = {
                Text(stringResource(R.string.retention_confirm_title))
            },
            text = {
                Text(
                    androidx.compose.ui.res.pluralStringResource(
                        R.plurals.retention_confirm_body,
                        retention.size,
                        retention.size,
                        Formatting.bytes(
                            retention.sumOf {
                                it.outputSizeBytes + it.sidecarBytes
                            },
                        ),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRetentionConfirm = false
                        retention.forEach { actions.remove(it.id, true) }
                    },
                ) {
                    Text(stringResource(R.string.storage_apply_retention))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRetentionConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}



/**
 * Storage ring: kept, reclaimable, partial, and queue estimate as
 * restrained theme segments around the total, or the budget share
 * when a budget is set. The legend carries the same numbers as text.
 */
@Composable
private fun StorageDonut(
    kept: Long,
    reclaimable: Long,
    partial: Long,
    queueEstimate: Long,
    duplicateCount: Int,
    budgetBytes: Long,
) {
    val scheme = MaterialTheme.colorScheme
    val total = kept + reclaimable + partial + queueEstimate
    val reduceMotion = LocalReduceMotion.current
    val sweepState = remember { Animatable(0f) }
    LaunchedEffect(total, reduceMotion) {
        if (reduceMotion) {
            sweepState.snapTo(1f)
        } else {
            sweepState.snapTo(0f)
            sweepState.animateTo(1f, tween(600))
        }
    }
    val sweep = sweepState.value
    val segments = listOf(
        Triple(kept, scheme.primary, stringResource(R.string.storage_kept)),
        Triple(
            reclaimable,
            scheme.tertiary,
            stringResource(R.string.storage_reclaim),
        ),
        Triple(
            partial,
            scheme.secondary,
            stringResource(R.string.storage_partial),
        ),
        Triple(
            queueEstimate,
            scheme.outline,
            stringResource(R.string.storage_queue_estimate),
        ),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(128.dp)
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .clearAndSetSemantics { },
            ) {
                val stroke = 16.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(
                    size.width - stroke,
                    size.height - stroke,
                )
                drawArc(
                    color = scheme.surfaceContainerHighest,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke),
                )
                if (total > 0) {
                    var startAngle = -90f
                    segments.forEach { (bytes, color, _) ->
                        if (bytes <= 0) return@forEach
                        val segmentSweep =
                            360f * (bytes.toFloat() / total.toFloat()) * sweep
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = segmentSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(
                                width = stroke,
                                cap = StrokeCap.Butt,
                            ),
                        )
                        startAngle +=
                            360f * (bytes.toFloat() / total.toFloat())
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (total == 0L) {
                        "0 B"
                    } else {
                        Formatting.bytes(total)
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    if (budgetBytes > 0 && total > 0) {
                        val percent = total.toFloat() / budgetBytes.toFloat()
                        val percentText =
                            if (percent > 0f && percent < 0.01f) {
                                "<1%"
                            } else {
                                "${kotlin.math.round(percent * 100).toInt()}%"
                            }
                        percentText + " " +
                            stringResource(R.string.storage_of_budget)
                    } else {
                        stringResource(R.string.storage_total)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            segments.forEachIndexed { index, (bytes, color, label) ->
                StorageLegend(
                    color = color,
                    label = if (index == 1 && duplicateCount > 0) {
                        label + " · " + duplicateCount + " " +
                            stringResource(R.string.storage_groups)
                    } else {
                        label
                    },
                    value = when {
                        bytes == 0L -> "0 B"
                        index == 3 -> "~" + Formatting.bytes(bytes)
                        else -> Formatting.bytes(bytes)
                    },
                )
            }
        }
    }
}

@Composable
private fun StorageLegend(color: Color, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(10.dp).clip(CircleShape).background(color),
        )
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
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
            Icons.Filled.Settings to R.string.backup_includes_settings,
            Icons.Filled.Checklist to R.string.backup_includes_templates,
            Icons.Filled.Link to R.string.backup_includes_sources,
        ).forEach { (icon, label) ->
            SettingListRow(
                icon = icon,
                title = stringResource(label),
                trailing = {},
            )
        }
        SettingRow(
            icon = Icons.Filled.FileUpload,
            title = stringResource(R.string.ui_export_backup),
            chevron = false,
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
