package com.wyzro.cassandra.feature.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.core.security.decryptedArguments
import com.wyzro.cassandra.R
import com.wyzro.cassandra.ui.theme.AccentChoices
import com.wyzro.cassandra.ui.theme.cassandraColorScheme
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.engine.EngineState
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.update.AppUpdater
import com.wyzro.cassandra.core.update.UpdateErrorKind
import com.wyzro.cassandra.core.update.UpdateException
import com.wyzro.cassandra.core.update.UpdateInfo
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.serialization.json.Json
import androidx.compose.runtime.setValue

private enum class SettingsCategory {
    DOWNLOADS,
    APPEARANCE,
    PRIVACY,
    ABOUT,
}

private data class SettingsSearchEntry(
    val category: SettingsCategory,
    val titleRes: Int,
    val keywords: String,
    val advanced: Boolean = false,
    val opensCookieProfiles: Boolean = false,
)

private enum class ClearAction {
    HISTORY,
    LOGS,
    ARCHIVE,
    TEMPORARY,
}



@Composable
private fun categoryLabel(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.cat_downloads
        SettingsCategory.APPEARANCE -> R.string.ui_appearance
        SettingsCategory.PRIVACY -> R.string.ui_privacy
        SettingsCategory.ABOUT -> R.string.ui_about
    },
)

@Composable
private fun categorySubtitle(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.settings_downloads_sub
        SettingsCategory.APPEARANCE -> R.string.settings_appearance_sub
        SettingsCategory.PRIVACY -> R.string.settings_privacy_sub
        SettingsCategory.ABOUT -> R.string.settings_about_sub
    },
)

private val settingsSearchEntries = listOf(
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_download_folder,
        "folder destination directory tujuan folder penyimpanan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_default_download_options,
        "defaults quality mode subtitles metadata bawaan kualitas mode",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_quick_download_quality,
        "quick quality share kualitas cepat bagikan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_ask_before_quick_download,
        "quick share ask tanya cepat bagikan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_concurrent_downloads_title,
        "concurrent parallel queue bersamaan paralel antrean",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_wi_fi_only_by_default, "wifi wi-fi network jaringan"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_charging_only_by_default,
        "charging battery pengisian daya baterai",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_allow_metered_networks,
        "metered mobile data seluler kuota",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_automatic_retry, "retry failure coba lagi gagal"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_maximum_automatic_retries,
        "retry maximum maksimum coba lagi",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.settings_auto_wifi_heavy, "heavy large wifi besar wi-fi"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_storage_budget,
        "storage budget limit penyimpanan anggaran batas",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_retention,
        "retention delete old retensi hapus lama",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_download_engine,
        "engine yt-dlp version mesin versi", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_update_channel,
        "engine nightly stable channel saluran mesin", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_check_for_engine_updates,
        "engine update mesin pembaruan", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_update_engine_automatically,
        "engine update automatic mesin pembaruan otomatis", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_command_templates,
        "template command arguments perintah argumen", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_observed_sources,
        "observed watch playlist channel terpantau pantau", advanced = true,
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.language, "language locale bahasa"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_theme, "theme dark light tema gelap terang"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.ui_dynamic_color,
        "dynamic color wallpaper warna dinamis",
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_seed_color, "seed color warna"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_compact_download_cards, "compact cards ringkas kartu"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_show_thumbnails, "thumbnail artwork gambar mini"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_caption_first,
        "accessibility caption subtitle aksesibilitas takarir",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_high_contrast,
        "accessibility contrast aksesibilitas kontras",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_reduce_motion,
        "accessibility motion animation aksesibilitas gerak animasi",
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_cookie_profiles,
        "account accounts cookie login session akun masuk sesi", opensCookieProfiles = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_incognito_downloads,
        "incognito private penyamaran pribadi",
    ),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_download_notifications, "notification notifikasi"),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_system_notification_settings,
        "notification system notifikasi sistem",
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_secure_screen,
        "secure screen screenshot layar aman tangkapan",
    ),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_keep_download_history, "history riwayat"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_history_limit, "history limit riwayat batas"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_log_retention, "log retention catatan retensi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.update_check, "update version pembaruan versi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.storage_title, "storage space penyimpanan ruang"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.duplicates_title, "duplicate duplikat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_export_backup, "backup export cadangan ekspor"),
    SettingsSearchEntry(
        SettingsCategory.ABOUT,
        R.string.ui_restore_backup,
        "backup restore import cadangan pulihkan impor",
    ),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_download_history, "clear history hapus riwayat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_all_task_logs, "clear logs hapus catatan"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_download_archive, "clear archive hapus arsip"),
    SettingsSearchEntry(
        SettingsCategory.ABOUT,
        R.string.ui_clear_cache_and_finished_temporary_files,
        "clear cache temporary hapus sementara",
    ),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_creator, "creator author github isabella wyzro pembuat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_license, "license gpl lisensi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_third_party_notices, "notices license lisensi"),
)

