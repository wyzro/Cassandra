package com.wyzro.cassandra.feature.settings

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
