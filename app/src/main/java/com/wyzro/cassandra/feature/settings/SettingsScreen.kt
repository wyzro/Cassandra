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
import com.wyzro.cassandra.core.engine.EngineState
import com.wyzro.cassandra.core.engine.PotPingResult
import com.wyzro.cassandra.core.engine.PotProviderPing
import com.wyzro.cassandra.core.engine.PotProviderUrl
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.CassandraViewModel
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



internal class SettingsActions(
    val updateSettings: ((AppSettings) -> AppSettings) -> Unit,
    val showMessage: (String) -> Unit,
    val saveTemplate: (String?, String, String, DownloadOptions?) -> Unit,
    val deleteTemplate: (String) -> Unit,
    val saveObservedSource: (String?, String, String, DownloadOptions, Long, Boolean, Boolean, Boolean) -> Unit,
    val deleteObservedSource: (String) -> Unit,
    val checkObservedSourcesNow: () -> Unit,
    val remove: (String, Boolean) -> Unit,
    val clearHistory: () -> Unit,
    val clearLogs: () -> Unit,
    val clearTemporaryFiles: () -> Unit,
    val clearDownloadArchive: () -> Unit,
    val prepareBackupExport: (() -> Unit) -> Unit,
    val initializeEngine: () -> Unit,
    val updateEngine: () -> Unit,
    val writePendingBackup: (String?) -> Unit,
    val importBackupFrom: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: CassandraViewModel,
    onBack: () -> Unit = {},
    onOpenCookieProfiles: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val settingsRecovery by viewModel.settingsRecovery.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val observedSources by viewModel.observedSources.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshEngineVersion() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val actions = remember(viewModel) {
        SettingsActions(
            updateSettings = viewModel::updateSettings,
            showMessage = viewModel::showMessage,
            saveTemplate = viewModel::saveTemplate,
            deleteTemplate = viewModel::deleteTemplate,
            saveObservedSource = viewModel::saveObservedSource,
            deleteObservedSource = viewModel::deleteObservedSource,
            checkObservedSourcesNow = viewModel::checkObservedSourcesNow,
            remove = viewModel::remove,
            clearHistory = viewModel::clearHistory,
            clearLogs = viewModel::clearLogs,
            clearTemporaryFiles = viewModel::clearTemporaryFiles,
            clearDownloadArchive = viewModel::clearDownloadArchive,
            prepareBackupExport = viewModel::prepareBackupExport,
            initializeEngine = viewModel::initializeEngine,
            updateEngine = viewModel::updateEngine,
            writePendingBackup = viewModel::writePendingBackup,
            importBackupFrom = viewModel::importBackupFrom,
        )
    }

    val defaultOptionsState = rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var defaultOptions by defaultOptionsState
    var defaultOptionsLoaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settingsState) {
        val loaded = settingsState as? SettingsState.Loaded ?: return@LaunchedEffect
        if (!defaultOptionsLoaded) {
            defaultOptions = loaded.settings.defaultOptions
            defaultOptionsLoaded = true
        }
    }
    val showDefaultOptionsState = rememberSaveable { mutableStateOf(false) }
    var showDefaultOptions by showDefaultOptionsState
    val templateEditorIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var templateEditorId by templateEditorIdState
    val creatingTemplateState = rememberSaveable { mutableStateOf(false) }
    var creatingTemplate by creatingTemplateState
    val observedEditorIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var observedEditorId by observedEditorIdState
    val creatingObservedState = rememberSaveable { mutableStateOf(false) }
    var creatingObserved by creatingObservedState
    val clearActionNameState = rememberSaveable { mutableStateOf<String?>(null) }
    var clearActionName by clearActionNameState
    val clearAction = ClearAction.entries.firstOrNull { it.name == clearActionName }
    val showDeleteDuplicatesState = rememberSaveable { mutableStateOf(false) }
    var showDeleteDuplicates by showDeleteDuplicatesState
    val showLicenseState = rememberSaveable { mutableStateOf(false) }
    var showLicense by showLicenseState
    val showNoticesState = rememberSaveable { mutableStateOf(false) }
    var showNotices by showNoticesState
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // App-update state lives in the ViewModel so leaving this category
    // or scrolling never cancels a check or download.
    val appUpdate by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val selectedCategoryNameState = rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCategoryName by selectedCategoryNameState
    val searchQueryState = rememberSaveable { mutableStateOf("") }
    var searchQuery by searchQueryState
    val advancedExpandedState = rememberSaveable { mutableStateOf(false) }
    var advancedExpanded by advancedExpandedState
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

    val destinationTargetState = rememberSaveable { mutableStateOf("default") }

    var destinationTarget by destinationTargetState
    val launchers = rememberSettingsLaunchers(context, resources, destinationTargetState, actions)
    val destinationLauncher = launchers.destination
    val backupExportLauncher = launchers.backupExport
    val backupImportLauncher = launchers.backupImport

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val availableBytes = remember(context) {
        val directory = context.getExternalFilesDir(null) ?: context.filesDir
        directory.usableSpace
    }

    val normalizedQuery = searchQuery.trim().lowercase()

    val topBarScrollBehavior = androidx.compose.material3.TopAppBarDefaults
        .exitUntilCollapsedScrollBehavior()
    val largeTopBar = selectedCategory == null ||
        selectedCategory == SettingsCategory.APPEARANCE
    Scaffold(
        modifier = if (largeTopBar) {
            Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
        topBar = {
            SettingsTopBar(
                selectedCategory = selectedCategory,
                onBack = onBack,
                scrollBehavior = if (largeTopBar) topBarScrollBehavior else null,
            ) { selectedCategoryName = null }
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
            if (settingsRecovery is
                com.wyzro.cassandra.core.settings.SettingsRecoveryState.Corrupt
            ) item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_recovery_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.settings_recovery_body),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = viewModel::restoreCorruptSettings) {
                                Text(stringResource(R.string.settings_recovery_restore))
                            }
                            TextButton(onClick = viewModel::discardCorruptSettings) {
                                Text(stringResource(R.string.settings_recovery_discard))
                            }
                        }
                    }
                }
            }

            if (selectedCategory == null) item {
                SettingsSearchField(
                    searchQueryState = searchQueryState,
                )
            }

            if (selectedCategory == null && normalizedQuery.isBlank()) item {
                SettingsCategoryList(
                    selectedCategoryNameState = selectedCategoryNameState,
                    advancedExpandedState = advancedExpandedState,
                    cookieCount = cookieProfiles.size,
                    onOpenCookieProfiles = onOpenCookieProfiles,
                )
            }

            if (selectedCategory == null && normalizedQuery.isNotBlank()) item {
                SettingsSearchResults(
                    searchQueryState = searchQueryState,
                    selectedCategoryNameState = selectedCategoryNameState,
                    advancedExpandedState = advancedExpandedState,
                    onOpenCookieProfiles = onOpenCookieProfiles,
                )
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsDownloadsSection(
                    settings = settings,
                    cookieProfiles = cookieProfiles,
                    templates = templates,
                    resources = resources,
                    defaultOptionsState = defaultOptionsState,
                    showDefaultOptionsState = showDefaultOptionsState,
                    destinationTargetState = destinationTargetState,
                    destinationLauncher = destinationLauncher,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsDownloadsBehaviorSection(
                    settings = settings,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsDownloadsNetworkSection(
                    settings = settings,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.APPEARANCE) item {
                SettingsAppearanceSection(
                    settings = settings,
                    context = context,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.APPEARANCE) item {
                SettingsAccessibilitySection(
                    settings = settings,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.PRIVACY) item {
                SettingsPrivacySection(
                    settings = settings,
                    context = context,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsAdvancedToggle(
                    advancedExpandedState = advancedExpandedState,
                )
            }

            if (showDownloadsAdvanced) item {
                SettingsEngineSection(
                    settings = settings,
                    engineState = engineState,
                    actions = actions,
                )
            }

            if (showDownloadsAdvanced) item {
                SettingsAutomationSection(
                    settings = settings,
                    actions = actions,
                )
            }

            settingsTemplatesSection(
                showDownloadsAdvanced = showDownloadsAdvanced,
                templates = templates,
                templateEditorIdState = templateEditorIdState,
                creatingTemplateState = creatingTemplateState,
                actions = actions,
            )
            settingsObservedSourcesSection(
                showDownloadsAdvanced = showDownloadsAdvanced,
                observedSources = observedSources,
                observedEditorIdState = observedEditorIdState,
                creatingObservedState = creatingObservedState,
                actions = actions,
            )
            if (selectedCategory == SettingsCategory.ABOUT) item {
                AboutSection(
                    settings = settings,
                    appVersion = appVersion,
                    availableBytes = availableBytes,
                    appUpdate = appUpdate,
                    resumeTick = resumeTick,
                    onShowLicense = { showLicense = true },
                    onShowNotices = { showNotices = true },
                    onCheckUpdate = { viewModel.checkForAppUpdate(appVersion) },
                    onDownloadUpdate = { canInstall, onReady, onPermission ->
                        viewModel.downloadAppUpdate(canInstall, onReady, onPermission)
                    },
                    onInstallFailed = viewModel::markAppUpdateInstallFailed,
                    onAppUpdateChannelChange = { channel ->
                        viewModel.updateSettings {
                            it.copy(appUpdateChannel = channel)
                        }
                    },
                )
            }

            if (selectedCategory == SettingsCategory.ABOUT) item {
                SettingsStorageSection(
                    settings = settings,
                    tasks = tasks,
                    showDeleteDuplicatesState = showDeleteDuplicatesState,
                    actions = actions,
                )
            }

            if (selectedCategory == SettingsCategory.ABOUT) item {
                SettingsBackupSection(
                    clearActionNameState = clearActionNameState,
                    backupExportLauncher = backupExportLauncher,
                    backupImportLauncher = backupImportLauncher,
                    actions = actions,
                )
            }

        }
        }
    }

    SettingsDialogsHost(
        settings = settings,
        cookieProfiles = cookieProfiles,
        templates = templates,
        observedSources = observedSources,
        context = context,
        tasks = tasks,
        templateEditorIdState = templateEditorIdState,
        creatingTemplateState = creatingTemplateState,
        observedEditorIdState = observedEditorIdState,
        creatingObservedState = creatingObservedState,
        clearAction = clearAction,
        clearActionNameState = clearActionNameState,
        showDeleteDuplicatesState = showDeleteDuplicatesState,
        showLicenseState = showLicenseState,
        showNoticesState = showNoticesState,
        actions = actions,
    )
}

@Composable
internal fun SettingsSearchField(
    searchQueryState: MutableState<String>,
) {
    var searchQuery by searchQueryState
    StockSearchField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.settings_search_placeholder),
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
    )
}

