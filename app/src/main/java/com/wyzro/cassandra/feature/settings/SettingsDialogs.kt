package com.wyzro.cassandra.feature.settings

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.feature.options.allConfigFields
import com.wyzro.cassandra.feature.options.modifiedFieldCount
import com.wyzro.cassandra.ui.ConfigFieldDefault
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SettingRow

/** One destination picker row plus its optional reset row. */
@Composable
internal fun DestinationRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    resetTitle: String?,
    onPick: () -> Unit,
    onReset: () -> Unit,
) {
    SettingRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        onClick = onPick,
    )
    if (resetTitle != null) {
        SettingRow(
            icon = Icons.Filled.Refresh,
            title = resetTitle,
            onClick = onReset,
        )
    }
}

@Composable
internal fun TemplateEditorPage(
    template: TemplateUi?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.model.CookieProfileUi>,
    onDismiss: () -> Unit,
    onSave: (name: String, arguments: String, options: DownloadOptions) -> Unit,
) {
    val initialName = template?.name.orEmpty()
    val initialArguments = template?.arguments.orEmpty()
    val initialEditorOptions = template?.options ?: initialOptions
    // Keyed by the stored baseline and reset on close, so a
    // discarded draft cannot resurrect on the next open.
    var name by rememberSaveable(template?.id, initialName) {
        mutableStateOf(initialName)
    }
    var arguments by rememberSaveable(template?.id, initialArguments) {
        mutableStateOf(initialArguments)
    }
    var options by rememberSaveable(
        template?.id,
        initialEditorOptions,
        stateSaver = DownloadOptionsSaver,
    ) {
        mutableStateOf(initialEditorOptions)
    }
    fun resetDraft() {
        name = initialName
        arguments = initialArguments
        options = initialEditorOptions
    }
    val argumentsError = Arguments.validateCustomArgumentText(arguments)
    val optionsError = Arguments.validateFormOptions(options)
    val validationError = when {
        name.isBlank() -> androidx.compose.ui.res.stringResource(
            R.string.config_name_required,
        )
        argumentsError != null -> argumentsError
        else -> optionsError
    }
    FullScreenEditorPage(
        title = if (template == null) "New template" else "Edit template",
        onDismiss = {
            resetDraft()
            onDismiss()
        },
        dirty = name != initialName ||
            arguments != initialArguments ||
            options != initialEditorOptions,
        // Modified state is judged against this template's stored
        // baseline, the same baseline dirty and reset use.
        modifiedCount = modifiedFieldCount(
            allConfigFields,
            initialEditorOptions,
            options,
        ),
        validationError = validationError,
        onReset = { resetDraft() },
        saveEnabled = validationError == null,
        onSave = {
            val savedName = name.trim()
            val savedArguments = arguments.trim()
            val savedOptions = options
            resetDraft()
            onSave(savedName, savedArguments, savedOptions)
        },
    ) {
        OptionTextField(
            label = stringResource(R.string.ui_template_name),
            value = name,
            onValueChange = { name = it },
            autoCorrectEnabled = true,
            fieldDefault = ConfigFieldDefault(
                text = initialName.ifBlank {
                    stringResource(R.string.config_value_empty)
                },
                modified = name != initialName,
                onReset = { name = initialName },
            ),
        )
        OptionTextField(
            label = stringResource(R.string.ui_custom_yt_dlp_arguments),
            value = arguments,
            onValueChange = { arguments = it },
            supportingText = argumentsError
                ?: "Only supported yt-dlp options can be used here.",
            singleLine = false,
            isError = argumentsError != null,
            fieldDefault = ConfigFieldDefault(
                text = if (initialArguments.isBlank()) {
                    stringResource(R.string.config_value_empty)
                } else {
                    stringResource(R.string.config_value_hidden)
                },
                modified = arguments != initialArguments,
                onReset = { arguments = initialArguments },
            ),
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
            defaultOptions = initialEditorOptions,
        )
    }
}

