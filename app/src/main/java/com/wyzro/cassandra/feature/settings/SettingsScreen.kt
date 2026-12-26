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
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.SettingsRoute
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
    val pingPotProvider: (String, (PotPingResult) -> Unit) -> Unit = { _, _ -> },
    val normalizePotProviderUrl: (String) -> String? = { null },
    val canInstallPackages: () -> Boolean = { false },
    val openPackageInstaller: (String) -> Boolean = { false },
    val openInstallPermissionSettings: () -> Boolean = { false },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsRoute,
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
            pingPotProvider = viewModel::pingPotProvider,
            normalizePotProviderUrl = viewModel::normalizePotProviderUrl,
            canInstallPackages = viewModel::canInstallPackages,
            openPackageInstaller = viewModel::openPackageInstaller,
            openInstallPermissionSettings = viewModel::openInstallPermissionSettings,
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
                    canInstallPackages = actions.canInstallPackages,
                    openPackageInstaller = actions.openPackageInstaller,
                    openInstallPermissionSettings = actions.openInstallPermissionSettings,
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
        clearAction = clearAction,
        state = SettingsDialogState(
            templateEditorId = templateEditorIdState,
            creatingTemplate = creatingTemplateState,
            observedEditorId = observedEditorIdState,
            creatingObserved = creatingObservedState,
            clearActionName = clearActionNameState,
            showDeleteDuplicates = showDeleteDuplicatesState,
            showLicense = showLicenseState,
            showNotices = showNoticesState,
        ),
        actions = actions,
    )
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