@Composable
internal fun SettingsCategoryList(
    selectedCategoryNameState: MutableState<String?>,
    advancedExpandedState: MutableState<Boolean>,
    cookieCount: Int = 0,
    onOpenCookieProfiles: () -> Unit = {},
) {
    var selectedCategoryName by selectedCategoryNameState
    var advancedExpanded by advancedExpandedState
    SettingsGroup {
        SettingsCategory.entries.forEach { category ->
            SettingRow(
                icon = when (category) {
                    SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                    SettingsCategory.COOKIES -> Icons.Filled.Cookie
                    SettingsCategory.PRIVACY -> Icons.Filled.Lock
                    SettingsCategory.ABOUT -> Icons.Filled.Info
                },
                title = categoryLabel(category),
                subtitle = if (category == SettingsCategory.COOKIES && cookieCount > 0) {
                    stringResource(R.string.cookies_saved_count, cookieCount)
                } else {
                    categorySubtitle(category)
                },
                onClick = {
                    advancedExpanded = false
                    if (category == SettingsCategory.COOKIES) {
                        onOpenCookieProfiles()
                    } else {
                        selectedCategoryName = category.name
                    }
                },
            )
        }
    }
}

@Composable
internal fun SettingsSearchResults(
    searchQueryState: MutableState<String>,
    selectedCategoryNameState: MutableState<String?>,
    advancedExpandedState: MutableState<Boolean>,
    onOpenCookieProfiles: () -> Unit,
) {
    var searchQuery by searchQueryState
    var selectedCategoryName by selectedCategoryNameState
    var advancedExpanded by advancedExpandedState
    val searchEntries = settingsSearchEntries.map { it to stringResource(it.titleRes) }
    val normalizedQuery = searchQuery.trim().lowercase()
    val matchingEntries = searchEntries.filter { (entry, title) ->
        title.lowercase().contains(normalizedQuery) ||
            entry.keywords.contains(normalizedQuery)
    }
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
                        SettingsCategory.COOKIES -> Icons.Filled.Cookie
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

@Composable
internal fun SettingsDownloadsSection(
    settings: AppSettings,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    resources: Resources,
    defaultOptionsState: MutableState<DownloadOptions>,
    showDefaultOptionsState: MutableState<Boolean>,
    destinationTargetState: MutableState<String>,
    destinationLauncher: ManagedActivityResultLauncher<Uri?, Uri?>,
    actions: SettingsActions,
) {
    var defaultOptions by defaultOptionsState
    var showDefaultOptions by showDefaultOptionsState
    var destinationTarget by destinationTargetState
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
                actions.updateSettings {
                    it.copy(
                        destinationUri = "",
                        destinationLabel = "Download/Cassandra",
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
                actions.updateSettings {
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
                actions.updateSettings {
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
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                DownloadOptionsEditor(
                    options = defaultOptions,
                    onOptionsChange = { defaultOptions = it },
                    cookieProfiles = cookieProfiles,
                    templates = templates,
                    onApplyTemplate = { template ->
                        val candidate = defaultOptions.applyTemplate(template)
                        val error = Arguments.validateOptions(candidate)
                        if (error != null) {
                            actions.showMessage(error)
                        } else {
                            defaultOptions = candidate
                        }
                    },
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { defaultOptions = DownloadOptions() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ui_reset))
                    }
                    Button(onClick = {
                            val error = Arguments.validateOptions(defaultOptions)
                            if (error != null) {
                                actions.showMessage(error)
                            } else {
                                actions.updateSettings {
                                    it.copy(
                                        defaultOptions = defaultOptions,
                                    )
                                }
                                actions.showMessage(resources.getString(R.string.ui_default_options_saved))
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

@Composable
private fun BackgroundActivityRow() {
    val context = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val allowed = remember(resumeTick) { BackgroundActivity.isAllowed(context) }
    SettingRow(
        icon = Icons.Filled.Bolt,
        title = stringResource(R.string.background_activity),
        subtitle = stringResource(R.string.background_activity_sub),
        value = stringResource(
            if (allowed) {
                R.string.background_allowed
            } else {
                R.string.background_restricted
            },
        ),
        onClick = if (allowed) {
            null
        } else {
            { BackgroundActivity.request(context) }
        },
    )
}

@Composable
internal fun SettingsDownloadsBehaviorSection(
    settings: AppSettings,
    actions: SettingsActions,
) {
    SettingsGroup {
        BackgroundActivityRow()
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
                    actions.updateSettings {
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
                actions.updateSettings {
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
                    actions.updateSettings {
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
                actions.updateSettings { it.copy(wifiOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.BatteryChargingFull,
            title = stringResource(R.string.ui_charging_only_by_default),
            checked = settings.chargingOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(chargingOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.ui_allow_metered_networks),
            checked = settings.meteredAllowed,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(meteredAllowed = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.ui_automatic_retry),
            checked = settings.autoRetry,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoRetry = checked) }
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
                        actions.updateSettings {
                            it.copy(maxAutoRetries = value)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsDownloadsNetworkSection(
    settings: AppSettings,
    actions: SettingsActions,
) {
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.settings_auto_wifi_heavy),
            subtitle = stringResource(R.string.settings_auto_wifi_heavy_sub),
            checked = settings.autoWifiForHeavy,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoWifiForHeavy = checked) }
            },
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.settings_storage_budget),
                value = settings.storageBudgetGb,
                options = listOf(0, 2, 5, 10, 20, 50, 100),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings { it.copy(storageBudgetGb = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            DropdownField(
                label = stringResource(R.string.settings_retention),
                value = settings.retentionDays,
                options = listOf(0, 7, 30, 90, 180, 365),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings { it.copy(retentionDays = value) }
                },
            )
        }
    }
}

@Composable
internal fun SettingsAppearanceSection(
    settings: AppSettings,
    context: Context,
    actions: SettingsActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearancePreview(settings = settings)

        AccentSelectionRow(
            settings = settings,
            onSelect = { choice ->
                actions.updateSettings {
                    it.copy(seedColorArgb = choice.argb, dynamicColor = false)
                }
            },
        )

        SettingsGroup {
            SettingSwitch(
                icon = Icons.Filled.Palette,
                title = stringResource(R.string.ui_dynamic_color),
                subtitle = stringResource(
                    R.string.ui_material_you_wallpaper_colors_on_android_12_olde,
                ),
                checked = settings.dynamicColor &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(dynamicColor = checked) }
                },
                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            )
            SettingSwitch(
                icon = Icons.Filled.DarkMode,
                title = stringResource(R.string.appearance_dark_theme),
                subtitle = stringResource(
                    if (
                        settings.themeMode == ThemeMode.DARK ||
                        settings.themeMode == ThemeMode.AMOLED
                    ) {
                        R.string.state_on
                    } else {
                        R.string.adv_off
                    },
                ),
                checked = settings.themeMode == ThemeMode.DARK ||
                    settings.themeMode == ThemeMode.AMOLED,
                onCheckedChange = { checked ->
                    actions.updateSettings {
                        it.copy(
                            themeMode = if (checked) {
                                ThemeMode.DARK
                            } else {
                                ThemeMode.LIGHT
                            },
                        )
                    }
                },
            )
        }

        DropdownField(
            label = stringResource(R.string.appearance_theme_mode),
            value = settings.themeMode,
            options = ThemeMode.entries,
            optionLabel = { mode ->
                mode.name.lowercase().replaceFirstChar { it.uppercase() }
            },
            onValueChange = { mode ->
                actions.updateSettings { it.copy(themeMode = mode) }
            },
        )

        SectionTitle(stringResource(R.string.appearance_display))
        var language by remember { mutableStateOf(AppLanguage.current(context)) }
        val systemLabel = stringResource(R.string.language_system)
        val englishLabel = stringResource(R.string.language_english)
        val indonesianLabel = stringResource(R.string.language_indonesian)
        DropdownField(
            label = stringResource(R.string.appearance_language),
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
        SettingsGroup {
            SettingSwitch(
                icon = Icons.Filled.ViewAgenda,
                title = stringResource(R.string.ui_compact_download_cards),
                checked = settings.compactCards,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(compactCards = checked) }
                },
            )
            SettingSwitch(
                icon = Icons.Filled.Visibility,
                title = stringResource(R.string.ui_show_thumbnails),
                checked = settings.showThumbnails,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(showThumbnails = checked) }
                },
            )
        }
    }
}

@Composable
private fun AppearancePreview(settings: AppSettings) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(
                    "Summer Music",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    stringResource(R.string.appearance_sample_meta),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingContent = {
                MediaThumbnail(
                    url = "",
                    contentDescription = null,
                    modifier = Modifier.size(width = 96.dp, height = 56.dp),
                )
            },
            trailingContent = {
                Icon(Icons.Filled.Download, contentDescription = null)
            },
        )
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinearProgressIndicator(
                progress = { 0.62f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.appearance_sample_status),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "5.3 MB / 8.6 MB",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun AccentSelectionRow(
    settings: AppSettings,
    onSelect: (com.wyzro.cassandra.ui.theme.AccentChoice) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedChoice = AccentChoices.firstOrNull { it.argb == settings.seedColorArgb }
    val selectedLabel = if (settings.dynamicColor) {
        stringResource(R.string.ui_dynamic_color)
    } else {
        selectedChoice?.let { stringResource(it.nameRes) }
            ?: stringResource(R.string.appearance_accent)
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.appearance_accent)) },
            supportingContent = { Text(selectedLabel) },
            leadingContent = {
                Icon(
                    Icons.Filled.Circle,
                    contentDescription = null,
                    tint = if (settings.dynamicColor) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color(settings.seedColorArgb)
                    },
                )
            },
            trailingContent = {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            },
            modifier = Modifier.clickable(
                role = androidx.compose.ui.semantics.Role.Button,
            ) { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            AccentChoices.forEach { choice ->
                val selected = !settings.dynamicColor &&
                    settings.seedColorArgb == choice.argb
                DropdownMenuItem(
                    text = { Text(stringResource(choice.nameRes)) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Circle,
                            contentDescription = null,
                            tint = Color(choice.argb),
                        )
                    },
                    trailingIcon = {
                        RadioButton(selected = selected, onClick = null)
                    },
                    onClick = {
                        onSelect(choice)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsAccessibilitySection(
    settings: AppSettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_accessibility))
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.Subtitles,
            title = stringResource(R.string.a11y_caption_first),
            subtitle = stringResource(R.string.a11y_caption_first_sub),
            checked = settings.captionFirst,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(captionFirst = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Visibility,
            title = stringResource(R.string.a11y_high_contrast),
            checked = settings.highContrast,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(highContrast = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.a11y_reduce_motion),
            checked = settings.reduceMotion,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(reduceMotion = checked) }
            },
        )
    }
}

