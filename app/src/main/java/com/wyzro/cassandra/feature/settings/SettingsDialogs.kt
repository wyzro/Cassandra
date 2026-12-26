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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.theme.AccentChoices
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.SettingsRoute
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.ElevatedCard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SettingRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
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
internal fun TemplateEditorDialog(
    template: TemplateUi?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.model.CookieProfileUi>,
    onDismiss: () -> Unit,
    onSave: (name: String, arguments: String, options: DownloadOptions) -> Unit,
) {
    var name by rememberSaveable(template?.id) { mutableStateOf(template?.name.orEmpty()) }
    var arguments by remember(template?.id) {
        mutableStateOf(template?.arguments.orEmpty())
    }
    var options by rememberSaveable(template?.id, stateSaver = DownloadOptionsSaver) {
        mutableStateOf(
            template?.options ?: initialOptions,
        )
    }

    val argumentsError = Arguments.validateCustomArgumentText(arguments)
        ?: Arguments.validateOptions(options)
    FullScreenEditorDialog(
        title = if (template == null) "New template" else "Edit template",
        onDismiss = onDismiss,
        saveEnabled = name.isNotBlank() && argumentsError == null,
        onSave = { onSave(name.trim(), arguments.trim(), options) },
    ) {
        OptionTextField(
            label = stringResource(R.string.ui_template_name),
            value = name,
            onValueChange = { name = it },
        )
        OptionTextField(
            label = stringResource(R.string.ui_custom_yt_dlp_arguments),
            value = arguments,
            onValueChange = { arguments = it },
            supportingText = argumentsError
                ?: "Only supported yt-dlp options can be used here.",
            singleLine = false,
            isError = argumentsError != null,
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
        )
    }
}

@Composable
internal fun ObservedSourceEditorDialog(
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
    var label by rememberSaveable(source?.id) { mutableStateOf(source?.label.orEmpty()) }
    var url by rememberSaveable(source?.id) { mutableStateOf(source?.url.orEmpty()) }
    var intervalMinutes by rememberSaveable(source?.id) {
        mutableStateOf(source?.intervalMinutes ?: 360L)
    }
    var wifiOnly by rememberSaveable(source?.id) { mutableStateOf(source?.wifiOnly ?: true) }
    var chargingOnly by rememberSaveable(source?.id) {
        mutableStateOf(source?.chargingOnly ?: false)
    }
    var enabled by rememberSaveable(source?.id) { mutableStateOf(source?.enabled ?: true) }
    var options by rememberSaveable(source?.id, stateSaver = DownloadOptionsSaver) {
        mutableStateOf(
            source?.options ?: initialOptions,
        )
    }
    val valid = Urls.isSupportedInput(url.trim()) &&
        Arguments.validateOptions(options) == null

    FullScreenEditorDialog(
        title = if (source == null) "Observe source" else "Edit observed source",
        onDismiss = onDismiss,
        saveEnabled = valid,
        onSave = {
            onSave(
                label.trim(),
                url.trim(),
                options.copy(downloadArchive = true),
                intervalMinutes,
                wifiOnly,
                chargingOnly,
                enabled,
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
            placeholder = "Channel or playlist name",
        )
        OptionTextField(
            label = stringResource(R.string.ui_playlist_channel_or_media_url),
            value = url,
            onValueChange = { url = it },
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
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
        )
        EditorSwitch(
            title = stringResource(R.string.ui_enabled),
            checked = enabled,
            onCheckedChange = { enabled = it },
        )
        EditorSwitch(
            title = stringResource(R.string.wifi_only),
            checked = wifiOnly,
            onCheckedChange = { wifiOnly = it },
        )
        EditorSwitch(
            title = stringResource(R.string.charging_only),
            checked = chargingOnly,
            onCheckedChange = { chargingOnly = it },
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = { template ->
                options = options.applyTemplate(template)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullScreenEditorDialog(
    title: String,
    onDismiss: () -> Unit,
    saveEnabled: Boolean,
    onSave: () -> Unit,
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
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.ui_close_editor),
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = onSave,
                            enabled = saveEnabled,
                        ) {
                            Text(stringResource(R.string.ui_save))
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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                content()
                Spacer(Modifier.height(24.dp))
            }
            }
        }
    }
}