@Composable
internal fun ObservedSourceEditorPage(
    source: ObservedSourceUi?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.model.CookieProfileUi>,
    templates: List<TemplateUi>,
    onDismiss: () -> Unit,
    onSave: (
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) -> Unit,
) {
    val initialLabel = source?.label.orEmpty()
    val initialUrl = source?.url.orEmpty()
    val initialInterval = source?.intervalMinutes ?: 360L
    val initialWifiOnly = source?.wifiOnly ?: true
    val initialChargingOnly = source?.chargingOnly ?: false
    val initialEnabled = source?.enabled ?: true
    val initialEditorOptions = source?.options ?: initialOptions
    var label by rememberSaveable(source?.id, initialLabel) {
        mutableStateOf(initialLabel)
    }
    var url by rememberSaveable(source?.id, initialUrl) {
        mutableStateOf(initialUrl)
    }
    var intervalMinutes by rememberSaveable(source?.id, initialInterval) {
        mutableLongStateOf(initialInterval)
    }
    var wifiOnly by rememberSaveable(source?.id, initialWifiOnly) {
        mutableStateOf(initialWifiOnly)
    }
    var chargingOnly by rememberSaveable(source?.id, initialChargingOnly) {
        mutableStateOf(initialChargingOnly)
    }
    var enabled by rememberSaveable(source?.id, initialEnabled) {
        mutableStateOf(initialEnabled)
    }
    var options by rememberSaveable(
        source?.id,
        initialEditorOptions,
        stateSaver = DownloadOptionsSaver,
    ) {
        mutableStateOf(initialEditorOptions)
    }
    fun resetDraft() {
        label = initialLabel
        url = initialUrl
        intervalMinutes = initialInterval
        wifiOnly = initialWifiOnly
        chargingOnly = initialChargingOnly
        enabled = initialEnabled
        options = initialEditorOptions
    }
    val optionsError = Arguments.validateFormOptions(options)
    val validationError = when {
        !Urls.isSupportedInput(url.trim()) ->
            androidx.compose.ui.res.stringResource(R.string.config_url_invalid)
        else -> optionsError
    }
    val valid = validationError == null

    FullScreenEditorPage(
        title = if (source == null) "Observe source" else "Edit observed source",
        onDismiss = {
            resetDraft()
            onDismiss()
        },
        dirty = label != initialLabel || url != initialUrl ||
            intervalMinutes != initialInterval || wifiOnly != initialWifiOnly ||
            chargingOnly != initialChargingOnly || enabled != initialEnabled ||
            options != initialEditorOptions,
        modifiedCount = modifiedFieldCount(
            allConfigFields,
            initialEditorOptions,
            options,
        ),
        validationError = validationError,
        onReset = { resetDraft() },
        saveEnabled = valid,
        onSave = {
            val savedLabel = label.trim()
            val savedUrl = url.trim()
            val savedOptions = options.copy(downloadArchive = true)
            val savedInterval = intervalMinutes
            val savedWifiOnly = wifiOnly
            val savedChargingOnly = chargingOnly
            val savedEnabled = enabled
            resetDraft()
            onSave(
                savedLabel,
                savedUrl,
                savedOptions,
                savedInterval,
                savedWifiOnly,
                savedChargingOnly,
                savedEnabled,
            )
        },
    ) {
        Text(
            "The first successful check records existing items as a baseline. " +
                "Later checks queue only new items.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OptionTextField(
            label = stringResource(R.string.ui_name),
            value = label,
            onValueChange = { label = it },
            autoCorrectEnabled = true,
            placeholder = "Channel or playlist name",
            fieldDefault = ConfigFieldDefault(
                text = initialLabel.ifBlank {
                    stringResource(R.string.config_value_empty)
                },
                modified = label != initialLabel,
                onReset = { label = initialLabel },
            ),
        )
        OptionTextField(
            label = stringResource(R.string.ui_playlist_channel_or_media_url),
            value = url,
            onValueChange = { url = it },
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
            isError = url.isNotBlank() && !Urls.isSupportedInput(url.trim()),
            fieldDefault = ConfigFieldDefault(
                // A stored source address may be signed; never echo
                // it back as the default value.
                text = if (initialUrl.isBlank()) {
                    stringResource(R.string.config_value_empty)
                } else {
                    stringResource(R.string.config_value_hidden)
                },
                modified = url != initialUrl,
                onReset = { url = initialUrl },
            ),
        )
        DropdownField(
            label = stringResource(R.string.ui_check_interval),
            value = intervalMinutes,
            options = listOf(60L, 180L, 360L, 720L, 1440L),
            optionLabel = { minutes ->
                when (minutes) {
                    60L -> "Every hour"
                    1440L -> "Every day"
                    else -> "Every ${minutes / 60} hours"
                }
            },
            onValueChange = { intervalMinutes = it },
            fieldDefault = ConfigFieldDefault(
                text = when (initialInterval) {
                    60L -> "Every hour"
                    1440L -> "Every day"
                    else -> "Every ${initialInterval / 60} hours"
                },
                modified = intervalMinutes != initialInterval,
                onReset = { intervalMinutes = initialInterval },
            ),
        )
        EditorSwitch(
            title = stringResource(R.string.ui_enabled),
            checked = enabled,
            onCheckedChange = { enabled = it },
            defaultChecked = initialEnabled,
        )
        EditorSwitch(
            title = stringResource(R.string.wifi_only),
            checked = wifiOnly,
            onCheckedChange = { wifiOnly = it },
            defaultChecked = initialWifiOnly,
        )
        EditorSwitch(
            title = stringResource(R.string.charging_only),
            checked = chargingOnly,
            onCheckedChange = { chargingOnly = it },
            defaultChecked = initialChargingOnly,
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = { template ->
                val candidate = options.applyTemplate(template)
                if (Arguments.validateFormOptions(candidate) == null) {
                    options = candidate
                }
            },
            defaultOptions = initialEditorOptions,
        )
    }
}

