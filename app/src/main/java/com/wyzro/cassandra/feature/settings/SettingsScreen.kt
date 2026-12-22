package com.wyzro.cassandra.feature.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.documentfile.provider.DocumentFile
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.engine.EngineState
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.update.AppUpdater
import com.wyzro.cassandra.core.update.UpdateInfo
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsCard
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

private enum class SettingsCategory(
    val label: String,
    val subtitle: String,
) {
    DOWNLOADS("Downloads", "Folder, defaults, queue, network"),
    APPEARANCE("Appearance", "Theme, dynamic color, cards"),
    PRIVACY("Privacy", "Incognito, clipboard, notifications, screen"),
    ACCOUNTS("Accounts", "Cookie profiles and saved sessions"),
    ENGINE("Engine", "yt-dlp version and updates"),
    AUTOMATION("Automation", "Templates and observed sources"),
    DATA("Backup and data", "Storage, cleanup, backup, history"),
    ABOUT("About", "Version, storage, notices"),
}

private enum class ClearAction {
    HISTORY,
    LOGS,
    ARCHIVE,
    TEMPORARY,
}

private data class SeedColorChoice(
    val name: String,
    val argb: Long,
    val color: Color,
)

private val seedColors = listOf(
    SeedColorChoice("Violet", 0xFF6750A4, Color(0xFF6750A4)),
    SeedColorChoice("Teal", 0xFF006A63, Color(0xFF006A63)),
    SeedColorChoice("Blue", 0xFF315FA8, Color(0xFF315FA8)),
    SeedColorChoice("Rose", 0xFF9C4368, Color(0xFF9C4368)),
    SeedColorChoice("Amber", 0xFF8A5A00, Color(0xFF8A5A00)),
)


@Composable
private fun categoryLabel(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.cat_downloads
        SettingsCategory.APPEARANCE -> R.string.ui_appearance
        SettingsCategory.PRIVACY -> R.string.ui_privacy
        SettingsCategory.ACCOUNTS -> R.string.ui_accounts
        SettingsCategory.ENGINE -> R.string.cat_engine
        SettingsCategory.AUTOMATION -> R.string.cat_automation
        SettingsCategory.DATA -> R.string.ui_backup_and_data
        SettingsCategory.ABOUT -> R.string.ui_about
    },
)

@Composable
private fun categorySubtitle(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.cat_downloads_sub
        SettingsCategory.APPEARANCE -> R.string.cat_appearance_sub
        SettingsCategory.PRIVACY -> R.string.cat_privacy_sub
        SettingsCategory.ACCOUNTS -> R.string.cat_accounts_sub
        SettingsCategory.ENGINE -> R.string.cat_engine_sub
        SettingsCategory.AUTOMATION -> R.string.cat_automation_sub
        SettingsCategory.DATA -> R.string.cat_data_sub
        SettingsCategory.ABOUT -> R.string.cat_about_sub
    },
)