@Composable
private fun StorageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.height(84.dp),
        shape = MaterialTheme.shapes.large,
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: CassandraViewModel,
    onOpenCookieProfiles: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val observedSources by viewModel.observedSources.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshEngineVersion() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var defaultOptions by rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var defaultOptionsLoaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settingsState) {
        val loaded = settingsState as? SettingsState.Loaded ?: return@LaunchedEffect
        if (!defaultOptionsLoaded) {
            defaultOptions = loaded.settings.defaultOptions
            defaultOptionsLoaded = true
        }
    }
    var showDefaultOptions by rememberSaveable { mutableStateOf(false) }
    var templateEditorId by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingTemplate by rememberSaveable { mutableStateOf(false) }
    var observedEditorId by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingObserved by rememberSaveable { mutableStateOf(false) }
    var clearActionName by rememberSaveable { mutableStateOf<String?>(null) }
    val clearAction = ClearAction.entries.firstOrNull { it.name == clearActionName }
    var showDeleteDuplicates by rememberSaveable { mutableStateOf(false) }
    var showLicense by rememberSaveable { mutableStateOf(false) }
    var showNotices by rememberSaveable { mutableStateOf(false) }
    var updatePhase by rememberSaveable { mutableStateOf("idle") }
    var updateVersion by rememberSaveable { mutableStateOf("") }
    var updateNotes by rememberSaveable { mutableStateOf("") }
    var updateApkUrl by rememberSaveable { mutableStateOf("") }
    var updateApkName by rememberSaveable { mutableStateOf("") }
    var updateChecksumUrl by rememberSaveable { mutableStateOf("") }
    var updateSha256 by rememberSaveable { mutableStateOf("") }
    var updateErrorKind by rememberSaveable { mutableStateOf("") }
    var updateProgress by rememberSaveable { mutableStateOf(-1f) }
    var downloadedApkPath by rememberSaveable { mutableStateOf("") }
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        // A restored checking/downloading phase has no live job behind it.
        if (updatePhase == "checking" || updatePhase == "downloading") {
            updatePhase = "error"
            updateErrorKind = UpdateErrorKind.NETWORK.name
            updateProgress = -1f
        }
    }
    var pendingBackupText by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    val selectedCategory = SettingsCategory.entries.firstOrNull { it.name == selectedCategoryName }
    // Storage aggregates are only collected in the category that shows
    // them (or its delete-duplicates dialog), never for every category.
    val tasks = if (selectedCategory == SettingsCategory.ABOUT || showDeleteDuplicates) {
        viewModel.storageTasks.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val showDownloadsAdvanced =
        selectedCategory == SettingsCategory.DOWNLOADS && advancedExpanded
    BackHandler(enabled = selectedCategory != null) { selectedCategoryName = null }

    var destinationTarget by rememberSaveable { mutableStateOf("default") }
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
                when (destinationTarget) {
                    "video" -> it.copy(
                        videoDestinationUri = uri.toString(),
                        videoDestinationLabel = label,
                        firstRunComplete = true,
                    )
                    "audio" -> it.copy(
                        audioDestinationUri = uri.toString(),
                        audioDestinationLabel = label,
                        firstRunComplete = true,
                    )
                    else -> it.copy(
                        destinationUri = uri.toString(),
                        destinationLabel = label,
                        firstRunComplete = true,
                    )
                }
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

    val searchEntries = settingsSearchEntries.map { it to stringResource(it.titleRes) }
    val normalizedQuery = searchQuery.trim().lowercase()
    val matchingEntries = if (normalizedQuery.isBlank()) {
        emptyList()
    } else {
        searchEntries.filter { (entry, title) ->
            title.lowercase().contains(normalizedQuery) ||
                entry.keywords.contains(normalizedQuery)
        }
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = selectedCategory?.let { categoryLabel(it) } ?: stringResource(R.string.cat_settings),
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
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.settings_search_placeholder)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(
                                        R.string.settings_search_clear,
                                    ),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }

            if (selectedCategory == null && normalizedQuery.isBlank()) item {
                SettingsGroup {
                    SettingsCategory.entries.forEach { category ->
                        SettingRow(
                            icon = when (category) {
                                SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                                SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                                SettingsCategory.PRIVACY -> Icons.Filled.Lock
                                SettingsCategory.ABOUT -> Icons.Filled.Info
                            },
                            title = categoryLabel(category),
                            subtitle = categorySubtitle(category),
                            onClick = {
                                advancedExpanded = false
                                selectedCategoryName = category.name
                            },
                        )
                    }
                }
            }

            if (selectedCategory == null && normalizedQuery.isNotBlank()) item {
                if (matchingEntries.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_no_results, searchQuery.trim()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    )
                } else {
                    SettingsGroup {
                        matchingEntries.forEach { (entry, title) ->
                            SettingRow(
                                icon = when (entry.category) {
                                    SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                                    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                                    SettingsCategory.PRIVACY -> Icons.Filled.Lock
                                    SettingsCategory.ABOUT -> Icons.Filled.Info
                                },
                                title = title,
                                subtitle = if (entry.advanced) {
                                    categoryLabel(entry.category) + " · " +
                                        stringResource(R.string.settings_advanced)
                                } else {
                                    categoryLabel(entry.category)
                                },
                                onClick = {
                                    searchQuery = ""
                                    if (entry.opensCookieProfiles) {
                                        onOpenCookieProfiles()
                                    } else {
                                        if (entry.advanced) advancedExpanded = true
                                        selectedCategoryName = entry.category.name
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SectionTitle(stringResource(R.string.nav_downloads))
                SettingsGroup {
                    DestinationRow(
                        icon = Icons.Filled.FolderOpen,
                        title = stringResource(R.string.ui_download_folder),
                        subtitle = settings.destinationLabel,
                        resetTitle = if (settings.destinationUri.isNotBlank()) {
                            stringResource(R.string.ui_use_download_cassandra)
                        } else {
                            null
                        },
                        onPick = {
                            destinationTarget = "default"
                            destinationLauncher.launch(null)
                        },
                        onReset = {
                            viewModel.updateSettings {
                                it.copy(
                                    destinationUri = "",
                                    destinationLabel = "Download/Cassandra",
                                    firstRunComplete = true,
                                )
                            }
                        },
                    )
                    DestinationRow(
                        icon = Icons.Filled.Movie,
                        title = stringResource(R.string.ui_video_folder),
                        subtitle = settings.videoDestinationLabel.ifBlank {
                            stringResource(R.string.ui_same_as_download_folder)
                        },
                        resetTitle = if (settings.videoDestinationUri.isNotBlank()) {
                            stringResource(R.string.ui_use_download_folder_for_video)
                        } else {
                            null
                        },
                        onPick = {
                            destinationTarget = "video"
                            destinationLauncher.launch(null)
                        },
                        onReset = {
                            viewModel.updateSettings {
                                it.copy(videoDestinationUri = "", videoDestinationLabel = "")
                            }
                        },
                    )
                    DestinationRow(
                        icon = Icons.Filled.MusicNote,
                        title = stringResource(R.string.ui_audio_folder),
                        subtitle = settings.audioDestinationLabel.ifBlank {
                            stringResource(R.string.ui_same_as_download_folder)
                        },
                        resetTitle = if (settings.audioDestinationUri.isNotBlank()) {
                            stringResource(R.string.ui_use_download_folder_for_audio)
                        } else {
                            null
                        },
                        onPick = {
                            destinationTarget = "audio"
                            destinationLauncher.launch(null)
                        },
                        onReset = {
                            viewModel.updateSettings {
                                it.copy(audioDestinationUri = "", audioDestinationLabel = "")
                            }
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.Download,
                        title = stringResource(R.string.ui_default_download_options),
                        value = if (showDefaultOptions) {
                                stringResource(R.string.settings_hide)
                            } else {
                                stringResource(R.string.ui_edit)
                            },
                        onClick = { showDefaultOptions = !showDefaultOptions },
                    )
                }
                if (showDefaultOptions) {
                    Spacer(Modifier.height(12.dp))
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            DownloadOptionsEditor(
                                options = defaultOptions,
                                onOptionsChange = { defaultOptions = it },
                                cookieProfiles = cookieProfiles,
                                templates = templates,
                                onApplyTemplate = { template ->
                                    val candidate = defaultOptions.applyTemplate(template)
                                    val error = Arguments.validateOptions(candidate)
                                    if (error != null) {
                                        viewModel.showMessage(error)
                                    } else {
                                        defaultOptions = candidate
                                    }
                                },
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                FilledTonalButton(
                                    onClick = { defaultOptions = DownloadOptions() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.ui_reset))
                                }
                                Button(
                                    onClick = {
                                        val error = Arguments.validateOptions(defaultOptions)
                                        if (error != null) {
                                            viewModel.showMessage(error)
                                        } else {
                                            viewModel.updateSettings {
                                                it.copy(
                                                    defaultOptions = defaultOptions,
                                                    firstRunComplete = true,
                                                )
                                            }
                                            viewModel.showMessage(resources.getString(R.string.ui_default_options_saved))
                                        }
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
                SettingsGroup {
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
                            stringResource(
                                R.string.settings_concurrent_downloads,
                                settings.maxConcurrentDownloads,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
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
                        checked = settings.wifiOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(wifiOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.BatteryChargingFull,
                        title = stringResource(R.string.ui_charging_only_by_default),
                        checked = settings.chargingOnly,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(chargingOnly = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Link,
                        title = stringResource(R.string.ui_allow_metered_networks),
                        checked = settings.meteredAllowed,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(meteredAllowed = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.ui_automatic_retry),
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
                SettingsGroup {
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
                SettingsGroup {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        var language by remember { mutableStateOf(AppLanguage.current(context)) }
                        val systemLabel = stringResource(R.string.language_system)
                        val englishLabel = stringResource(R.string.language_english)
                        val indonesianLabel = stringResource(R.string.language_indonesian)
                        DropdownField(
                            label = stringResource(R.string.language),
                            value = language,
                            options = AppLanguage.supported,
                            optionLabel = { tag ->
                                when (tag) {
                                    "system" -> systemLabel
                                    "en" -> englishLabel
                                    "in" -> indonesianLabel
                                    else -> java.util.Locale.forLanguageTag(tag).let { locale ->
                                        locale.getDisplayLanguage(locale)
                                            .replaceFirstChar { it.uppercase(locale) }
                                    }
                                }
                            },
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
                            modifier = Modifier.padding(
                                horizontal = 18.dp,
                                vertical = 14.dp,
                            ),
                        ) {
                            Text(
                                stringResource(R.string.ui_seed_color),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AccentChoices.forEach { choice ->
                                    val preview = cassandraColorScheme(Color(choice.argb), darkTheme = false)
                                    val selectedAccent = !settings.dynamicColor &&
                                        settings.seedColorArgb == choice.argb
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (selectedAccent) {
                                                        preview.primaryContainer
                                                    } else {
                                                        androidx.compose.ui.graphics.Color.Transparent
                                                    },
                                                )
                                                .clickable {
                                                    viewModel.updateSettings {
                                                        it.copy(seedColorArgb = choice.argb, dynamicColor = false)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .background(preview.primary),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (selectedAccent) {
                                                    Text("✓", color = preview.onPrimary)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            choice.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selectedAccent) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            fontWeight = if (selectedAccent) {
                                                androidx.compose.ui.text.font.FontWeight.Bold
                                            } else {
                                                androidx.compose.ui.text.font.FontWeight.Normal
                                            },
                                        )
                                    }
                                }
                            }
                    }
                    SettingSwitch(
                        icon = Icons.Filled.DarkMode,
                        title = stringResource(R.string.ui_compact_download_cards),
                        checked = settings.compactCards,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(compactCards = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Visibility,
                        title = stringResource(R.string.ui_show_thumbnails),
                        checked = settings.showThumbnails,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(showThumbnails = checked) }
                        },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.APPEARANCE) item {
                SectionTitle(stringResource(R.string.settings_accessibility))
                SettingsGroup {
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
                        checked = settings.highContrast,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(highContrast = checked) }
                        },
                    )
                    SettingSwitch(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.a11y_reduce_motion),
                        checked = settings.reduceMotion,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings { it.copy(reduceMotion = checked) }
                        },
                    )
                }
            }

            if (selectedCategory == SettingsCategory.PRIVACY) item {
                SettingsGroup {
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
                        icon = Icons.Filled.Notifications,
                        title = stringResource(R.string.ui_download_notifications),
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

            if (selectedCategory == SettingsCategory.PRIVACY) item {
                SectionTitle(stringResource(R.string.ui_accounts))
                SettingsGroup {
                    SettingRow(
                        icon = Icons.Filled.Cookie,
                        title = stringResource(R.string.ui_cookie_profiles),
                        subtitle = if (cookieProfiles.isEmpty()) {
                            stringResource(R.string.settings_cookie_profiles_none)
                        } else {
                            stringResource(
                                R.string.settings_cookie_profiles_count,
                                cookieProfiles.size,
                            )
                        },
                        onClick = onOpenCookieProfiles,
                    )
                }
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                FilledTonalButton(
                    onClick = { advancedExpanded = !advancedExpanded },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_advanced))
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        if (advancedExpanded) Icons.Filled.ExpandLess
                        else Icons.Filled.ExpandMore,
                        contentDescription = null,
                    )
                }
            }

            if (showDownloadsAdvanced) item {
                SectionTitle(stringResource(R.string.ui_download_engine))
                SettingsGroup {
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
                                    EngineState.UPDATING -> "Updating"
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
                        FilledTonalButton(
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
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    template.decryptedArguments().ifBlank {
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
                            IconButton(onClick = { viewModel.deleteTemplate(template.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.ui_delete_template))
                            }
                        }
                    }
                }
            }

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
                FilledTonalButton(
                    onClick = viewModel::checkObservedSourcesNow,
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
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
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
                                FilledTonalButton(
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

            if (selectedCategory == SettingsCategory.ABOUT) item {
                val canInstallNow = remember(resumeTick) { AppUpdater.canInstall(context) }
                val updateInfo = if (updateVersion.isNotBlank() && updateApkUrl.isNotBlank()) {
                    UpdateInfo(
                        version = updateVersion,
                        notes = updateNotes,
                        apkUrl = updateApkUrl,
                        apkName = updateApkName,
                        checksumUrl = updateChecksumUrl.ifBlank { null },
                        expectedSha256 = updateSha256.ifBlank { null },
                    )
                } else {
                    null
                }
                val updateBusy = updatePhase == "checking" || updatePhase == "downloading"
                fun openUrl(url: String) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
                fun launchInstaller(apk: File) {
                    runCatching {
                        context.startActivity(AppUpdater.installIntent(context, apk))
                    }.onFailure {
                        updatePhase = "error"
                        updateErrorKind = UpdateErrorKind.PACKAGE.name
                    }
                }
                fun checkForUpdate() {
                    if (updateBusy) return
                    updatePhase = "checking"
                    updateErrorKind = ""
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                AppUpdater.checkForUpdate(appVersion)
                            }
                        }.onSuccess { info ->
                            if (info == null) {
                                updatePhase = "latest"
                                updateVersion = ""
                                updateApkUrl = ""
                                downloadedApkPath = ""
                            } else {
                                updateVersion = info.version
                                updateNotes = info.notes
                                updateApkUrl = info.apkUrl
                                updateApkName = info.apkName
                                updateChecksumUrl = info.checksumUrl.orEmpty()
                                updateSha256 = info.expectedSha256.orEmpty()
                                downloadedApkPath = ""
                                updatePhase = "available"
                            }
                        }.onFailure { error ->
                            updatePhase = "error"
                            updateErrorKind =
                                (error as? UpdateException)?.kind?.name
                                    ?: UpdateErrorKind.NETWORK.name
                            updateVersion = ""
                            updateApkUrl = ""
                        }
                    }
                }
                fun downloadUpdate(info: UpdateInfo) {
                    if (updateBusy) return
                    val existing = downloadedApkPath
                        .takeIf { it.isNotBlank() }
                        ?.let { File(it) }
                        ?.takeIf { it.isFile }
                    if (existing != null) {
                        if (canInstallNow) {
                            launchInstaller(existing)
                        } else {
                            runCatching {
                                context.startActivity(
                                    AppUpdater.installPermissionIntent(context),
                                )
                            }
                        }
                        return
                    }
                    updatePhase = "downloading"
                    updateErrorKind = ""
                    updateProgress = 0f
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                AppUpdater.downloadApk(context, info) { progress ->
                                    updateProgress = progress
                                }
                            }
                        }.onSuccess { apk ->
                            downloadedApkPath = apk.absolutePath
                            updateProgress = -1f
                            updatePhase = "ready"
                            if (AppUpdater.canInstall(context)) launchInstaller(apk)
                        }.onFailure { error ->
                            updateProgress = -1f
                            updatePhase = "error"
                            updateErrorKind =
                                (error as? UpdateException)?.kind?.name
                                    ?: UpdateErrorKind.NETWORK.name
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 1.dp,
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(R.mipmap.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .scale(1.45f),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.about_tagline),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.about_version) + " " + appVersion,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SettingsGroup {
                    SettingRow(
                        icon = Icons.Filled.Person,
                        title = stringResource(R.string.about_creator),
                        subtitle = stringResource(R.string.about_creator_value),
                        value = stringResource(R.string.about_github),
                        onClick = { openUrl("https://github.com/wyzro") },
                    )
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = stringResource(R.string.about_license),
                        subtitle = stringResource(R.string.about_license_value),
                        onClick = { showLicense = true },
                    )
                    SettingRow(
                        icon = Icons.Filled.Engineering,
                        title = stringResource(R.string.about_engine),
                        subtitle = settings.engineVersion.ifBlank {
                            stringResource(R.string.about_engine_unknown)
                        },
                    )
                    SettingRow(
                        icon = Icons.Filled.Storage,
                        title = stringResource(R.string.ui_available_storage),
                        subtitle = Formatting.bytes(availableBytes),
                    )
                    SettingRow(
                        icon = Icons.Filled.Settings,
                        title = stringResource(R.string.ui_third_party_notices),
                        onClick = { showNotices = true },
                    )
                }
                Spacer(Modifier.height(16.dp))
                SettingsGroup {
                    SettingRow(
                        icon = Icons.Filled.SystemUpdate,
                        title = stringResource(R.string.update_check),
                        subtitle = when (updatePhase) {
                            "checking" -> stringResource(R.string.update_checking)
                            "latest" -> stringResource(R.string.update_latest)
                            "downloading" -> stringResource(R.string.update_downloading)
                            else -> stringResource(R.string.about_version) + " " + appVersion
                        },
                        onClick = if (updateBusy) null else ({ checkForUpdate() }),
                    )
                    if (updatePhase == "checking") {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                    if (updatePhase == "error" && updateInfo == null) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                stringResource(
                                    when (updateErrorKind) {
                                        UpdateErrorKind.HTTP.name -> R.string.update_error_http
                                        UpdateErrorKind.INVALID_ASSET.name ->
                                            R.string.update_error_invalid
                                        UpdateErrorKind.NO_ASSET.name ->
                                            R.string.update_error_no_asset
                                        UpdateErrorKind.CHECKSUM.name ->
                                            R.string.update_error_checksum
                                        UpdateErrorKind.PACKAGE.name ->
                                            R.string.update_error_package
                                        UpdateErrorKind.BUSY.name -> R.string.update_error_busy
                                        else -> R.string.update_error_network
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(
                                onClick = { checkForUpdate() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(stringResource(R.string.update_retry))
                            }
                        }
                    }
                    updateInfo?.let { info ->
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                stringResource(R.string.update_available, info.version),
                                style = MaterialTheme.typography.titleSmall,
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
                            if (updatePhase == "downloading" && updateProgress >= 0f) {
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { updateProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor =
                                        MaterialTheme.colorScheme.surfaceContainerHighest,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${(updateProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (updatePhase == "error") {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    stringResource(
                                        when (updateErrorKind) {
                                            UpdateErrorKind.HTTP.name ->
                                                R.string.update_error_http
                                            UpdateErrorKind.INVALID_ASSET.name ->
                                                R.string.update_error_invalid
                                            UpdateErrorKind.NO_ASSET.name ->
                                                R.string.update_error_no_asset
                                            UpdateErrorKind.CHECKSUM.name ->
                                                R.string.update_error_checksum
                                            UpdateErrorKind.PACKAGE.name ->
                                                R.string.update_error_package
                                            UpdateErrorKind.BUSY.name ->
                                                R.string.update_error_busy
                                            else -> R.string.update_error_network
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            if (!canInstallNow) {
                                FilledTonalButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                AppUpdater.installPermissionIntent(context),
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text(stringResource(R.string.update_allow_install))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Button(
                                onClick = { downloadUpdate(info) },
                                enabled = !updateBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(
                                    stringResource(
                                        when {
                                            downloadedApkPath.isNotBlank() ->
                                                R.string.update_install
                                            updatePhase == "error" -> R.string.update_retry
                                            else -> R.string.update_download_install
                                        },
                                    ),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.update_install_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (selectedCategory == SettingsCategory.ABOUT) item {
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
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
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
                            FilledTonalButton(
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
                            FilledTonalButton(
                                onClick = { showDeleteDuplicates = true },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Text(stringResource(R.string.duplicates_delete_others), maxLines = 1)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                tasks
                                    .filter { it.status in setOf("FAILED", "CANCELED") }
                                    .forEach { viewModel.remove(it.id, deleteFile = false) }
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(stringResource(R.string.storage_cleanup_failed), maxLines = 1)
                        }
                        FilledTonalButton(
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

            if (selectedCategory == SettingsCategory.ABOUT) item {
                SectionTitle(stringResource(R.string.ui_backup_and_data))
                SettingsGroup {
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

        }
        }
    }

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
                viewModel.saveTemplate(
                    id = templateEditor?.id,
                    name = name,
                    arguments = arguments,
                    options = options,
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
                observedEditorId = null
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
            onDismissRequest = { clearActionName = null },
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
                TextButton(
                    onClick = {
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

/** One destination picker row plus its optional reset row. */
@Composable
private fun DestinationRow(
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
private fun TemplateEditorDialog(
    template: CommandTemplateEntity?,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.data.CookieProfileEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, arguments: String, options: DownloadOptions) -> Unit,
) {
    var name by rememberSaveable(template?.id) { mutableStateOf(template?.name.orEmpty()) }
    var arguments by remember(template?.id) {
        mutableStateOf(template?.decryptedArguments().orEmpty())
    }
    var options by rememberSaveable(template?.id, stateSaver = DownloadOptionsSaver) {
        mutableStateOf(
            template?.optionsJson
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                ?: initialOptions,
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
            source?.optionsJson
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    runCatching { Json.decodeFromString<DownloadOptions>(it) }.getOrNull()
                }
                ?: initialOptions,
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
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
