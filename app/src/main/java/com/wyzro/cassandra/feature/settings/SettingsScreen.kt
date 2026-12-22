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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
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
            viewModel.showMessage("Download folder updated.")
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
                    viewModel.showMessage("Backup exported without cookie profiles.")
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
                    viewModel.showMessage("The selected backup file is empty.")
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
                        selectedCategory?.label ?: "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    if (selectedCategory != null) {
                        IconButton(onClick = { selectedCategoryName = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to settings categories")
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
                            title = category.label,
                            subtitle = category.subtitle,
                            onClick = { selectedCategoryName = category.name },
                        )
                    }
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SectionTitle("Downloads")
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.FolderOpen,
                        title = "Download folder",
                        subtitle = settings.destinationLabel,
                        onClick = { destinationLauncher.launch(null) },
                    )
                    if (settings.destinationUri.isNotBlank()) {
                        SettingRow(
                            icon = Icons.Filled.Refresh,
                            title = "Use Download/Cassandra",
                            subtitle = "Reset to the default MediaStore folder.",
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
                        title = "Default download options",
                        subtitle = "Mode, quality, subtitles, metadata, network, and custom arguments.",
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
                                    Text("Reset")
                                }
                                Button(
                                    onClick = {
                                        viewModel.updateSettings {
                                            it.copy(
                                                defaultOptions = defaultOptions,
                                                firstRunComplete = true,
                                            )
                                        }
                                        viewModel.showMessage("Default options saved.")
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Save defaults")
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
                            label = "Quick download quality",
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
                        title = "Ask before quick download",
                        subtitle = "Show format choices when another app shares a link.",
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
                            "Higher values can slow each download and increase account challenges.",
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
                        title = "Wi-Fi only by default",
                        subtitle = "New downloads wait for an unmetered Wi-Fi connection.",
                        checked = settings.wifiOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(wifiOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.BatteryChargingFull,
                        title = "Charging only by default",
                        subtitle = "New downloads wait until the device is charging.",
                        checked = settings.chargingOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(chargingOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Link,
                        title = "Allow metered networks",
                        subtitle = "Allow mobile data and metered Wi-Fi unless Wi-Fi only is on.",
                        checked = settings.meteredAllowed,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(meteredAllowed = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = "Automatic retry",
                        subtitle = "Retry temporary network and server failures with backoff.",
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
                                label = "Maximum automatic retries",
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
                SectionTitle("Appearance")
                SettingsCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        DropdownField(
                            label = "Theme",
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
                        title = "Dynamic color",
                        subtitle = "Material You wallpaper colors on Android 12+. Older Android uses the seed palette below.",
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
                                "Seed color",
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
                        title = "Compact download cards",
                        subtitle = "Show more queue items on screen.",
                        checked = settings.compactCards,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(compactCards = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Visibility,
                        title = "Show thumbnails",
                        subtitle = "Load media artwork in Home and Downloads.",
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
                SectionTitle("Privacy")
                SettingsCard {
                    SettingSwitch(
                        icon = Icons.Filled.VisibilityOff,
                        title = "Incognito downloads",
                        subtitle = "Suppress stored logs, thumbnails, and finished history.",
                        checked = settings.incognito,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(incognito = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Link,
                        title = "Clipboard link suggestions",
                        subtitle = "Check the clipboard only while Home is open.",
                        checked = settings.clipboardSuggestions,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(clipboardSuggestions = checked)
                            }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Notifications,
                        title = "Download notifications",
                        subtitle = "Progress, completion, failure, pause, and cancel actions.",
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(notificationsEnabled = checked)
                            }
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.Notifications,
                        title = "System notification settings",
                        subtitle = "Manage Cassandra notification channels and permission.",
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
                        title = "Secure screen",
                        subtitle = "Block screenshots and hide Cassandra in recent apps preview.",
                        checked = settings.secureScreen,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(secureScreen = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.History,
                        title = "Keep download history",
                        subtitle = "Turning this off clears finished history now.",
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
                                label = "History limit",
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
                            label = "Log retention",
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
                SectionTitle("Accounts")
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Cookie,
                        title = "Cookie profiles",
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
                SectionTitle("Download engine")
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Engineering,
                        title = "yt-dlp",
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
                            label = "Update channel",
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
                            "Nightly receives extractor fixes sooner. Stable changes less often.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = "Check for engine updates",
                        subtitle = "Check once per day while connected.",
                        checked = settings.autoCheckEngineUpdates,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(autoCheckEngineUpdates = checked)
                            }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Bolt,
                        title = "Update engine automatically",
                        subtitle = "Apply updates only when no download is active.",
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
                            Text("Initialize")
                        }
                        Button(
                            onClick = viewModel::updateEngine,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Update now")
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
                            title = "Command templates",
                            subtitle = "Reusable typed options and validated yt-dlp arguments.",
                        )
                    }
                    FilledTonalButton(onClick = { creatingTemplate = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add")
                    }
                }
            }
            if (selectedCategory == SettingsCategory.AUTOMATION && templates.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Terminal,
                        title = "No templates",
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
                                Icon(Icons.Filled.Edit, contentDescription = "Edit template")
                            }
                            IconButton(onClick = { viewModel.deleteTemplate(template.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete template")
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
                            title = "Observed sources",
                            subtitle = "Watch playlists or channels for new items.",
                        )
                    }
                    FilledTonalButton(onClick = { creatingObserved = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add")
                    }
                }
                OutlinedButton(
                    onClick = viewModel::checkObservedSourcesNow,
                    enabled = observedSources.any { it.enabled },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Check observed sources now")
                }
            }
            if (selectedCategory == SettingsCategory.AUTOMATION && observedSources.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Schedule,
                        title = "No observed sources",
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
                                    Text("Edit")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.deleteObservedSource(source.id) },
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Delete")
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
                SectionTitle("Backup and data")
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.FileDownload,
                        title = "Export backup",
                        subtitle = "Settings, templates, and observed sources. Cookies excluded.",
                        onClick = {
                            scope.launch {
                                pendingBackupText = viewModel.exportBackup()
                                backupExportLauncher.launch("cassandra-backup.json")
                            }
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.FileUpload,
                        title = "Restore backup",
                        subtitle = "Import a JSON backup.",
                        onClick = {
                            backupImportLauncher.launch(
                                arrayOf("application/json", "text/plain", "text/*"),
                            )
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.History,
                        title = "Clear download history",
                        subtitle = "Downloaded files are not deleted.",
                        onClick = { clearAction = ClearAction.HISTORY },
                    )
                    SettingRow(
                        icon = Icons.Filled.Terminal,
                        title = "Clear all task logs",
                        subtitle = "Remove stored engine output.",
                        onClick = { clearAction = ClearAction.LOGS },
                    )
                    SettingRow(
                        icon = Icons.Filled.Archive,
                        title = "Clear download archive",
                        subtitle = "Observed and archive-enabled downloads may repeat.",
                        onClick = { clearAction = ClearAction.ARCHIVE },
                    )
                    SettingRow(
                        icon = Icons.Filled.CleaningServices,
                        title = "Clear cache and finished temporary files",
                        subtitle = "Partial files for paused and active downloads are kept.",
                        onClick = { clearAction = ClearAction.TEMPORARY },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.ABOUT) item {
                SectionTitle("About")
                SettingsCard {
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = "Cassandra $appVersion",
                        subtitle = "Powered by yt-dlp · FFmpeg · QuickJS",
                        onClick = { showAbout = true },
                    )
                    SettingRow(
                        icon = Icons.Filled.Storage,
                        title = "Available storage",
                        subtitle = Formatting.bytes(availableBytes),
                    )
                    SettingRow(
                        icon = Icons.Filled.Settings,
                        title = "Third-party notices",
                        subtitle = "yt-dlp, FFmpeg, aria2, Python, QuickJS, and AndroidX.",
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
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { clearAction = null }) {
                    Text("Cancel")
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
                    Text("Close")
                }
            },
        )
    }

    if (showNotices) {
        AlertDialog(
            onDismissRequest = { showNotices = false },
            title = { Text("Third-party notices") },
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
                    Text("Close")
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
            label = "Template name",
            value = name,
            onValueChange = { name = it },
        )
        OptionTextField(
            label = "Custom yt-dlp arguments",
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
            label = "Name",
            value = label,
            onValueChange = { label = it },
            placeholder = "Channel or playlist name",
        )
        OptionTextField(
            label = "Playlist, channel, or media URL",
            value = url,
            onValueChange = { url = it },
        )
        DropdownField(
            label = "Check interval",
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
            title = "Enabled",
            subtitle = "Check this source in the background.",
            checked = enabled,
            onCheckedChange = { enabled = it },
        )
        EditorSwitch(
            title = "Wi-Fi only",
            subtitle = "Queue new items only for Wi-Fi downloads.",
            checked = wifiOnly,
            onCheckedChange = { wifiOnly = it },
        )
        EditorSwitch(
            title = "Charging only",
            subtitle = "Queue new items only for charging downloads.",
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
                                contentDescription = "Close editor",
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = onSave,
                            enabled = saveEnabled,
                        ) {
                            Text("Save")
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