@Composable
internal fun FullScreenEditorPage(
    title: String,
    onDismiss: () -> Unit,
    saveEnabled: Boolean,
    onSave: () -> Unit,
    dirty: Boolean = false,
    modifiedCount: Int = 0,
    validationError: String? = null,
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    ConfigPopup(
        title = title,
        subtitle = stringResource(R.string.settings_advanced),
        dirty = dirty,
        modifiedCount = modifiedCount,
        validationError = validationError,
        saveEnabled = saveEnabled,
        onReset = onReset,
        onCancel = onDismiss,
        onSave = onSave,
        content = content,
    )
}

@Composable
internal fun EditorSwitch(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    defaultChecked: Boolean = checked,
) {
    Column {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (subtitle.isBlank()) {
            null
        } else {
            { Text(subtitle) }
        },
        trailingContent = {
            // The row exposes the switch semantics; clearing the thumb's
            // own semantics avoids a second TalkBack stop.
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    )
    com.wyzro.cassandra.ui.ConfigFieldMeta(
        label = title,
        explicit = ConfigFieldDefault(
            text = stringResource(
                if (defaultChecked) {
                    R.string.config_value_on
                } else {
                    R.string.config_value_off
                },
            ),
            modified = checked != defaultChecked,
            onReset = { onCheckedChange(defaultChecked) },
        ),
    )
    }
}