@Composable
private fun StorageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun PaletteSwatch(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: CassandraViewModel,
    onOpenCookieProfiles: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val templates by viewModel.templates.collectAsState()
    val observedSources by viewModel.observedSources.collectAsState()
    val engineState by viewModel.engineState.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var defaultOptions by remember(settings.defaultOptions) {
        mutableStateOf(settings.defaultOptions)
    }
    var showDefaultOptions by remember { mutableStateOf(false) }
    var templateEditor by remember { mutableStateOf<CommandTemplateEntity?>(null) }
    var creatingTemplate by remember { mutableStateOf(false) }
    var observedEditor by remember { mutableStateOf<ObservedSourceEntity?>(null) }
    var creatingObserved by remember { mutableStateOf(false) }
    var clearAction by remember { mutableStateOf<ClearAction?>(null) }
    var showDeleteDuplicates by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showNotices by remember { mutableStateOf(false) }
    var pendingBackupText by remember { mutableStateOf<String?>(null) }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = SettingsCategory.entries.firstOrNull { it.name == selectedCategoryName }
    BackHandler(enabled = selectedCategory != null) { selectedCategoryName = null }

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
            viewModel.updateSettings {
                it.copy(
                    destinationUri = uri.toString(),
                    destinationLabel = label,
                    firstRunComplete = true,
                )
            }
            viewModel.showMessage(resources.getString(R.string.ui_download_folder_updated))
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = pendingBackupText
        pendingBackupText = null
        if (uri != null && text != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "w")
                            ?.bufferedWriter()
                            ?.use { it.write(text) }
                            ?: error("Could not open the backup file.")
                    }
                }.onSuccess {
                    viewModel.showMessage(resources.getString(R.string.ui_backup_exported_without_cookie_profiles))
                }.onFailure { error ->
                    viewModel.showMessage(error.message ?: "Backup export failed.")
                }
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()
                }
                if (text.isBlank()) {
                    viewModel.showMessage(resources.getString(R.string.ui_the_selected_backup_file_is_empty))
                } else {
                    viewModel.importBackup(text)
                }
            }
        }
    }

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.1.0" }
    }
    val availableBytes = remember(context) {
        val directory = context.getExternalFilesDir(null) ?: context.filesDir
        directory.usableSpace
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        selectedCategory?.let { categoryLabel(it) } ?: stringResource(R.string.cat_settings),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    if (selectedCategory != null) {
                        IconButton(onClick = { selectedCategoryName = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ui_back_to_settings_categories))
                        }
                    }
                },
            )
        },
    ) { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = layout.pagePadding,
                vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectedCategory == null) item {
                SettingsCard {
                    SettingsCategory.entries.forEach { category ->
                        SettingRow(
                            icon = when (category) {
                                SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                                SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                                SettingsCategory.PRIVACY -> Icons.Filled.Lock
                                SettingsCategory.ACCOUNTS -> Icons.Filled.Cookie
                                SettingsCategory.ENGINE -> Icons.Filled.Engineering
                                SettingsCategory.AUTOMATION -> Icons.Filled.Schedule
                                SettingsCategory.DATA -> Icons.Filled.Archive
                                SettingsCategory.ABOUT -> Icons.Filled.Info
                            },
                            title = categoryLabel(category),
                            subtitle = categorySubtitle(category),
                            onClick = { selectedCategoryName = category.name },
                        )
                    }
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SectionTitle(stringResource(R.string.nav_downloads))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.FolderOpen,
                        title = stringResource(R.string.ui_download_folder),
                        subtitle = settings.destinationLabel,
                        onClick = { destinationLauncher.launch(null) },
                    )
                    if (settings.destinationUri.isNotBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Refresh,
                            title = stringResource(R.string.ui_use_download_cassandra),
                            subtitle = stringResource(R.string.ui_reset_to_the_default_mediastore_folder),
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(
                                        destinationUri = "",
                                        destinationLabel = "Download/Cassandra",
                                        firstRunComplete = true,
                                    )
                                }
                            },
                        )
                    }
                    SettingRow(
                        icon = Icons.Filled.Download,
                        title = stringResource(R.string.ui_default_download_options),
                        subtitle = stringResource(R.string.ui_mode_quality_subtitles_metadata_network_and_cust),
                        value = if (showDefaultOptions) "Hide" else "Edit",
                        onClick = { showDefaultOptions = !showDefaultOptions },
                    )
                }
                if (showDefaultOptions) {
                    Spacer(Modifier.height(12.dp))
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            DownloadOptionsEditor(
                                options = defaultOptions,
                                onOptionsChange = { defaultOptions = it },
                                cookieProfiles = cookieProfiles,
                                templates = templates,
                                onApplyTemplate = { template ->
                                    val templateOptions = template.optionsJson
                                        .takeIf { it.isNotBlank() }
                                        ?.let {
                                            runCatching {
                                                Json.decodeFromString<DownloadOptions>(it)
                                            }.getOrNull()
                                        }
                                    defaultOptions = (templateOptions ?: defaultOptions).copy(
                                        customArguments = template.arguments,
                                    )
                                },
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(
                                    onClick = { defaultOptions = DownloadOptions() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.ui_reset))
                                }
                                Button(
                                    onClick = {
                                        viewModel.updateSettings {
                                            it.copy(
                                                defaultOptions = defaultOptions,
                                                firstRunComplete = true,
                                            )
                                        }
                                        viewModel.showMessage(resources.getString(R.string.ui_default_options_saved))
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.ui_save_defaults))
                                }
                            }
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        DropdownField(
                            label = stringResource(R.string.ui_quick_download_quality),
                            value = runCatching {
                                QualityPreset.valueOf(settings.quickDownloadPreset)
                            }.getOrDefault(QualityPreset.BEST),
                            options = QualityPreset.entries
                                .filter { it != QualityPreset.CUSTOM_FORMAT },
                            optionLabel = { preset ->
                                preset.name
                                    .replace('_', ' ')
                                    .lowercase()
                                    .replaceFirstChar { it.uppercase() }
                            },
                            onValueChange = { preset ->
                                viewModel.updateSettings {
                                    it.copy(quickDownloadPreset = preset.name)
                                }
                            },
                        )
                    }
                    SettingSwitch(
                        icon = Icons.Filled.Bolt,
                        title = stringResource(R.string.ui_ask_before_quick_download),
                        subtitle = stringResource(R.string.ui_show_format_choices_when_another_app_shares_a_li),
                        checked = settings.askBeforeQuickDownload,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(askBeforeQuickDownload = checked)
                            }
                        },
                    )
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            "Concurrent downloads: ${settings.maxConcurrentDownloads}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            stringResource(R.string.ui_higher_values_can_slow_each_download_and_increas),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = settings.maxConcurrentDownloads.toFloat(),
                            onValueChange = { value ->
                                viewModel.updateSettings {
                                    it.copy(
                                        maxConcurrentDownloads = value.toInt().coerceIn(1, 5),
                                    )
                                }
                            },
                            valueRange = 1f..5f,
                            steps = 3,
                        )
                    }
                    SettingSwitch(
                        icon = Icons.Filled.Wifi,
                        title = stringResource(R.string.ui_wi_fi_only_by_default),
                        subtitle = stringResource(R.string.ui_new_downloads_wait_for_an_unmetered_wi_fi_connec),
                        checked = settings.wifiOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(wifiOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.BatteryChargingFull,
                        title = stringResource(R.string.ui_charging_only_by_default),
                        subtitle = stringResource(R.string.ui_new_downloads_wait_until_the_device_is_charging),
                        checked = settings.chargingOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(chargingOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Link,
                        title = stringResource(R.string.ui_allow_metered_networks),
                        subtitle = stringResource(R.string.ui_allow_mobile_data_and_metered_wi_fi_unless_wi_fi),
                        checked = settings.meteredAllowed,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(meteredAllowed = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.ui_automatic_retry),
                        subtitle = stringResource(R.string.ui_retry_temporary_network_and_server_failures_with),
                        checked = settings.autoRetry,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(autoRetry = checked) }
                        },
                    )
                    if (settings.autoRetry) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 18.dp,
                                vertical = 14.dp,
                            ),
                        ) {
                            DropdownField(
                                label = stringResource(R.string.ui_maximum_automatic_retries),
                                value = settings.maxAutoRetries,
                                options = listOf(1, 2, 3, 5, 8, 10),
                                optionLabel = { it.toString() },
                                onValueChange = { value ->
                                    viewModel.updateSettings {
                                        it.copy(maxAutoRetries = value)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsCard {
                    SettingSwitch(
                        icon = Icons.Filled.Wifi,
                        title = stringResource(R.string.settings_auto_wifi_heavy),
                        subtitle = stringResource(R.string.settings_auto_wifi_heavy_sub),
                        checked = settings.autoWifiForHeavy,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(autoWifiForHeavy = checked) }
                        },
                    )
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        DropdownField(
                            label = stringResource(R.string.settings_storage_budget),
                            value = settings.storageBudgetGb,
                            options = listOf(0, 2, 5, 10, 20, 50, 100),
                            optionLabel = { it.toString() },
                            onValueChange = { value ->
                                viewModel.updateSettings { it.copy(storageBudgetGb = value) }
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                        DropdownField(
                            label = stringResource(R.string.settings_retention),
                            value = settings.retentionDays,
                            options = listOf(0, 7, 30, 90, 180, 365),
                            optionLabel = { it.toString() },
                            onValueChange = { value ->
                                viewModel.updateSettings { it.copy(retentionDays = value) }
                            },
                        )
                    }
                }
            }

            if (selectedCategory == SettingsCategory.APPEARANCE) item {
                SectionTitle(stringResource(R.string.ui_appearance))
                SettingsCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        var language by remember { mutableStateOf(AppLanguage.current(context)) }
                        val languageLabels = mapOf(
                            "system" to stringResource(R.string.language_system),
                            "en" to stringResource(R.string.language_english),
                            "in" to stringResource(R.string.language_indonesian),
                        )
                        DropdownField(
                            label = stringResource(R.string.language),
                            value = language,
                            options = languageLabels.keys.toList(),
                            optionLabel = { languageLabels.getValue(it) },
                            onValueChange = { selected ->
                                language = selected
                                AppLanguage.set(context, selected)
                                (context as? android.app.Activity)?.recreate()
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                        DropdownField(
                            label = stringResource(R.string.ui_theme),
                            value = settings.themeMode,
                            options = ThemeMode.entries,
                            optionLabel = { mode ->
                                mode.name
                                    .lowercase()
                                    .replaceFirstChar { it.uppercase() }
                            },
                            onValueChange = { mode ->
                                viewModel.updateSettings { it.copy(themeMode = mode) }
                            },
                        )
                    }
                    SettingSwitch(
                        icon = Icons.Filled.Palette,
                        title = stringResource(R.string.ui_dynamic_color),
                        subtitle = stringResource(R.string.ui_material_you_wallpaper_colors_on_android_12_olde),
                        checked = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(dynamicColor = checked) }
                        },
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                "Dynamic palette preview"
                            } else {
                                "Palette preview"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PaletteSwatch("Primary", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Modifier.weight(1f))
                            PaletteSwatch("Secondary", MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary, Modifier.weight(1f))
                            PaletteSwatch("Tertiary", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PaletteSwatch("Primary container", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.weight(1f))
                            PaletteSwatch("Surface", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                    }
                    if (!settings.dynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 18.dp,
                                vertical = 14.dp,
                            ),
                        ) {
                            Text(
                                stringResource(R.string.ui_seed_color),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                seedColors.forEach { choice ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(choice.color)
                                                .clickable {
                                                    viewModel.updateSettings {
                                                        it.copy(seedColorArgb = choice.argb)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (settings.seedColorArgb == choice.argb) {
                                                Text(
                                                    "✓",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            choice.name,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    SettingSwitch(
                        icon = Icons.Filled.DarkMode,
                        title = stringResource(R.string.ui_compact_download_cards),
                        subtitle = stringResource(R.string.ui_show_more_queue_items_on_screen),
                        checked = settings.compactCards,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(compactCards = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Visibility,
                        title = stringResource(R.string.ui_show_thumbnails),
                        subtitle = stringResource(R.string.ui_load_media_artwork_in_home_and_downloads),
                        checked = settings.showThumbnails,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(showThumbnails = checked) }
                        },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.APPEARANCE) item {
                SettingsCard {
                    SettingSwitch(
                        icon = Icons.Filled.Subtitles,
                        title = stringResource(R.string.a11y_caption_first),
                        subtitle = stringResource(R.string.a11y_caption_first_sub),
                        checked = settings.captionFirst,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(captionFirst = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Visibility,
                        title = stringResource(R.string.a11y_high_contrast),
                        subtitle = stringResource(R.string.a11y_high_contrast_sub),
                        checked = settings.highContrast,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(highContrast = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.a11y_reduce_motion),
                        subtitle = stringResource(R.string.a11y_reduce_motion_sub),
                        checked = settings.reduceMotion,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(reduceMotion = checked) }
                        },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.PRIVACY) item {
                SectionTitle(stringResource(R.string.ui_privacy))
                SettingsCard {
                    SettingSwitch(
                        icon = Icons.Filled.VisibilityOff,
                        title = stringResource(R.string.ui_incognito_downloads),
                        subtitle = stringResource(R.string.ui_suppress_stored_logs_thumbnails_and_finished_his),
                        checked = settings.incognito,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(incognito = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Link,
                        title = stringResource(R.string.ui_clipboard_link_suggestions),
                        subtitle = stringResource(R.string.ui_check_the_clipboard_only_while_home_is_open),
                        checked = settings.clipboardSuggestions,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(clipboardSuggestions = checked)
                            }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Notifications,
                        title = stringResource(R.string.ui_download_notifications),
                        subtitle = stringResource(R.string.ui_progress_completion_failure_pause_and_cancel_act),
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(notificationsEnabled = checked)
                            }
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.Notifications,
                        title = stringResource(R.string.ui_system_notification_settings),
                        subtitle = stringResource(R.string.ui_manage_cassandra_notification_channels_and_permi),
                        onClick = {
                            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            } else {
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}"),
                                )
                            }
                            runCatching { context.startActivity(intent) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.ui_secure_screen),
                        subtitle = stringResource(R.string.ui_block_screenshots_and_hide_cassandra_in_recent_a),
                        checked = settings.secureScreen,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(secureScreen = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.History,
                        title = stringResource(R.string.ui_keep_download_history),
                        subtitle = stringResource(R.string.ui_turning_this_off_clears_finished_history_now),
                        checked = settings.keepHistory,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(keepHistory = checked) }
                            if (!checked) viewModel.clearHistory()
                        },
                    )
                    if (settings.keepHistory) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 18.dp,
                                vertical = 14.dp,
                            ),
                        ) {
                            DropdownField(
                                label = stringResource(R.string.ui_history_limit),
                                value = settings.historyLimit,
                                options = listOf(100, 250, 500, 1000, 5000),
                                optionLabel = { "$it items" },
                                onValueChange = { value ->
                                    viewModel.updateSettings {
                                        it.copy(historyLimit = value)
                                    }
                                },
                            )
                        }
                    }
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        DropdownField(
                            label = stringResource(R.string.ui_log_retention),
                            value = settings.logRetentionDays,
                            options = listOf(1, 3, 7, 14, 30, 90),
                            optionLabel = { "$it days" },
                            onValueChange = { value ->
                                viewModel.updateSettings {
                                    it.copy(logRetentionDays = value)
                                }
                            },
                        )
                    }
                }
            }

            if (selectedCategory == SettingsCategory.ACCOUNTS) item {
                SectionTitle(stringResource(R.string.ui_accounts))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Cookie,
                        title = stringResource(R.string.ui_cookie_profiles),
                        subtitle = if (cookieProfiles.isEmpty()) {
                            "No saved sessions"
                        } else {
                            "${cookieProfiles.size} encrypted profile" +
                                if (cookieProfiles.size == 1) "" else "s"
                        },
                        onClick = onOpenCookieProfiles,
                    )
                }
            }

            if (selectedCategory == SettingsCategory.ENGINE) item {
                SectionTitle(stringResource(R.string.ui_download_engine))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Engineering,
                        title = stringResource(R.string.ui_yt_dlp),
                        subtitle = buildList {
                            add(
                                settings.engineVersion.ifBlank {
                                    "Bundled version will appear after initialization"
                                },
                            )
                            add(
                                when (engineState) {
                                    EngineState.NOT_INITIALIZED -> "Not initialized"
                                    EngineState.INITIALIZING -> "Initializing"
                                    EngineState.READY -> "Ready"
                                    EngineState.FAILED -> "Initialization failed"
                                },
                            )
                            if (settings.engineLastCheckedMillis > 0) {
                                add(
                                    "checked " +
                                        Formatting.dateTime(settings.engineLastCheckedMillis),
                                )
                            }
                        }.joinToString(" · "),
                    )
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        DropdownField(
                            label = stringResource(R.string.ui_update_channel),
                            value = settings.updateChannel,
                            options = UpdateChannel.entries,
                            optionLabel = { channel ->
                                channel.name
                                    .lowercase()
                                    .replaceFirstChar { it.uppercase() }
                            },
                            onValueChange = { channel ->
                                viewModel.updateSettings {
                                    it.copy(updateChannel = channel)
                                }
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.ui_nightly_receives_extractor_fixes_sooner_stable_c),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.ui_check_for_engine_updates),
                        subtitle = stringResource(R.string.ui_check_once_per_day_while_connected),
                        checked = settings.autoCheckEngineUpdates,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(autoCheckEngineUpdates = checked)
                            }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Bolt,
                        title = stringResource(R.string.ui_update_engine_automatically),
                        subtitle = stringResource(R.string.ui_apply_updates_only_when_no_download_is_active),
                        checked = settings.autoUpdateEngine,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(autoUpdateEngine = checked)
                            }
                        },
                    )
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::initializeEngine,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_initialize))
                        }
                        Button(
                            onClick = viewModel::updateEngine,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_update_now))
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.AUTOMATION) item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        SectionTitle(
                            title = stringResource(R.string.ui_command_templates),
                            subtitle = stringResource(R.string.ui_reusable_typed_options_and_validated_yt_dlp_argu),
                        )
                    }
                    FilledTonalButton(onClick = { creatingTemplate = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_add))
                    }
                }
            }
            if (selectedCategory == SettingsCategory.AUTOMATION && templates.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Terminal,
                        title = stringResource(R.string.ui_no_templates),
                        message = "Create one for repeated formats, subtitles, or custom arguments.",
                    )
                }
            } else if (selectedCategory == SettingsCategory.AUTOMATION) {
                items(templates, key = { it.id }) { template ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    template.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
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
                            IconButton(onClick = { templateEditor = template }) {
                                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.ui_edit_template))
                            }
                            IconButton(onClick = { viewModel.deleteTemplate(template.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.ui_delete_template))
                            }
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.AUTOMATION) item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        SectionTitle(
                            title = stringResource(R.string.ui_observed_sources),
                            subtitle = stringResource(R.string.ui_watch_playlists_or_channels_for_new_items),
                        )
                    }
                    FilledTonalButton(onClick = { creatingObserved = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_add))
                    }
                }
                OutlinedButton(
                    onClick = viewModel::checkObservedSourcesNow,
                    enabled = observedSources.any { it.enabled },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_check_observed_sources_now))
                }
            }
            if (selectedCategory == SettingsCategory.AUTOMATION && observedSources.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Schedule,
                        title = stringResource(R.string.ui_no_observed_sources),
                        message = "The first check records existing items; later checks " +
                            "queue only new uploads.",
                    )
                }
            } else if (selectedCategory == SettingsCategory.AUTOMATION) {
                items(observedSources, key = { it.id }) { source ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        source.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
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
                                OutlinedButton(onClick = { observedEditor = source }) {
                                    Icon(Icons.Filled.Edit, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.ui_edit))
                                }
                                OutlinedButton(
                                    onClick = { viewModel.deleteObservedSource(source.id) },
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

            if (selectedCategory == SettingsCategory.DATA) item {
                val duplicateGroups = LibraryInsights.duplicateGroups(tasks)
                val downloaded = LibraryInsights.downloadedBytes(tasks)
                val queueEstimate = LibraryInsights.queuedEstimateBytes(tasks)
                val reclaimable = duplicateGroups.sumOf { it.reclaimableBytes }
                val retention = LibraryInsights.retentionCandidates(
                    tasks,
                    settings.retentionDays,
                    System.currentTimeMillis(),
                )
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
                            fontWeight = FontWeight.SemiBold,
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
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${group.tasks.size} copies · ${Formatting.bytes(group.reclaimableBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    duplicateGroups.forEach { group ->
                                        group.removable.forEach {
                                            viewModel.remove(it.id, deleteFile = false)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Text(stringResource(R.string.duplicates_keep_best), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showDeleteDuplicates = true },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                tasks
                                    .filter { it.status in setOf("FAILED", "CANCELED") }
                                    .forEach { viewModel.remove(it.id, deleteFile = false) }
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(stringResource(R.string.storage_cleanup_failed), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                retention.forEach { viewModel.remove(it.id, deleteFile = false) }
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

            if (selectedCategory == SettingsCategory.DATA) item {
                SectionTitle(stringResource(R.string.ui_backup_and_data))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.FileDownload,
                        title = stringResource(R.string.ui_export_backup),
                        subtitle = stringResource(R.string.ui_settings_templates_and_observed_sources_cookies),
                        onClick = {
                            scope.launch {
                                pendingBackupText = viewModel.exportBackup()
                                backupExportLauncher.launch("cassandra-backup.json")
                            }
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.FileUpload,
                        title = stringResource(R.string.ui_restore_backup),
                        subtitle = stringResource(R.string.ui_import_a_json_backup),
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
                        onClick = { clearAction = ClearAction.HISTORY },
                    )
                    SettingRow(
                        icon = Icons.Filled.Terminal,
                        title = stringResource(R.string.ui_clear_all_task_logs),
                        subtitle = stringResource(R.string.ui_remove_stored_engine_output),
                        onClick = { clearAction = ClearAction.LOGS },
                    )
                    SettingRow(
                        icon = Icons.Filled.Archive,
                        title = stringResource(R.string.ui_clear_download_archive),
                        subtitle = stringResource(R.string.ui_observed_and_archive_enabled_downloads_may_repea),
                        onClick = { clearAction = ClearAction.ARCHIVE },
                    )
                    SettingRow(
                        icon = Icons.Filled.CleaningServices,
                        title = stringResource(R.string.ui_clear_cache_and_finished_temporary_files),
                        subtitle = stringResource(R.string.ui_partial_files_for_paused_and_active_downloads_ar),
                        onClick = { clearAction = ClearAction.TEMPORARY },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.ABOUT) item {
                SectionTitle(stringResource(R.string.ui_about))
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = "Cassandra $appVersion",
                        subtitle = stringResource(R.string.ui_powered_by_yt_dlp_ffmpeg_quickjs),
                        onClick = { showAbout = true },
                    )
                    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
                    var updateStatus by remember { mutableStateOf<String?>(null) }
                    var updateProgress by remember { mutableStateOf<Float?>(null) }
                    val latestMessage = stringResource(R.string.update_latest)
                    val failedMessage = stringResource(R.string.update_failed)
                    SettingRow(
                        icon = Icons.Filled.SystemUpdate,
                        title = stringResource(R.string.update_check),
                        subtitle = updateStatus ?: "Cassandra $appVersion",
                        onClick = {
                            updateStatus = null
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        AppUpdater.checkForUpdate(appVersion)
                                    }
                                }.onSuccess { info ->
                                    updateInfo = info
                                    if (info == null) updateStatus = latestMessage
                                }.onFailure {
                                    updateStatus = failedMessage
                                }
                            }
                        },
                    )
                    updateInfo?.let { info ->
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                stringResource(R.string.update_available, info.version),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (info.notes.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    info.notes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            updateProgress?.let { progress ->
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            if (!AppUpdater.canInstall(context)) {
                                OutlinedButton(
                                    onClick = {
                                        context.startActivity(
                                            AppUpdater.installPermissionIntent(context),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text(stringResource(R.string.update_allow_install))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            val apk = withContext(Dispatchers.IO) {
                                                AppUpdater.downloadApk(context, info) { progress ->
                                                    updateProgress = progress
                                                }
                                            }
                                            context.startActivity(
                                                AppUpdater.installIntent(context, apk),
                                            )
                                        }.onFailure {
                                            updateStatus = failedMessage
                                        }
                                        updateProgress = null
                                    }
                                },
                                enabled = updateProgress == null,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(stringResource(R.string.update_download_install))
                            }
                        }
                    }
                    SettingRow(
                        icon = Icons.Filled.Person,
                        title = stringResource(R.string.created_by),
                    )
                    SettingRow(
                        icon = Icons.Filled.Storage,
                        title = stringResource(R.string.ui_available_storage),
                        subtitle = Formatting.bytes(availableBytes),
                    )
                    SettingRow(
                        icon = Icons.Filled.Settings,
                        title = stringResource(R.string.ui_third_party_notices),
                        subtitle = stringResource(R.string.ui_yt_dlp_ffmpeg_aria2_python_quickjs_and_androidx),
                        onClick = { showNotices = true },
                    )
                }
            }
        }
        }
    }

    if (creatingTemplate || templateEditor != null) {
        TemplateEditorDialog(
            template = templateEditor,
            initialOptions = settings.defaultOptions,
            cookieProfiles = cookieProfiles,
            onDismiss = {
                creatingTemplate = false
                templateEditor = null
            },
            onSave = { name, arguments, options ->
                viewModel.saveTemplate(
                    id = templateEditor?.id,
                    name = name,
                    arguments = arguments,
                    options = options,
                )
                creatingTemplate = false
                templateEditor = null
            },
        )
    }

    if (creatingObserved || observedEditor != null) {
        ObservedSourceEditorDialog(
            source = observedEditor,
            initialOptions = settings.defaultOptions,
            cookieProfiles = cookieProfiles,
            templates = templates,
            onDismiss = {
                creatingObserved = false
                observedEditor = null
            },
            onSave = { label, url, options, interval, wifiOnly, chargingOnly, enabled ->
                viewModel.saveObservedSource(
                    id = observedEditor?.id,
                    label = label,
                    url = url,
                    options = options,
                    intervalMinutes = interval,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    enabled = enabled,
                )
                creatingObserved = false
                observedEditor = null
            },
        )
    }

    if (showDeleteDuplicates) {
        AlertDialog(
            onDismissRequest = { showDeleteDuplicates = false },
            title = { Text(stringResource(R.string.duplicates_confirm_title)) },
            text = { Text(stringResource(R.string.duplicates_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        LibraryInsights.duplicateGroups(tasks).forEach { group ->
                            group.removable.forEach {
                                viewModel.remove(it.id, deleteFile = true)
                            }
                        }
                        showDeleteDuplicates = false
                    },
                ) { Text(stringResource(R.string.duplicates_delete_others)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDuplicates = false }) {
                    Text(stringResource(R.string.cancel))
                }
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
            onDismissRequest = { clearAction = null },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (action) {
                            ClearAction.HISTORY -> viewModel.clearHistory()
                            ClearAction.LOGS -> viewModel.clearLogs()
                            ClearAction.ARCHIVE -> viewModel.clearDownloadArchive()
                            ClearAction.TEMPORARY -> viewModel.clearTemporaryFiles()
                        }
                        clearAction = null
                    },
                ) {
                    Text(stringResource(R.string.bulk_clear_selection))
                }
            },
            dismissButton = {
                TextButton(onClick = { clearAction = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("Cassandra $appVersion") },
            text = {
                Text(
                    "Cassandra is a native Android media downloader powered by yt-dlp. " +
                        "It is free software licensed under GPL-3.0.\n\n" +
                        "Only download media you have the right to save. Cassandra does " +
                        "not bypass DRM or paywalls.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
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

@Composable
private fun TemplateEditorDialog(
    template: CommandTemplateEntity?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.data.CookieProfileEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, arguments: String, options: DownloadOptions) -> Unit,
) {
    var name by remember(template?.id) { mutableStateOf(template?.name.orEmpty()) }
    var arguments by remember(template?.id) {
        mutableStateOf(template?.arguments.orEmpty())
    }
    var options by remember(template?.id) {
        mutableStateOf(
            template?.optionsJson
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                ?: initialOptions,
        )
    }

    FullScreenEditorDialog(
        title = if (template == null) "New template" else "Edit template",
        onDismiss = onDismiss,
        saveEnabled = name.isNotBlank(),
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
            supportingText = "Dangerous options such as --exec and arbitrary downloader " +
                "paths are blocked.",
            singleLine = false,
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
        )
    }
}

@Composable
private fun ObservedSourceEditorDialog(
    source: ObservedSourceEntity?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.data.CookieProfileEntity>,
    templates: List<CommandTemplateEntity>,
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
    var label by remember(source?.id) { mutableStateOf(source?.label.orEmpty()) }
    var url by remember(source?.id) { mutableStateOf(source?.url.orEmpty()) }
    var intervalMinutes by remember(source?.id) {
        mutableStateOf(source?.intervalMinutes ?: 360L)
    }
    var wifiOnly by remember(source?.id) { mutableStateOf(source?.wifiOnly ?: true) }
    var chargingOnly by remember(source?.id) {
        mutableStateOf(source?.chargingOnly ?: false)
    }
    var enabled by remember(source?.id) { mutableStateOf(source?.enabled ?: true) }
    var options by remember(source?.id) {
        mutableStateOf(
            source?.optionsJson
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                ?: initialOptions,
        )
    }
    val valid = Urls.isSupportedInput(url.trim())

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
            subtitle = stringResource(R.string.ui_check_this_source_in_the_background),
            checked = enabled,
            onCheckedChange = { enabled = it },
        )
        EditorSwitch(
            title = stringResource(R.string.wifi_only),
            subtitle = stringResource(R.string.ui_queue_new_items_only_for_wi_fi_downloads),
            checked = wifiOnly,
            onCheckedChange = { wifiOnly = it },
        )
        EditorSwitch(
            title = stringResource(R.string.charging_only),
            subtitle = stringResource(R.string.ui_queue_new_items_only_for_charging_downloads),
            checked = chargingOnly,
            onCheckedChange = { chargingOnly = it },
        )
        DownloadOptionsEditor(
            options = options,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = { template ->
                val templateOptions = template.optionsJson
                    .takeIf { it.isNotBlank() }
                    ?.let {
                        runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                    }
                options = (templateOptions ?: options).copy(
                    customArguments = template.arguments,
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenEditorDialog(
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
                TopAppBar(
                    title = { Text(title, fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.ui_close_editor),
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = onSave,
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
                    .widthIn(max = 880.dp)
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
private fun EditorSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
