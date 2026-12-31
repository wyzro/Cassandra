package com.wyzro.cassandra.feature.settings

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.feature.SettingsRoute
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.changelog.Changelog
import com.wyzro.cassandra.feature.changelog.ChangelogDialog
import com.wyzro.cassandra.feature.changelog.WhatsNewPolicy
import com.wyzro.cassandra.feature.changelog.WhatsNewStore
import com.wyzro.cassandra.feature.options.AdvancedCategory
import com.wyzro.cassandra.feature.options.AdvancedCategoryPage
import com.wyzro.cassandra.feature.options.AdvancedOptions
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.feature.options.advancedFields
import com.wyzro.cassandra.feature.options.allConfigFields
import com.wyzro.cassandra.feature.options.commonFields
import com.wyzro.cassandra.feature.options.modifiedFieldCount
import com.wyzro.cassandra.feature.options.resetFields
import com.wyzro.cassandra.feature.options.validateFullOptions
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.PageTopBar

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
    val runHealthCheck: (HealthPlatformSnapshot, HealthCookieSummary) -> Unit = { _, _ -> },
    val repairApp: () -> Unit = {},
    val verifyDownloads: () -> Unit = {},
    val prepareDiagnosticsExport: (HealthDiagnosticsRequest, () -> Unit) -> Unit = { _, _ -> },
    val writePendingDiagnostics: (String?) -> Unit = {},
    val canInstallPackages: () -> Boolean = { false },
    val openPackageInstaller: (String) -> Boolean = { false },
    val openInstallPermissionSettings: () -> Boolean = { false },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsRoute,
    onBack: () -> Unit = {},
    onOpenCookieProfiles: () -> Unit,
    openAdvancedOptions: Boolean = false,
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
            runHealthCheck = viewModel::runHealthCheck,
            repairApp = viewModel::repairApp,
            verifyDownloads = viewModel::verifyDownloads,
            prepareDiagnosticsExport = viewModel::prepareDiagnosticsExport,
            writePendingDiagnostics = viewModel::writePendingDiagnostics,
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
    val syncedOptionsState = rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var syncedOptions by syncedOptionsState
    LaunchedEffect(settingsState) {
        val loaded = settingsState as? SettingsState.Loaded ?: return@LaunchedEffect
        if (!defaultOptionsLoaded) {
            defaultOptions = loaded.settings.defaultOptions
            syncedOptions = loaded.settings.defaultOptions
            defaultOptionsLoaded = true
        }
    }
    // External changes (backup import, another save) refresh the
    // editor only while it holds no unsaved edits of its own.
    LaunchedEffect(settings.defaultOptions) {
        if (defaultOptionsLoaded && defaultOptions == syncedOptions) {
            defaultOptions = settings.defaultOptions
        }
        if (defaultOptionsLoaded) syncedOptions = settings.defaultOptions
    }
    val showAdvancedDefaultsState = rememberSaveable {
        mutableStateOf(openAdvancedOptions)
    }
    var showAdvancedDefaults by showAdvancedDefaultsState
    val showDefaultOptionsState = rememberSaveable { mutableStateOf(false) }
    var showDefaultOptions by showDefaultOptionsState
    var confirmResetAdvanced by rememberSaveable { mutableStateOf(false) }
    var advancedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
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
    val showWhatsNewState = rememberSaveable { mutableStateOf(false) }
    var showWhatsNew by showWhatsNewState
    var resumeTick by remember { mutableIntStateOf(0) }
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
    val healthState by viewModel.healthState.collectAsStateWithLifecycle()
    val selectedCategoryNameState = rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCategoryName by selectedCategoryNameState
    val searchQueryState = rememberSaveable { mutableStateOf("") }
    var searchQuery by searchQueryState
    val selectedCategory = SettingsCategory.entries.firstOrNull { it.name == selectedCategoryName }
    val selectedFeaturePageNameState = rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFeaturePageName by selectedFeaturePageNameState
    val selectedFeaturePage = SettingsFeaturePage.entries
        .firstOrNull { it.name == selectedFeaturePageName }
    val showAdvanced = selectedCategory == SettingsCategory.ADVANCED
    val defaultsDirty = defaultOptionsLoaded &&
        defaultOptions != syncedOptions
    var pendingExit by rememberSaveable { mutableStateOf<String?>(null) }
    fun requestExitAdvanced() {
        when {
            defaultsDirty -> pendingExit =
                if (openAdvancedOptions) "advanced-return" else "advanced"
            // Opened directly from a download: Back returns there
            // instead of landing on the Settings root.
            openAdvancedOptions -> onBack()
            else -> showAdvancedDefaults = false
        }
    }
    fun requestExitDefaultOptions() {
        if (defaultsDirty) pendingExit = "default" else showDefaultOptions = false
    }
    fun requestExitCategory() {
        if (selectedFeaturePage != null) {
            selectedFeaturePageName = null
            return
        }
        if (defaultsDirty &&
            selectedCategory in setOf(
                SettingsCategory.DOWNLOADS,
                SettingsCategory.ADVANCED,
            )
        ) {
            pendingExit = "category"
        } else {
            selectedCategoryName = null
        }
    }
    fun finishPendingExit() {
        when (pendingExit) {
            "advanced" -> showAdvancedDefaults = false
            "advanced-return" -> {
                pendingExit = null
                onBack()
                return
            }
            "default" -> showDefaultOptions = false
            "category" -> {
                selectedFeaturePageName = null
                selectedCategoryName = null
            }
        }
        pendingExit = null
    }
    com.wyzro.cassandra.ui.PredictiveBack(
        enabled = showAdvancedDefaults && advancedCategoryName == null,
    ) {
        requestExitAdvanced()
    }
    com.wyzro.cassandra.ui.PredictiveBack(enabled = showDefaultOptions) {
        requestExitDefaultOptions()
    }
    com.wyzro.cassandra.ui.PredictiveBack(
        enabled = (selectedCategory != null || selectedFeaturePage != null) &&
            !showAdvancedDefaults && !showDefaultOptions,
    ) {
        requestExitCategory()
    }
    if (pendingExit != null) {
        AlertDialog(
            onDismissRequest = { pendingExit = null },
            title = { Text(stringResource(R.string.advanced_unsaved_title)) },
            text = { Text(stringResource(R.string.advanced_unsaved_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val error = Arguments.validateOptions(defaultOptions)
                        if (error != null) {
                            actions.showMessage(error)
                            pendingExit = null
                        } else {
                            actions.updateSettings {
                                it.copy(defaultOptions = defaultOptions)
                            }
                            // syncedOptions catches up from the
                            // stored settings once the write lands;
                            // claiming it now would hide a failed
                            // save behind a clean baseline.
                            finishPendingExit()
                        }
                    },
                ) {
                    Text(stringResource(R.string.advanced_unsaved_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        defaultOptions = syncedOptions
                        finishPendingExit()
                    },
                ) {
                    Text(stringResource(R.string.advanced_unsaved_discard))
                }
            },
        )
    }

    val destinationTargetState = rememberSaveable { mutableStateOf("default") }

    var destinationTarget by destinationTargetState
    val launchers = rememberSettingsLaunchers(context, resources, destinationTarget, actions)
    val destinationLauncher = launchers.destination
    val backupExportLauncher = launchers.backupExport
    val diagnosticsExportLauncher = launchers.diagnosticsExport
    val backupImportLauncher = launchers.backupImport

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    val normalizedQuery = searchQuery.trim().lowercase()

    if (showDefaultOptions) {
        ConfigPopup(
            title = stringResource(R.string.ui_default_download_options),
            subtitle = stringResource(R.string.cat_downloads),
            dirty = defaultOptions != syncedOptions,
            modifiedCount = modifiedFieldCount(
                commonFields,
                DownloadOptions(),
                defaultOptions,
            ),
            validationError = validateFullOptions(defaultOptions, syncedOptions),
            saveLabel = stringResource(R.string.ui_save_defaults),
            resetLabel = stringResource(R.string.ui_reset),
            onReset = { defaultOptions = resetFields(commonFields, DownloadOptions(), defaultOptions) },
            onCancel = {
                defaultOptions = syncedOptions
                showDefaultOptions = false
            },
            onSave = {
                // No optimistic baseline or success message: the
                // stored settings flow confirms the save, and a
                // rejected write leaves the draft visibly dirty.
                actions.updateSettings {
                    it.copy(defaultOptions = defaultOptions)
                }
                showDefaultOptions = false
            },
        ) {
            DownloadOptionsEditor(
                options = defaultOptions,
                onOptionsChange = { defaultOptions = it },
                cookieProfiles = cookieProfiles,
                templates = templates,
                showAdvanced = false,
                onApplyTemplate = { template ->
                    val candidate = defaultOptions.applyTemplate(template)
                    val error = Arguments.validateFormOptions(candidate)
                    if (error != null) {
                        actions.showMessage(error)
                    } else {
                        defaultOptions = candidate
                    }
                },
            )
        }
    }

    val advancedCategory = AdvancedCategory.entries
        .firstOrNull { it.name == advancedCategoryName }
    if (showAdvancedDefaults && advancedCategory != null) {
        AdvancedCategoryPage(
            category = advancedCategory,
            options = defaultOptions,
            defaultOptions = DownloadOptions(),
            standalone = true,
            onBack = { advancedCategoryName = null },
            onSaveOptions = { saved ->
                defaultOptions = saved
                actions.updateSettings {
                    it.copy(defaultOptions = saved)
                }
            },
        )
        return
    }

    if (showAdvancedDefaults) {
        Scaffold(
            topBar = {
                PageTopBar(
                    title = stringResource(R.string.preview_advanced),
                    subtitle = stringResource(
                        R.string.settings_advanced_defaults_sub,
                    ),
                    navigationIcon = {
                        IconButton(onClick = { requestExitAdvanced() }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(
                                    R.string.ui_back,
                                ),
                            )
                        }
                    },
                    actions = {
                        AdvancedOverflowAction(
                            canReset = modifiedFieldCount(
                                advancedFields,
                                DownloadOptions(),
                                defaultOptions,
                            ) > 0,
                            onReset = { confirmResetAdvanced = true },
                        )
                    },
                )
            },
        ) { padding ->
            AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().imePadding(),
                    contentPadding = PaddingValues(
                        horizontal = layout.pagePadding,
                        vertical = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            stringResource(
                                R.string.settings_advanced_defaults_note,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    item {
                        AdvancedOptions(
                            options = defaultOptions,
                            onOptionsChange = { saved ->
                                defaultOptions = saved
                                actions.updateSettings {
                                    it.copy(defaultOptions = saved)
                                }
                            },
                            onSaveOptions = { saved ->
                                defaultOptions = saved
                                actions.updateSettings {
                                    it.copy(defaultOptions = saved)
                                }
                            },
                            controlledCategoryName = advancedCategoryName,
                            onCategoryNameChange = { advancedCategoryName = it },
                        )
                    }
                }
            }
        }
        if (confirmResetAdvanced) {
            AlertDialog(
                onDismissRequest = { confirmResetAdvanced = false },
                title = { Text(stringResource(R.string.advanced_reset_options)) },
                text = { Text(stringResource(R.string.advanced_reset_body)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val reset = resetFields(
                                advancedFields,
                                DownloadOptions(),
                                defaultOptions,
                            )
                            defaultOptions = reset
                            actions.updateSettings {
                                it.copy(defaultOptions = reset)
                            }
                            confirmResetAdvanced = false
                        },
                    ) {
                        Text(stringResource(R.string.ui_reset))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmResetAdvanced = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        return
    }

    // Every Settings page uses the regular top bar, like the rest of the
    // app: a large title only pushed the content down on these short pages.
    Scaffold(
        topBar = {
            SettingsTopBar(
                selectedCategory = selectedCategory,
                selectedFeaturePage = selectedFeaturePage,
                onBack = onBack,
                onBackToCategories = { requestExitCategory() },
            )
        },
    ) { padding ->
        AdaptivePage(
            modifier = Modifier.padding(padding),
            expandedMaxWidth = 1040.dp,
        ) { layout ->
        val reduceMotion = com.wyzro.cassandra.ui
            .rememberEffectiveReduceMotion(settings.reduceMotion)
        // Expanded widths show categories and detail side by side;
        // compact and medium keep the single-page flow.
        val twoPane = layout.isExpanded
        Row(modifier = Modifier.fillMaxSize()) {
        if (twoPane) {
            LazyColumn(
                modifier = Modifier.width(320.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = 16.dp,
                    vertical = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SettingsSearchField(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                    )
                }
                if (normalizedQuery.isBlank()) item {
                    SettingsCategoryList(
                        onCategorySelected = {
                            selectedFeaturePageName = null
                            selectedCategoryName = it
                        },
                        cookieCount = cookieProfiles.size,
                        onOpenCookieProfiles = onOpenCookieProfiles,
                        selectedCategoryName = selectedCategoryName
                            ?: SettingsCategory.DOWNLOADS.name,
                    )
                } else item {
                    SettingsSearchResults(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onCategorySelected = {
                            selectedFeaturePageName = null
                            selectedCategoryName = it
                        },
                        onOpenCookieProfiles = onOpenCookieProfiles,
                        onOpenAdvancedDefaults = {
                            showAdvancedDefaults = true
                        },
                        onOpenFeaturePage = {
                            selectedFeaturePageName = it.name
                        },
                    )
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
        AnimatedContent(
            targetState = selectedCategoryName + "/" + selectedFeaturePageName,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    val forward = !targetState.startsWith("null/")
                    (slideInHorizontally(tween(300)) {
                        if (forward) it / 4 else -it / 4
                    } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300)) {
                            if (forward) -it / 4 else it / 4
                        } + fadeOut(tween(300)))
                }
            },
            label = "settingsCategory",
        ) { categoryName ->
        val animatedCategory = SettingsCategory.entries
            .firstOrNull { it.name == categoryName.substringBefore("/") }
            ?: if (twoPane &&
                categoryName.substringAfter("/") == "null"
            ) {
                SettingsCategory.DOWNLOADS
            } else {
                null
            }
        val animatedFeaturePage = SettingsFeaturePage.entries
            .firstOrNull { it.name == categoryName.substringAfter("/") }
        val animatedShowAdvanced =
            animatedCategory == SettingsCategory.ADVANCED &&
                animatedFeaturePage == null
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(
                horizontal = layout.pagePadding,
                vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val recovery = settingsRecovery as? SettingsRecoveryState.Corrupt
            if (recovery != null) item {
                val fileCopy =
                    recovery.kind == SettingsRecoveryState.Corrupt.Kind.FILE
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_recovery_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(
                                if (fileCopy) {
                                    R.string.settings_recovery_file_body
                                } else {
                                    R.string.settings_recovery_body
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!fileCopy) {
                                Button(onClick = viewModel::restoreCorruptSettings) {
                                    Text(
                                        stringResource(
                                            R.string.settings_recovery_restore,
                                        ),
                                    )
                                }
                            }
                            TextButton(onClick = viewModel::discardCorruptSettings) {
                                Text(
                                    stringResource(
                                        if (fileCopy) {
                                            R.string.settings_recovery_dismiss
                                        } else {
                                            R.string.settings_recovery_discard
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (!twoPane && animatedCategory == null) item {
                SettingsSearchField(
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                )
            }

            if (!twoPane && animatedCategory == null &&
                normalizedQuery.isBlank()
            ) item {
                SettingsCategoryList(
                    onCategorySelected = {
                        selectedFeaturePageName = null
                        selectedCategoryName = it
                    },
                    cookieCount = cookieProfiles.size,
                    onOpenCookieProfiles = onOpenCookieProfiles,
                )
            }

            if (!twoPane && animatedCategory == null &&
                normalizedQuery.isNotBlank()
            ) item {
                SettingsSearchResults(
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    onCategorySelected = {
                        selectedFeaturePageName = null
                        selectedCategoryName = it
                    },
                    onOpenCookieProfiles = onOpenCookieProfiles,
                    onOpenAdvancedDefaults = {
                        showAdvancedDefaults = true
                    },
                    onOpenFeaturePage = { selectedFeaturePageName = it.name },
                )
            }

            if (animatedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsDefaultsSection(
                    defaultOptions = defaultOptions,
                    onOpenDefaultOptions = { showDefaultOptions = true },
                )
            }

            if (animatedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsDownloadsBehaviorSection(
                    queue = settings.queue,
                    general = settings.general,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.DOWNLOADS) item {
                SettingsNotificationsSection(
                    queue = settings.queue,
                    context = context,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.STORAGE) item {
                SettingsStorageSection(
                    storageBudgetGb = settings.storageBudgetGb,
                    insightsFlow = viewModel.storageInsights,
                    onShowDeleteDuplicates = { showDeleteDuplicates = true },
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.STORAGE) item {
                SettingsDestinationSection(
                    destination = settings.destination,
                    onDestinationTargetChange = { destinationTarget = it },
                    destinationLauncher = destinationLauncher,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.STORAGE) item {
                SettingsStorageLimitsSection(
                    queue = settings.queue,
                    privacy = settings.privacy,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.STORAGE) item {
                SettingsCleanupSection(
                    onClearAction = { clearActionName = it.name },
                )
            }

            if (animatedCategory == SettingsCategory.APPEARANCE) item {
                SettingsAppearanceSection(
                    appearance = settings.appearance,
                    context = context,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.APPEARANCE) item {
                SettingsAccessibilitySection(
                    appearance = settings.appearance,
                    general = settings.general,
                    actions = actions,
                )
            }

            if (animatedCategory == SettingsCategory.PRIVACY) item {
                SettingsPrivacySection(
                    privacy = settings.privacy,
                    queue = settings.queue,
                    context = context,
                    actions = actions,
                )
            }

            if (animatedShowAdvanced) item {
                SettingsAdvancedDefaultsSection(
                    defaultOptions = defaultOptions,
                    onOpenAdvancedDefaults = {
                        showAdvancedDefaults = true
                    },
                )
            }

            if (animatedShowAdvanced) item {
                SettingsAdvancedMenuSection(
                    engineVersion = settings.engineVersion,
                    potProviderEnabled = settings.potProviderEnabled,
                    safeMode = settings.safeMode,
                    automationEnabled = settings.automationEnabled,
                    templateCount = templates.size,
                    observedCount = observedSources.size,
                    onOpenFeaturePage = { selectedFeaturePageName = it.name },
                )
            }

            if (animatedFeaturePage == SettingsFeaturePage.ENGINE) item {
                SettingsEngineSection(
                    engine = settings.engine,
                    engineState = engineState,
                    actions = actions,
                )
            }

            if (animatedFeaturePage == SettingsFeaturePage.PO_TOKEN) item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PotProviderSettings(engine = settings.engine, actions = actions)
                }
            }

            if (animatedFeaturePage == SettingsFeaturePage.HEALTH) item {
                SettingsHealthSection(
                    state = healthState,
                    safeMode = settings.safeMode,
                    destinationUri = settings.destinationUri,
                    destinationLabel = settings.destinationLabel,
                    cookieProfiles = cookieProfiles,
                    appVersion = appVersion,
                    diagnosticsLauncher = diagnosticsExportLauncher,
                    actions = actions,
                    onOpenCategory = {
                        selectedFeaturePageName = null
                        selectedCategoryName = it.name
                    },
                    onOpenCookieProfiles = onOpenCookieProfiles,
                )
            }

            if (animatedFeaturePage == SettingsFeaturePage.AUTOMATION) item {
                SettingsAutomationSection(
                    general = settings.general,
                    actions = actions,
                )
            }

            settingsTemplatesSection(
                showAdvanced = animatedFeaturePage == SettingsFeaturePage.TEMPLATES,
                templates = templates,
                onEditTemplate = { templateEditorId = it },
                onCreateTemplate = { creatingTemplate = true },
                actions = actions,
            )
            settingsObservedSourcesSection(
                showAdvanced = animatedFeaturePage == SettingsFeaturePage.OBSERVED,
                observedSources = observedSources,
                onEditObservedSource = { observedEditorId = it },
                onCreateObservedSource = { creatingObserved = true },
                actions = actions,
            )
            if (animatedCategory == SettingsCategory.ABOUT) item {
                AboutSection(
                    engineVersion = settings.engineVersion,
                    appUpdateChannel = settings.appUpdateChannel,
                    appVersion = appVersion,
                    appUpdate = appUpdate,
                    resumeTick = resumeTick,
                    onShowLicense = { showLicense = true },
                    onShowNotices = { showNotices = true },
                    onShowWhatsNew = { showWhatsNew = true },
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

            if (animatedCategory == SettingsCategory.BACKUP) item {
                SettingsBackupSection(
                    backupExportLauncher = backupExportLauncher,
                    backupImportLauncher = backupImportLauncher,
                    actions = actions,
                )
            }
        }
        }
        }
        }
        }
    }

    SettingsDialogsHost(
        defaultOptions = settings.defaultOptions,
        cookieProfiles = cookieProfiles,
        templates = templates,
        observedSources = observedSources,
        context = context,
        insightsFlow = viewModel.storageInsights,
        clearAction = clearAction,
        state = SettingsDialogState(
            templateEditorId = templateEditorId,
            onTemplateEditorIdChange = { templateEditorId = it },
            creatingTemplate = creatingTemplate,
            onCreatingTemplateChange = { creatingTemplate = it },
            observedEditorId = observedEditorId,
            onObservedEditorIdChange = { observedEditorId = it },
            creatingObserved = creatingObserved,
            onCreatingObservedChange = { creatingObserved = it },
            onClearActionNameChange = { clearActionName = it },
            showDeleteDuplicates = showDeleteDuplicates,
            onShowDeleteDuplicatesChange = { showDeleteDuplicates = it },
            showLicense = showLicense,
            onShowLicenseChange = { showLicense = it },
            showNotices = showNotices,
            onShowNoticesChange = { showNotices = it },
        ),
        actions = actions,
    )

    if (showWhatsNew) {
        ChangelogDialog(
            currentVersionName = appVersion,
            onDismiss = {
                showWhatsNew = false
                // Reading it here also clears a pending Home notice.
                val code = runCatching {
                    val info = context.packageManager
                        .getPackageInfo(context.packageName, 0)
                    if (
                        android.os.Build.VERSION.SDK_INT >=
                        android.os.Build.VERSION_CODES.P
                    ) {
                        info.longVersionCode.toInt()
                    } else {
                        @Suppress("DEPRECATION")
                        info.versionCode
                    }
                }.getOrDefault(0)
                if (code > 0) {
                    WhatsNewStore(context).save(
                        WhatsNewPolicy.onAcknowledged(code),
                    )
                }
            },
            onViewFullChangelog = {
                showWhatsNew = false
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Changelog.releaseUrl(appVersion).toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

@Composable
internal fun SettingsTopBar(
    selectedCategory: SettingsCategory?,
    selectedFeaturePage: SettingsFeaturePage? = null,
    onBack: () -> Unit,
    onBackToCategories: () -> Unit,
) {
    PageTopBar(
        title = selectedFeaturePage?.let { featurePageLabel(it) }
            ?: selectedCategory?.let { categoryLabel(it) }
            ?: stringResource(R.string.cat_settings),
        subtitle = if (selectedFeaturePage != null) {
            stringResource(R.string.settings_advanced)
        } else {
            ""
        },
        navigationIcon = {
            IconButton(
                onClick = if (selectedCategory != null || selectedFeaturePage != null) {
                    onBackToCategories
                } else {
                    onBack
                },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(
                        if (selectedCategory != null || selectedFeaturePage != null) {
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

/** Page-level actions for Advanced options, kept out of the content. */
@Composable
private fun AdvancedOverflowAction(
    canReset: Boolean,
    onReset: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = stringResource(
                    R.string.advanced_more_actions,
                ),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(R.string.advanced_reset_options))
                },
                leadingIcon = {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                },
                enabled = canReset,
                onClick = {
                    expanded = false
                    onReset()
                },
            )
        }
    }
}