@Composable
internal fun SettingsDialogsHost(
    defaultOptions: DownloadOptions,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    observedSources: List<ObservedSourceUi>,
    context: Context,
    insightsFlow: kotlinx.coroutines.flow.StateFlow<
        com.wyzro.cassandra.feature.downloads.StorageInsights,
        >,
    clearAction: ClearAction?,
    state: SettingsDialogState,
    actions: SettingsActions,
) {
    val templateEditorId = state.templateEditorId
    val creatingTemplate = state.creatingTemplate
    val observedEditorId = state.observedEditorId
    val creatingObserved = state.creatingObserved
    val showDeleteDuplicates = state.showDeleteDuplicates
    val showLicense = state.showLicense
    val showNotices = state.showNotices
    val templateEditor = templates.firstOrNull { it.id == templateEditorId }
    if (creatingTemplate || templateEditor != null) {
        TemplateEditorPage(
            template = templateEditor,
            initialOptions = defaultOptions,
            cookieProfiles = cookieProfiles,
            onDismiss = {
                state.onCreatingTemplateChange(false)
                state.onTemplateEditorIdChange(null)
            },
            onSave = { name, arguments, options ->
                actions.saveTemplate(
                    templateEditor?.id,
                    name,
                    arguments,
                    options,
                )
                state.onCreatingTemplateChange(false)
                state.onTemplateEditorIdChange(null)
            },
        )
    }

    val observedEditor = observedSources.firstOrNull { it.id == observedEditorId }
    if (creatingObserved || observedEditor != null) {
        ObservedSourceEditorPage(
            source = observedEditor,
            initialOptions = defaultOptions,
            cookieProfiles = cookieProfiles,
            templates = templates,
            onDismiss = {
                state.onCreatingObservedChange(false)
                state.onObservedEditorIdChange(null)
            },
            onSave = { label, url, options, interval, wifiOnly, chargingOnly, enabled ->
                actions.saveObservedSource(
                    observedEditor?.id,
                    label,
                    url,
                    options,
                    interval,
                    wifiOnly,
                    chargingOnly,
                    enabled,
                )
                state.onCreatingObservedChange(false)
                state.onObservedEditorIdChange(null)
            },
        )
    }

    if (showDeleteDuplicates) {
        DeleteDuplicatesDialog(
            insightsFlow = insightsFlow,
            onDismiss = { state.onShowDeleteDuplicatesChange(false) },
            onConfirm = { groups ->
                groups.forEach { group ->
                    group.removable.forEach { actions.remove(it.id, true) }
                }
                state.onShowDeleteDuplicatesChange(false)
            },
        )
    }

    clearAction?.let { action ->
        val title = when (action) {
            ClearAction.HISTORY -> "Clear download history?"
            ClearAction.LOGS -> "Clear all task logs?"
            ClearAction.ARCHIVE -> "Clear download archive?"
            ClearAction.TEMPORARY -> "Clear cache and temporary files?"
        }
        val message = when (action) {
            ClearAction.HISTORY -> "Finished entries will be removed. Files stay in storage."
            ClearAction.LOGS -> "Stored engine output for every task will be removed."
            ClearAction.ARCHIVE -> "Previously downloaded items may be queued again."
            ClearAction.TEMPORARY ->
                "Cache and finished temporary files will be removed. Active and paused " +
                    "partial downloads are kept."
        }
        AlertDialog(
            onDismissRequest = { state.onClearActionNameChange(null) },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                        when (action) {
                            ClearAction.HISTORY -> actions.clearHistory()
                            ClearAction.LOGS -> actions.clearLogs()
                            ClearAction.ARCHIVE -> actions.clearDownloadArchive()
                            ClearAction.TEMPORARY -> actions.clearTemporaryFiles()
                        }
                        state.onClearActionNameChange(null)
                    },
                ) {
                    Text(stringResource(R.string.bulk_clear_selection))
                }
            },
            dismissButton = {
                TextButton(onClick = { state.onClearActionNameChange(null) }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showLicense) {
        SettingsInfoPage(
            title = stringResource(R.string.about_license) + " · " +
                stringResource(R.string.about_license_value),
            onDismiss = { state.onShowLicenseChange(false) },
            actionLabel = stringResource(R.string.about_license_open),
            onAction = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            "https://github.com/wyzro/Cassandra/blob/main/LICENSE"
                                .toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        ) {
            Text(stringResource(R.string.about_license_body))
        }
    }

    if (showNotices) {
        SettingsInfoPage(
            title = stringResource(R.string.ui_third_party_notices),
            onDismiss = { state.onShowNoticesChange(false) },
        ) {
            Text(
                "Cassandra includes or uses the following open-source components. " +
                    "Each component remains under its own license.",
            )
            listOf(
                "yt-dlp — Unlicense",
                "youtubedl-android — GPL-3.0",
                "FFmpeg — LGPL/GPL components depending on build configuration",
                "aria2 — GPL-2.0-or-later",
                "Python — Python Software Foundation License",
                "QuickJS — MIT",
                "AndroidX and Jetpack Compose — Apache-2.0",
                "Kotlin and kotlinx libraries — Apache-2.0",
                "Coil — Apache-2.0",
                "Jackson, Commons IO, and Commons Compress — Apache-2.0",
            ).forEach { notice ->
                Text("• $notice", style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "Source code and license texts are available from each project. " +
                    "Cassandra source is available under GPL-3.0.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsInfoPage(
    title: String,
    onDismiss: () -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                PageTopBar(
                    title = title,
                    subtitle = stringResource(R.string.ui_about),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.ui_back),
                            )
                        }
                    },
                    actions = {
                        if (actionLabel != null && onAction != null) {
                            TextButton(onClick = onAction) {
                                Text(actionLabel)
                            }
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    content()
                }
            }
        }
    }
}