@Composable
internal fun SettingsPrivacySection(
    settings: AppSettings,
    context: Context,
    actions: SettingsActions,
) {
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.VisibilityOff,
            title = stringResource(R.string.ui_incognito_downloads),
            subtitle = stringResource(R.string.ui_suppress_stored_logs_thumbnails_and_finished_his),
            checked = settings.incognito,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(incognito = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.ui_download_notifications),
            checked = settings.notificationsEnabled,
            onCheckedChange = { checked ->
                actions.updateSettings {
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
                actions.updateSettings { it.copy(secureScreen = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.History,
            title = stringResource(R.string.ui_keep_download_history),
            subtitle = stringResource(R.string.ui_turning_this_off_clears_finished_history_now),
            checked = settings.keepHistory,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(keepHistory = checked) }
                if (!checked) actions.clearHistory()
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
                        actions.updateSettings {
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
                    actions.updateSettings {
                        it.copy(logRetentionDays = value)
                    }
                },
            )
        }
    }
}

@Composable
internal fun SettingsAdvancedToggle(
    advancedExpandedState: MutableState<Boolean>,
) {
    var advancedExpanded by advancedExpandedState
    FilledTonalButton(onClick = { advancedExpanded = !advancedExpanded },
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

@Composable
internal fun SettingsEngineSection(
    settings: AppSettings,
    engineState: EngineState,
    actions: SettingsActions,
) {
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
                        EngineState.UPDATE_STUCK -> "Update stuck, restart app"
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
                    actions.updateSettings {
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
                actions.updateSettings {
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
                actions.updateSettings {
                    it.copy(autoUpdateEngine = checked)
                }
            },
        )
        PotProviderSettings(settings = settings, actions = actions)
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(onClick = actions.initializeEngine,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.ui_initialize))
            }
            Button(onClick = actions.updateEngine,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.ui_update_now))
            }
        }
    }
}