@Composable
internal fun EditorSwitch(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (subtitle.isBlank()) {
            null
        } else {
            { Text(subtitle) }
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) },
    )
}

@Composable
internal fun SettingsDialogsHost(
    settings: AppSettings,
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
    var templateEditorId by state.templateEditorId
    var creatingTemplate by state.creatingTemplate
    var observedEditorId by state.observedEditorId
    var creatingObserved by state.creatingObserved
    var clearActionName by state.clearActionName
    var showDeleteDuplicates by state.showDeleteDuplicates
    var showLicense by state.showLicense
    var showNotices by state.showNotices
    val templateEditor = templates.firstOrNull { it.id == templateEditorId }
    if (creatingTemplate || templateEditor != null) {
        TemplateEditorDialog(
            template = templateEditor,
            initialOptions = settings.defaultOptions,
            cookieProfiles = cookieProfiles,
            onDismiss = {
                creatingTemplate = false
                templateEditorId = null
            },
            onSave = { name, arguments, options ->
                actions.saveTemplate(
                    templateEditor?.id,
                    name,
                    arguments,
                    options,
                )
                creatingTemplate = false
                templateEditorId = null
            },
        )
    }

    val observedEditor = observedSources.firstOrNull { it.id == observedEditorId }
    if (creatingObserved || observedEditor != null) {
        ObservedSourceEditorDialog(
            source = observedEditor,
            initialOptions = settings.defaultOptions,
            cookieProfiles = cookieProfiles,
            templates = templates,
            onDismiss = {
                creatingObserved = false
                observedEditorId = null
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
                creatingObserved = false
                observedEditorId = null
            },
        )
    }

    if (showDeleteDuplicates) {
        DeleteDuplicatesDialog(
            insightsFlow = insightsFlow,
            onDismiss = { showDeleteDuplicates = false },
            onConfirm = { groups ->
                groups.forEach { group ->
                    group.removable.forEach { actions.remove(it.id, true) }
                }
                showDeleteDuplicates = false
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
            onDismissRequest = { clearActionName = null },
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
                        clearActionName = null
                    },
                ) {
                    Text(stringResource(R.string.bulk_clear_selection))
                }
            },
            dismissButton = {
                TextButton(onClick = { clearActionName = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showLicense) {
        AlertDialog(
            onDismissRequest = { showLicense = false },
            title = {
                Text(
                    stringResource(R.string.about_license) + " · " +
                        stringResource(R.string.about_license_value),
                )
            },
            text = { Text(stringResource(R.string.about_license_body)) },
            confirmButton = {
                TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(
                                        "https://github.com/wyzro/Cassandra/blob/main/LICENSE",
                                    ),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.about_license_open))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLicense = false }) {
                    Text(stringResource(R.string.ui_close))
                }
            },
        )
    }

    if (showNotices) {
        AlertDialog(
            onDismissRequest = { showNotices = false },
            title = { Text(stringResource(R.string.ui_third_party_notices)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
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
            },
            confirmButton = {
                TextButton(onClick = { showNotices = false }) {
                    Text(stringResource(R.string.ui_close))
                }
            },
        )
    }
}

internal class SettingsLaunchers(
    val destination: ManagedActivityResultLauncher<Uri?, Uri?>,
    val backupExport: ManagedActivityResultLauncher<String, Uri?>,
    val backupImport: ManagedActivityResultLauncher<Array<String>, Uri?>,
)

@Composable
internal fun rememberSettingsLaunchers(
    context: Context,
    resources: Resources,
    destinationTargetState: MutableState<String>,
    actions: SettingsActions,
): SettingsLaunchers {
    var destinationTarget by destinationTargetState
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

        val backupImportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) actions.importBackupFrom(uri.toString())
        }
    return SettingsLaunchers(destinationLauncher, backupExportLauncher, backupImportLauncher)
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