internal class SettingsLaunchers(
    val destination: ManagedActivityResultLauncher<Uri?, Uri?>,
    val backupExport: ManagedActivityResultLauncher<String, Uri?>,
    val backupImport: ManagedActivityResultLauncher<Array<String>, Uri?>,
    val diagnosticsExport: ManagedActivityResultLauncher<String, Uri?>,
)

@Composable
internal fun rememberSettingsLaunchers(
    context: Context,
    resources: Resources,
    destinationTarget: String,
    actions: SettingsActions,
): SettingsLaunchers {
        val destinationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                }
                val label = DocumentFile.fromTreeUri(context, uri)?.name
                    ?: uri.lastPathSegment
                    ?: "Selected folder"
                actions.updateSettings {
                    when (destinationTarget) {
                        "video" -> it.copy(
                            videoDestinationUri = uri.toString(),
                            videoDestinationLabel = label,
                        )
                        "audio" -> it.copy(
                            audioDestinationUri = uri.toString(),
                            audioDestinationLabel = label,
                        )
                        else -> it.copy(
                            destinationUri = uri.toString(),
                            destinationLabel = label,
                        )
                    }
                }
                actions.showMessage(resources.getString(R.string.ui_download_folder_updated))
            }
        }

        val backupExportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            actions.writePendingBackup(uri?.toString())
        }

        val diagnosticsExportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            actions.writePendingDiagnostics(uri?.toString())
        }

        val backupImportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) actions.importBackupFrom(uri.toString())
        }
    return SettingsLaunchers(
        destinationLauncher,
        backupExportLauncher,
        backupImportLauncher,
        diagnosticsExportLauncher,
    )
}

@Composable
private fun DeleteDuplicatesDialog(
    insightsFlow: kotlinx.coroutines.flow.StateFlow<
        com.wyzro.cassandra.feature.downloads.StorageInsights,
        >,
    onDismiss: () -> Unit,
    onConfirm: (List<com.wyzro.cassandra.core.util.DuplicateGroup>) -> Unit,
) {
    val insights by insightsFlow.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.duplicates_confirm_title)) },
        text = { Text(stringResource(R.string.duplicates_confirm_body)) },
        confirmButton = {
            TextButton(onClick = { onConfirm(insights.duplicateGroups) }) {
                Text(stringResource(R.string.duplicates_delete_others))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