/**
 * External PO token provider: off by default, configured with the
 * address of a provider server the user runs or trusts. The address
 * is excluded from backups and redacted from logs.
 */
@Composable
internal fun PotProviderSettings(
    settings: AppSettings,
    actions: SettingsActions,
) {
    val scope = rememberCoroutineScope()
    var baseUrlText by rememberSaveable { mutableStateOf(settings.potProviderBaseUrl) }
    var baseUrlDirty by rememberSaveable { mutableStateOf(false) }
    var lastSyncedUrl by rememberSaveable {
        mutableStateOf(settings.potProviderBaseUrl)
    }
    var pingState by rememberSaveable { mutableStateOf("idle") }
    // Follow external changes (initial load, backup import) unless the
    // user is mid-edit; local edits persist after a short pause.
    LaunchedEffect(settings.potProviderBaseUrl) {
        if (settings.potProviderBaseUrl != lastSyncedUrl && !baseUrlDirty) {
            baseUrlText = settings.potProviderBaseUrl
            lastSyncedUrl = settings.potProviderBaseUrl
        }
    }
    LaunchedEffect(baseUrlText) {
        if (!baseUrlDirty) return@LaunchedEffect
        delay(500)
        val value = baseUrlText.trim()
        lastSyncedUrl = value
        baseUrlDirty = false
        actions.updateSettings { it.copy(potProviderBaseUrl = value) }
    }
    val normalizedUrl = PotProviderUrl.normalize(baseUrlText)
    val urlInvalid = baseUrlText.isNotBlank() && normalizedUrl == null
    SettingSwitch(
        icon = Icons.Filled.Link,
        title = stringResource(R.string.pot_provider_title),
        subtitle = stringResource(R.string.pot_provider_subtitle),
        checked = settings.potProviderEnabled,
        onCheckedChange = { checked ->
            val value = baseUrlText.trim()
            actions.updateSettings {
                it.copy(
                    potProviderEnabled = checked,
                    potProviderBaseUrl = value,
                )
            }
        },
    )
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedTextField(
            value = baseUrlText,
            onValueChange = {
                baseUrlText = it
                baseUrlDirty = true
                pingState = "idle"
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.pot_provider_url_label)) },
            placeholder = { Text("http://127.0.0.1:4416") },
            supportingText = {
                Text(
                    if (urlInvalid) {
                        stringResource(R.string.pot_provider_url_invalid)
                    } else {
                        stringResource(R.string.pot_provider_url_hint)
                    },
                )
            },
            isError = urlInvalid,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    val value = baseUrlText.trim()
                    actions.updateSettings {
                        it.copy(potProviderBaseUrl = value)
                    }
                    pingState = "testing"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            PotProviderPing.ping(value)
                        }
                        pingState = when (result) {
                            PotPingResult.OK -> "ok"
                            PotPingResult.INVALID_URL -> "invalid"
                            PotPingResult.UNREACHABLE -> "unreachable"
                            PotPingResult.BAD_RESPONSE -> "bad"
                        }
                    }
                },
                enabled = normalizedUrl != null && pingState != "testing",
            ) {
                Text(stringResource(R.string.pot_provider_test))
            }
            val statusText = when {
                settings.potProviderEnabled && normalizedUrl == null ->
                    stringResource(R.string.pot_status_needs_url)
                pingState == "testing" ->
                    stringResource(R.string.pot_status_testing)
                pingState == "ok" -> stringResource(R.string.pot_status_ok)
                pingState == "unreachable" ->
                    stringResource(R.string.pot_status_unreachable)
                pingState == "bad" -> stringResource(R.string.pot_status_bad)
                pingState == "invalid" ->
                    stringResource(R.string.pot_provider_url_invalid)
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (pingState == "ok") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.pot_provider_disclosure),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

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

@Composable
internal fun SettingsDialogsHost(
    settings: AppSettings,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    observedSources: List<ObservedSourceUi>,
    context: Context,
    tasks: List<TaskSummary>,
    templateEditorIdState: MutableState<String?>,
    creatingTemplateState: MutableState<Boolean>,
    observedEditorIdState: MutableState<String?>,
    creatingObservedState: MutableState<Boolean>,
    clearAction: ClearAction?,
    clearActionNameState: MutableState<String?>,
    showDeleteDuplicatesState: MutableState<Boolean>,
    showLicenseState: MutableState<Boolean>,
    showNoticesState: MutableState<Boolean>,
    actions: SettingsActions,
) {
    var templateEditorId by templateEditorIdState
    var creatingTemplate by creatingTemplateState
    var observedEditorId by observedEditorIdState
    var creatingObserved by creatingObservedState
    var clearActionName by clearActionNameState
    var showDeleteDuplicates by showDeleteDuplicatesState
    var showLicense by showLicenseState
    var showNotices by showNoticesState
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
        AlertDialog(
            onDismissRequest = { showDeleteDuplicates = false },
            title = { Text(stringResource(R.string.duplicates_confirm_title)) },
            text = { Text(stringResource(R.string.duplicates_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                        LibraryInsights.duplicateGroups(tasks).forEach { group ->
                            group.removable.forEach {
                                actions.remove(it.id, true)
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
internal fun SettingsTopBar(
    selectedCategory: SettingsCategory?,
    onBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    onBackToCategories: () -> Unit,
) {
    PageTopBar(
        title = selectedCategory?.let { categoryLabel(it) } ?: stringResource(R.string.cat_settings),
        large = selectedCategory == null ||
            selectedCategory == SettingsCategory.APPEARANCE,
        scrollBehavior = scrollBehavior,
        navigationIcon = {
            IconButton(
                onClick = if (selectedCategory != null) onBackToCategories else onBack,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(
                        if (selectedCategory != null) {
                            R.string.ui_back_to_settings_categories
                        } else {
                            R.string.ui_back
                        },
                    ),
                )
            }
        },
    )
}
