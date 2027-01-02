package com.wyzro.cassandra.feature.home

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.UpdateSeverity
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DeArrowBranding
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.SponsorSegment
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LinkImportError
import com.wyzro.cassandra.core.util.LinkImportOutcome
import com.wyzro.cassandra.core.util.LinkImportResult
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CookieFailureAction
import com.wyzro.cassandra.feature.HomeRoute
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.QueuedEvent
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.changelog.Changelog
import com.wyzro.cassandra.feature.changelog.WhatsNewDecision
import com.wyzro.cassandra.feature.changelog.WhatsNewDialog
import com.wyzro.cassandra.feature.changelog.WhatsNewNotice
import com.wyzro.cassandra.feature.changelog.WhatsNewPolicy
import com.wyzro.cassandra.feature.changelog.WhatsNewRecord
import com.wyzro.cassandra.feature.changelog.WhatsNewStore
import com.wyzro.cassandra.feature.launchGuarded
import com.wyzro.cassandra.feature.options.CommonOptions
import com.wyzro.cassandra.feature.options.DownloadFlowPage
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.UpdateBannerState
import com.wyzro.cassandra.ui.AccentIconButton
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.downloadStatusLabel
import com.wyzro.cassandra.ui.icons.filled.ContentPaste
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.ErrorOutline
import com.wyzro.cassandra.ui.icons.filled.FileUpload
import com.wyzro.cassandra.ui.icons.filled.Link

internal class HomeActions(
    val analyze: (String, DownloadOptions?, PlaylistEntry?) -> Unit,
    val search: (SearchSource, String, DownloadOptions?) -> Unit,
    val clearSearchResults: () -> Unit,
    val clearProbe: () -> Unit,
    val cancelProbe: () -> Unit,
    val cancelSearch: () -> Unit,
    val enqueueUrls: (
        String, DownloadOptions?, Long, Boolean, Boolean,
        List<String>?, Map<String, DownloadOptions>, String,
    ) -> Unit,
    val enqueueMetadata: (
        String, MediaMetadata, List<PlaylistEntry>, DownloadOptions,
        Long, Boolean?, Boolean?, Map<String, DownloadOptions>, String,
        (QueuedEvent?) -> Unit,
    ) -> Unit,
    val initializeEngine: () -> Unit,
    val updateSettings: ((AppSettings) -> AppSettings) -> Unit,
    val showMessage: (String) -> Unit,
    val importLinks: suspend (String) -> LinkImportOutcome,
    val communityVideoId: (String, String, String) -> String?,
    val communitySegments: suspend (String, String, String) -> List<SponsorSegment>,
    val communityBranding: suspend (String, String) -> DeArrowBranding?,
)

@Composable
internal fun rememberHomeActions(viewModel: HomeRoute): HomeActions = remember(viewModel) {
    HomeActions(
        analyze = { raw, opts, entry -> viewModel.analyze(raw, opts, entry) },
        search = viewModel::search,
        clearSearchResults = viewModel::clearSearchResults,
        clearProbe = viewModel::clearProbe,
        cancelProbe = viewModel::cancelProbe,
        cancelSearch = viewModel::cancelSearch,
        enqueueUrls = { raw, opts, at, remember, notify, ordered, perItem, destination ->
            viewModel.enqueueUrls(
                raw, opts, at, remember, notify, ordered, perItem, destination,
            )
        },
        enqueueMetadata = {
                url, metadata, entries, opts, at, wifi, charging, perItem,
                destination, onQueued,
            ->
            viewModel.enqueueMetadata(
                url, metadata, entries, opts, at, wifi, charging, perItem,
                destination, onQueued,
            )
        },
        initializeEngine = viewModel::initializeEngine,
        updateSettings = viewModel::updateSettings,
        showMessage = viewModel::showMessage,
        importLinks = viewModel::importLinks,
        communityVideoId = viewModel::communityVideoId,
        communitySegments = viewModel::communitySegments,
        communityBranding = viewModel::communityBranding,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeRoute,
    initialInput: String = "",
    onInitialInputHandled: () -> Unit = {},
    activeCount: Int = 0,
    showNavigationActions: Boolean = true,
    onOpenSettings: () -> Unit = {},
    onOpenAdvancedOptions: () -> Unit = {},
    onOpenCookieProfiles: () -> Unit = {},
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenSearch: (String) -> Unit = {},
    /** Debug-only banner preview: "normal" or "very_old". */
    updateBannerPreview: String? = null,
    /** Debug-only What's New preview: "popup" or "notice". */
    whatsNewPreview: String? = null,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeTasks by viewModel.activeQueueTasks.collectAsStateWithLifecycle()
    val recentTasks by viewModel.recentTasks.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val updateBanner by viewModel.updateBannerState.collectAsStateWithLifecycle()
    val appUpdate by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val actions = rememberHomeActions(viewModel)
    // No visible cancel while analyzing; system back stops it.
    // The entry sheet keeps its own dismiss handling.
    val analyzingWithoutEntry =
        (probeState as? ProbeState.Analyzing)?.previewEntry == null &&
            probeState is ProbeState.Analyzing
    BackHandler(enabled = analyzingWithoutEntry) {
        actions.cancelProbe()
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val appVersion = remember(context) {
        runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName.orEmpty()
        }.getOrDefault("")
    }
    // Automatic update check: throttled and fail-soft in the
    // controller, so entering Home (or switching channel) is enough.
    val loadedChannel = (settingsState as? SettingsState.Loaded)
        ?.settings?.appUpdateChannel
    LaunchedEffect(loadedChannel, updateBannerPreview) {
        if (loadedChannel != null && updateBannerPreview == null &&
            appVersion.isNotBlank()
        ) {
            viewModel.refreshUpdateBanner(appVersion)
        }
    }
    val previewBanner = remember(updateBannerPreview, appVersion) {
        updateBannerPreview?.let { preview ->
            val parts = appVersion.substringBefore("-").split(".")
                .map { it.toIntOrNull() ?: 0 }
            val minor = parts.getOrElse(1) { 0 }
            val ahead = if (preview == "very_old") 3 else 1
            UpdateBannerState(
                version = "${parts.getOrElse(0) { 0 }}.${minor + ahead}.0",
                currentVersion = appVersion,
                severity = if (preview == "very_old") {
                    UpdateSeverity.VERY_OLD
                } else {
                    UpdateSeverity.NORMAL
                },
            )
        }
    }
    val visibleBanner = previewBanner ?: updateBanner
    // Kept during the exit animation so dismissal shrinks the banner
    // instead of snapping the content below it upward.
    var lastBanner by remember { mutableStateOf<UpdateBannerState?>(null) }
    LaunchedEffect(visibleBanner) {
        if (visibleBanner != null) lastBanner = visibleBanner
    }

    // What's New: popup once after an update, then a quiet notice
    // if it was closed without confirming. The notice waits while
    // the update banner is up, so the two never stack.
    val appVersionCode = remember(context) {
        runCatching {
            val info = context.packageManager
                .getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
        }.getOrDefault(0)
    }
    val upgradedInstall = remember(context) {
        runCatching {
            val info = context.packageManager
                .getPackageInfo(context.packageName, 0)
            info.lastUpdateTime > info.firstInstallTime + 60_000
        }.getOrDefault(false)
    }
    val whatsNewStore = remember(context) { WhatsNewStore(context) }
    var whatsNewRecord by remember {
        mutableStateOf(WhatsNewRecord())
    }
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(appVersionCode, whatsNewPreview) {
        if (appVersionCode <= 0) return@LaunchedEffect
        when (whatsNewPreview) {
            "popup" -> showWhatsNew = true
            "notice" -> whatsNewRecord = WhatsNewPolicy
                .onPopupDismissed(appVersionCode)
            null -> {
                val (decision, record) = WhatsNewPolicy.evaluate(
                    whatsNewStore.load(),
                    appVersionCode,
                    upgradedInstall = upgradedInstall,
                )
                whatsNewRecord = record
                if (decision != WhatsNewDecision.POPUP) {
                    whatsNewStore.save(record)
                }
                if (decision == WhatsNewDecision.POPUP) {
                    showWhatsNew = true
                }
            }
        }
    }
    val whatsNewVersionName = if (whatsNewPreview != null) {
        Changelog.entries.first().versionName
    } else {
        appVersion
    }
    var noticeSettled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(800)
        noticeSettled = true
    }
    val whatsNewNoticeVisible = noticeSettled && !showWhatsNew &&
        WhatsNewPolicy.noticeVisible(
            whatsNewRecord,
            appVersionCode,
            updateBannerVisible = visibleBanner != null,
        )

    val inputState = rememberSaveable { mutableStateOf("") }
    var input by inputState
    val bulkFlowState = rememberSaveable { mutableStateOf("auto_video") }
    var bulkFlow by bulkFlowState
    val bulkSortState = rememberSaveable { mutableStateOf(BulkSort.ORIGINAL.name) }
    val bulkOverridesState = rememberSaveable {
        mutableStateOf<List<String>>(emptyList())
    }
    val searchSource = SearchSource.entries
        .firstOrNull { it.name == settings.lastSearchSource } ?: SearchSource.YOUTUBE
    val snackbarHostState = remember { SnackbarHostState() }
    val optionsState = rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var options by optionsState
    var optionsLoaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settingsState) {
        val loaded = settingsState as? SettingsState.Loaded ?: return@LaunchedEffect
        if (!optionsLoaded) {
            options = loaded.settings.defaultOptions
            optionsLoaded = true
        }
    }

    LaunchedEffect(initialInput) {
        val value = initialInput.trim()
        if (value.isNotBlank()) {
            input = value
            val currentSettings = viewModel.currentSettings()
            options = currentSettings.defaultOptions
            optionsLoaded = true
            if (Urls.extract(value).size <= 1) {
                val query = if (Urls.first(value) == null && !SearchSource.isSearchInput(value)) {
                    "ytsearch5:$value"
                } else {
                    value
                }
                viewModel.analyze(query, currentSettings.defaultOptions)
            }
            onInitialInputHandled()
        }
    }

    var importPreview by remember { mutableStateOf<LinkImportResult?>(null) }
    val batchImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launchGuarded(
                onFailure = {
                    viewModel.showMessage(
                        resources.getString(R.string.import_error_unreadable),
                    )
                },
            ) {
                val outcome = actions.importLinks(uri.toString())
                when (outcome) {
                    is LinkImportOutcome.Success -> importPreview = outcome.result
                    is LinkImportOutcome.Failure -> viewModel.showMessage(
                        resources.getString(
                            when (outcome.error) {
                                LinkImportError.EMPTY_FILE ->
                                    R.string.import_error_empty
                                LinkImportError.TOO_LARGE ->
                                    R.string.import_error_too_large
                                LinkImportError.INVALID_ENCODING ->
                                    R.string.import_error_encoding
                                LinkImportError.NO_LINKS ->
                                    R.string.ui_no_supported_links_were_found
                                LinkImportError.UNREADABLE ->
                                    R.string.import_error_unreadable
                            },
                        ),
                    )
                }
            }
        }
    }

    val detectedUrls = remember(input) { Urls.extract(input) }

    LaunchedEffect(viewModel) {
        viewModel.queuedEvent.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = when (event.count) {
                    0 -> resources.getString(
                        R.string.msg_nothing_added_to_queue,
                    )
                    1 -> resources.getString(R.string.home_queued)
                    else -> resources.getString(
                        R.string.home_queued_count,
                        event.count,
                    )
                },
                actionLabel = resources.getString(R.string.home_change),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.cancelQueued(event.taskIds)
                input = event.restoreInput
                event.changeUrl?.let { viewModel.analyze(it, options) }
            }
        }
    }

    var clipboardUrl by remember {
        mutableStateOf(clipboard.getText()?.text?.let { Urls.first(it) })
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, clipboard) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                clipboardUrl = clipboard.getText()?.text?.let { Urls.first(it) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var dismissedClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val effectiveReduceMotion = com.wyzro.cassandra.ui
        .rememberEffectiveReduceMotion(settings.reduceMotion)
    Scaffold(
        topBar = {
            HomeTopBar(
                activeCount,
                showNavigationActions,
                onOpenSettings,
                onOpenDownloads,
            )
        },
        bottomBar = {
            val url = clipboardUrl
            if (url != null && input.isBlank() &&
                dismissedClipboardUrl != url
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Button(
                        onClick = { actions.analyze(url, options, null) },
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            url,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AccentIconButton(onClick = { dismissedClipboardUrl = url }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.dismiss),
                        )
                    }
                }
            }
        },
    ) { padding ->
    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
    AdaptivePage { layout ->
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(
            horizontal = layout.pagePadding,
            vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (layout.isCompact) 12.dp else 16.dp),
    ) {
        item(key = "update-banner-and-input") {
            Column {
            AnimatedVisibility(
                visible = visibleBanner != null,
                enter = if (effectiveReduceMotion) {
                    fadeIn(tween(0))
                } else {
                    expandVertically(tween(220)) + fadeIn(tween(220))
                },
                exit = if (effectiveReduceMotion) {
                    fadeOut(tween(0))
                } else {
                    shrinkVertically(tween(220)) + fadeOut(tween(220))
                },
            ) {
                Column {
                (visibleBanner ?: lastBanner)?.let { banner ->
                UpdateBanner(
                    banner = banner,
                    appUpdate = if (previewBanner != null) {
                        AppUpdateState()
                    } else {
                        appUpdate
                    },
                    onLater = {
                        if (previewBanner == null) {
                            viewModel.dismissUpdateBanner()
                        }
                    },
                    onDownload = { canInstall, onReady, onPermission ->
                        if (previewBanner == null) {
                            viewModel.downloadAppUpdate(
                                canInstall,
                                onReady,
                                onPermission,
                            )
                        }
                    },
                    onInstallFailed = viewModel::markAppUpdateInstallFailed,
                    canInstallPackages = viewModel::canInstallPackages,
                    openPackageInstaller = viewModel::openPackageInstaller,
                    openInstallPermissionSettings =
                        viewModel::openInstallPermissionSettings,
                )
                Spacer(
                    Modifier.height(
                        if (layout.isCompact) 12.dp else 16.dp,
                    ),
                )
                }
                }
            }
            AnimatedVisibility(
                visible = whatsNewNoticeVisible,
                enter = if (effectiveReduceMotion) {
                    fadeIn(tween(0))
                } else {
                    expandVertically(tween(220)) + fadeIn(tween(220))
                },
                exit = if (effectiveReduceMotion) {
                    fadeOut(tween(0))
                } else {
                    shrinkVertically(tween(220)) + fadeOut(tween(220))
                },
            ) {
                Column {
                    WhatsNewNotice(
                        versionName = whatsNewVersionName,
                        onView = { showWhatsNew = true },
                        onDismiss = {
                            val record = WhatsNewPolicy
                                .onAcknowledged(appVersionCode)
                            whatsNewRecord = record
                            if (whatsNewPreview == null) {
                                whatsNewStore.save(record)
                            }
                        },
                    )
                    Spacer(
                        Modifier.height(
                            if (layout.isCompact) 12.dp else 16.dp,
                        ),
                    )
                }
            }
            HomeInputSection(
                probeState = probeState,
                searchState = searchState,
                clipboard = clipboard,
                input = input,
                onInputChange = { input = it },
                bulkFlow = bulkFlow,
                onBulkFlowChange = { bulkFlow = it },
                bulkSortName = bulkSortState.value,
                onBulkSortNameChange = { bulkSortState.value = it },
                bulkOverrides = bulkOverridesState.value,
                onBulkOverridesChange = { bulkOverridesState.value = it },
                searchSource = searchSource,
                options = options,
                onOptionsChange = { options = it },
                detectedUrls = detectedUrls,
                actions = actions,
                onOpenSearch = onOpenSearch,
                batchImportLauncher = batchImportLauncher,
            )
            }
        }

        homeProbeSection(
            reduceMotion = effectiveReduceMotion,
            probeState = probeState,
            options = options,
            actions = actions,
            onOpenCookieProfiles = onOpenCookieProfiles,
        )

        homeActiveTasksSection(
            compactCards = settings.compactCards,
            showThumbnails = settings.showThumbnails,
            activeTasks = activeTasks,
            activeCount = activeCount,
            onOpenDownloads = onOpenDownloads,
            onOpenTask = onOpenTask,
        )

        homeRecentTasksSection(
            compactCards = settings.compactCards,
            showThumbnails = settings.showThumbnails,
            recentTasks = recentTasks,
            onOpenTask = onOpenTask,
        )
    }
    }
    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) { data ->
        androidx.compose.material3.Snackbar(snackbarData = data)
    }
    }
    }

    HomePreviewSheet(
        settings = settings,
        reduceMotion = effectiveReduceMotion,
        probeState = probeState,
        cookieProfiles = cookieProfiles,
        templates = templates,
        options = options,
        onOptionsChange = { options = it },
        actions = actions,
        onOpenDownloads = onOpenDownloads,
        onOpenAdvancedOptions = onOpenAdvancedOptions,
        onOpenCookieProfiles = onOpenCookieProfiles,
    )

    if (
        showWhatsNew && initialInput.isBlank() &&
        importPreview == null &&
        probeState is ProbeState.Idle
    ) {
        WhatsNewDialog(
            versionName = whatsNewVersionName,
            onGotIt = {
                showWhatsNew = false
                val record = WhatsNewPolicy
                    .onAcknowledged(appVersionCode)
                whatsNewRecord = record
                if (whatsNewPreview == null) whatsNewStore.save(record)
            },
            onDismiss = {
                showWhatsNew = false
                val record = WhatsNewPolicy
                    .onPopupDismissed(appVersionCode)
                whatsNewRecord = record
                if (whatsNewPreview == null) whatsNewStore.save(record)
            },
            onViewFullChangelog = {
                val opened = runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Changelog.releaseUrl(whatsNewVersionName)
                                .toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (opened) {
                    showWhatsNew = false
                    val record = WhatsNewPolicy
                        .onAcknowledged(appVersionCode)
                    whatsNewRecord = record
                    if (whatsNewPreview == null) {
                        whatsNewStore.save(record)
                    }
                }
            },
        )
    }

    importPreview?.let { preview ->
        LinkImportPreviewDialog(
            result = preview,
            onReplace = {
                input = preview.links.joinToString("\n")
                actions.clearSearchResults()
                importPreview = null
            },
            onAppend = {
                val existing = Urls.extract(input).toSet()
                val added = preview.links.filterNot { it in existing }
                input = listOf(input.trim(), added.joinToString("\n"))
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                actions.clearSearchResults()
                importPreview = null
            },
            onCancel = { importPreview = null },
        )
    }
}

@Composable
internal fun LinkImportPreviewDialog(
    result: LinkImportResult,
    onReplace: () -> Unit,
    onAppend: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.import_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    pluralStringResource(
                        R.plurals.import_preview_links,
                        result.links.size,
                        result.links.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (result.duplicateCount > 0) {
                    Text(
                        pluralStringResource(
                            R.plurals.import_preview_duplicates,
                            result.duplicateCount,
                            result.duplicateCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val skipped = result.rejectedCount + result.credentialCount
                if (skipped > 0) {
                    Text(
                        pluralStringResource(
                            R.plurals.import_preview_skipped,
                            skipped,
                            skipped,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (result.truncated) {
                    Text(
                        stringResource(R.string.import_preview_truncated),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val hosts = result.hostCounts
                if (hosts.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    hosts.take(8).forEach { (host, count) ->
                        Text(
                            stringResource(
                                R.string.import_preview_host,
                                host,
                                count,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hosts.size > 8) {
                        Text(
                            pluralStringResource(
                                R.plurals.import_preview_more_hosts,
                                hosts.size - 8,
                                hosts.size - 8,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onAppend) {
                    Text(stringResource(R.string.import_append))
                }
                Button(onClick = onReplace) {
                    Text(stringResource(R.string.import_replace))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun HomeTopBar(
    activeCount: Int,
    showNavigationActions: Boolean,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    PageTopBar(
        title = stringResource(R.string.app_name),
        actions = {
            if (showNavigationActions) {
                AccentIconButton(onClick = onOpenDownloads) {
                    BadgedBox(
                        badge = {
                            if (activeCount > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(activeCount.coerceAtMost(99).toString())
                                }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = stringResource(R.string.nav_downloads),
                        )
                    }
                }
                AccentIconButton(onClick = onOpenSettings) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.nav_settings),
                    )
                }
            }
        },
    )
}

@Composable
internal fun HomeInputSection(
    probeState: ProbeState,
    searchState: SearchState,
    clipboard: ClipboardManager,
    input: String,
    onInputChange: (String) -> Unit,
    bulkFlow: String,
    onBulkFlowChange: (String) -> Unit,
    bulkSortName: String,
    onBulkSortNameChange: (String) -> Unit,
    bulkOverrides: List<String>,
    onBulkOverridesChange: (List<String>) -> Unit,
    searchSource: SearchSource,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    detectedUrls: List<String>,
    actions: HomeActions,
    onOpenSearch: (String) -> Unit = {},
    batchImportLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>? = null,
) {
    val trimmedInput = input.trim()
    val isSearchPrefix = SearchSource.isSearchInput(trimmedInput)
    val isBulk = detectedUrls.size > 1
    val isSingleLink = detectedUrls.size == 1 || isSearchPrefix
    Column {
        if (input.isBlank()) {
            // One unified entry point: tapping opens the search interface,
            // where the same field handles queries, URLs, and bulk links.
            var overflowExpanded by remember { mutableStateOf(false) }
            Box {
                StockSearchField(
                    value = "",
                    onValueChange = {},
                    readOnly = true,
                    onExpand = { onOpenSearch("") },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.search_or_paste_url),
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { overflowExpanded = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(
                                        R.string.home_more_actions,
                                    ),
                                )
                            }
                        }
                    },
                )
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { overflowExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.bulk_import_file)) },
                        leadingIcon = {
                            Icon(Icons.Filled.FileUpload, contentDescription = null)
                        },
                        onClick = {
                            overflowExpanded = false
                            batchImportLauncher?.launch(
                                arrayOf("text/plain", "text/*", "application/octet-stream"),
                            )
                        },
                    )
                }
            }
            return@Column
        }
        if (isBulk) {
            // Bulk links are form entry, not search: stock outlined
            // field with bounded multiline height.
            OptionTextField(
                label = stringResource(R.string.search_or_paste_url),
                value = input,
                onValueChange = {
                    onInputChange(it)
                    actions.clearSearchResults()
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
            )
        } else {
            StockSearchField(
                value = input,
                onValueChange = {
                    onInputChange(it)
                    actions.clearSearchResults()
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(R.string.search_or_paste_url),
                leadingIcon = {
                    Icon(
                        if (trimmedInput.isNotBlank() && detectedUrls.isEmpty() &&
                            !isSearchPrefix
                        ) {
                            Icons.Filled.Search
                        } else {
                            Icons.Filled.Link
                        },
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    Row {
                        if (input.isBlank()) {
                            IconButton(
                                onClick = {
                                    clipboard.getText()?.text?.let { onInputChange(it) }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.home_paste),
                                )
                            }
                        }
                        if (input.isNotBlank()) {
                            IconButton(onClick = { onInputChange("") }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.home_clear_link),
                                )
                            }
                        }
                    }
                },
            )
        }
        if (!isSingleLink) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isBulk) {
                    pluralStringResource(R.plurals.bulk_links_detected, detectedUrls.size, detectedUrls.size)
                } else {
                    stringResource(R.string.home_search_query_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isBulk) {
            Spacer(Modifier.height(8.dp))
            val bulkFlowOptions = listOf(
                Triple(
                    "auto_video",
                    stringResource(R.string.bulk_flow_auto_video),
                    stringResource(R.string.bulk_flow_auto_video_sub),
                ),
                Triple(
                    "auto_mp3",
                    stringResource(R.string.bulk_flow_auto_mp3),
                    stringResource(R.string.bulk_flow_auto_mp3_sub),
                ),
                Triple(
                    "manual",
                    stringResource(R.string.bulk_flow_manual),
                    stringResource(R.string.bulk_flow_manual_sub),
                ),
            )
            DropdownField(
                label = stringResource(R.string.bulk_flow_title),
                value = bulkFlow,
                options = bulkFlowOptions.map { it.first },
                optionLabel = { flow ->
                    bulkFlowOptions.first { it.first == flow }.second
                },
                onValueChange = onBulkFlowChange,
                supportingText = bulkFlowOptions
                    .firstOrNull { it.first == bulkFlow }?.third,
                optionSupporting = { flow ->
                    bulkFlowOptions.first { it.first == flow }.third
                },
            )
            if (bulkFlow == "manual") {
                Spacer(Modifier.height(12.dp))
                CommonOptions(
                    options = options,
                    onOptionsChange = onOptionsChange,
                    metadata = null,
                    showModeAndPreset = true,
                    showEstimate = false,
                    showMusic = false,
                )
            }
            Spacer(Modifier.height(12.dp))
            BulkPerItemSection(
                urls = detectedUrls,
                sort = BulkSort.entries.firstOrNull {
                    it.name == bulkSortName
                } ?: BulkSort.ORIGINAL,
                onSortChange = { onBulkSortNameChange(it.name) },
                overrides = PerItemOverride.decodeAll(bulkOverrides),
                onOverrideChange = { url, override ->
                    val updated = PerItemOverride.decodeAll(
                        bulkOverrides,
                    ).toMutableMap()
                    if (override.isEmpty) updated.remove(url) else updated[url] = override
                    onBulkOverridesChange(PerItemOverride.encodeAll(updated))
                },
            )
        }
        if (trimmedInput.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        when {
                            isBulk -> {
                                val bulkOptions = when (bulkFlow) {
                                    "auto_mp3" -> options.copy(
                                        mode = DownloadMode.AUDIO,
                                        preset = QualityPreset.BEST,
                                        audioFormat = "mp3",
                                        audioQuality = "0",
                                        formatSelector = "",
                                    )
                                    "manual" -> options
                                    else -> options.copy(
                                        mode = DownloadMode.VIDEO,
                                        preset = QualityPreset.BEST,
                                        formatSelector = "",
                                    )
                                }
                                val bulkSort = BulkSort.entries.firstOrNull {
                                    it.name == bulkSortName
                                } ?: BulkSort.ORIGINAL
                                actions.enqueueUrls(
                                    input,
                                    bulkOptions,
                                    0,
                                    bulkFlow == "manual",
                                    false,
                                    sortBulkUrls(detectedUrls, bulkSort),
                                    perItemOptions(
                                        bulkOptions,
                                        PerItemOverride.decodeAll(
                                            bulkOverrides,
                                        ),
                                    ),
                                    "",
                                )
                                onInputChange("")
                                onBulkOverridesChange(emptyList())
                            }
                            isSingleLink -> {
                                actions.enqueueUrls(
                                    detectedUrls.firstOrNull() ?: trimmedInput,
                                    options,
                                    0,
                                    true,
                                    false,
                                    null,
                                    emptyMap(),
                                    "",
                                )
                                onInputChange("")
                            }
                            else -> onOpenSearch(trimmedInput)
                        }
                    },
                    enabled = trimmedInput.isNotBlank() &&
                        searchState !is SearchState.Searching &&
                        (isBulk || isSingleLink).let { linkAction ->
                            !linkAction || probeState !is ProbeState.Analyzing
                        },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(
                        if (isSingleLink || isBulk) {
                            Icons.Filled.Download
                        } else {
                            Icons.Filled.Search
                        },
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            isBulk -> stringResource(
                                R.string.home_download_all,
                                detectedUrls.size,
                            )
                            isSingleLink -> stringResource(R.string.download_action)
                            else -> stringResource(
                                R.string.home_search_on,
                                searchSource.label,
                            )
                        },
                        maxLines = 1,
                    )
                }
                if (isSingleLink) {
                    FilledTonalButton(
                        modifier = Modifier.height(48.dp),
                        onClick = {
                            actions.analyze(
                                detectedUrls.firstOrNull() ?: trimmedInput,
                                options,
                                null,
                            )
                        },
                        enabled = probeState !is ProbeState.Analyzing,
                    ) {
                        Text(stringResource(R.string.home_options))
                    }
                }
            }
            TextButton(
                onClick = {
                    batchImportLauncher?.launch(
                        arrayOf("text/plain", "text/*", "application/octet-stream"),
                    )
                },
            ) {
                Icon(
                    Icons.Filled.FileUpload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bulk_import_file))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.homeProbeSection(
    reduceMotion: Boolean,
    probeState: ProbeState,
    options: DownloadOptions,
    actions: HomeActions,
    onOpenCookieProfiles: () -> Unit = {},
) {
    when (val state = probeState) {
        is ProbeState.Analyzing -> if (state.previewEntry == null) item {
            ProbeLoadingState(
                fallbackStage = stringResource(
                    R.string.probe_stage_resolving_link,
                ),
                activity = state.activity,
                skeleton = ProbeSkeleton.PREVIEW,
                reduceMotion = reduceMotion,
            )
        }
        is ProbeState.Failed -> if (state.previewEntry == null) item {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.analyze_failed_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(onClick = { actions.analyze(state.url, options, null) }) {
                            Text(stringResource(R.string.retry))
                        }
                        state.cookieFailureAction?.let { action ->
                            FilledTonalButton(onClick = onOpenCookieProfiles) {
                                Text(
                                    stringResource(
                                        when (action) {
                                            CookieFailureAction.ADD_PROFILE ->
                                                R.string.cookie_add_profile_action
                                            CookieFailureAction.TEST_OR_REFRESH_PROFILE ->
                                                R.string.cookie_test_refresh_action
                                        },
                                    ),
                                )
                            }
                        }
                        FilledTonalButton(onClick = actions.clearProbe) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

internal fun LazyListScope.homeActiveTasksSection(
    compactCards: Boolean,
    showThumbnails: Boolean,
    activeTasks: List<TaskSummary>,
    activeCount: Int,
    onOpenDownloads: () -> Unit,
    onOpenTask: (String) -> Unit,
) {
    if (activeTasks.isNotEmpty()) {
        item {
            SectionTitle(
                stringResource(R.string.active_downloads),
                subtitle = stringResource(R.string.in_queue, activeCount),
            )
        }
        items(activeTasks.take(3), key = { it.id }) { task ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenTask(task.id) }
                    .padding(vertical = 12.dp),
            ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showThumbnails) {
                        MediaThumbnail(
                            url = task.thumbnailUrl,
                            localPath = task.localThumbnailPath,
                            contentDescription = null,
                            modifier = Modifier.size(
                                width = if (compactCards) 64.dp else 88.dp,
                                height = if (compactCards) 40.dp else 54.dp,
                            ),
                        )
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (task.incognito) {
                                stringResource(R.string.detail_untitled)
                            } else {
                                MediaTitles.resolve(
                                    task.title,
                                    task.url,
                                    MediaTitles.fromOutputName(task.outputName),
                                )
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${downloadStatusLabel(task.status)} · ${Formatting.percent(task.progressPercent)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { task.progressPercent.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.height(12.dp))
            }
        }
        item {
            FilledTonalButton(onClick = onOpenDownloads, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.view_queue))
            }
        }
    }
}

internal fun LazyListScope.homeRecentTasksSection(
    compactCards: Boolean,
    showThumbnails: Boolean,
    recentTasks: List<TaskSummary>,
    onOpenTask: (String) -> Unit,
) {
    if (recentTasks.isEmpty()) {
        item {
            EmptyState(
                icon = Icons.Filled.Download,
                title = stringResource(R.string.home_empty_title),
                message = stringResource(R.string.home_empty_message),
            )
        }
    }
    if (recentTasks.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.recent)) }
        items(recentTasks, key = { it.id }) { task ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenTask(task.id) }
                    .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showThumbnails) {
                        MediaThumbnail(
                            url = task.thumbnailUrl,
                            localPath = task.localThumbnailPath,
                            contentDescription = null,
                            modifier = Modifier.size(
                                width = if (compactCards) 56.dp else 76.dp,
                                height = if (compactCards) 36.dp else 48.dp,
                            ),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (task.incognito) {
                                stringResource(R.string.detail_untitled)
                            } else {
                                MediaTitles.resolve(
                                    task.title,
                                    task.url,
                                    MediaTitles.fromOutputName(task.outputName),
                                )
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildList {
                                add(downloadStatusLabel(task.status))
                                if (task.outputSizeBytes > 0) {
                                    add(
                                        com.wyzro.cassandra.core.util
                                            .Formatting
                                            .bytes(task.outputSizeBytes),
                                    )
                                }
                                if (task.extractor.isNotBlank()) {
                                    add(
                                        com.wyzro.cassandra.ui
                                            .extractorDisplayName(
                                                task.extractor,
                                            ),
                                    )
                                }
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (
                                task.status ==
                                com.wyzro.cassandra.core.model
                                    .TaskStatus.FAILED
                            ) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomePreviewSheet(
    settings: AppSettings,
    reduceMotion: Boolean,
    probeState: ProbeState,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    actions: HomeActions,
    onOpenDownloads: () -> Unit,
    onOpenAdvancedOptions: () -> Unit = {},
    onOpenCookieProfiles: () -> Unit = {},
) {
    val readyState = probeState as? ProbeState.Ready
    val analyzingState = probeState as? ProbeState.Analyzing
    val analyzingEntry = analyzingState?.previewEntry
    val failedEntryState = (probeState as? ProbeState.Failed)?.takeIf { it.previewEntry != null }
    var pageName by rememberSaveable(readyState?.url) {
        mutableStateOf(DownloadFlowPage.PREVIEW.name)
    }
    val page = DownloadFlowPage.entries.firstOrNull { it.name == pageName }
        ?: DownloadFlowPage.PREVIEW
    var enqueueInFlight by remember(readyState?.url) {
        mutableStateOf(false)
    }
    if (readyState != null) {
        // PreviewContent owns the sheet for the preview step and
        // renders Format/Customize as full pages, so its state
        // survives moving between the steps.
        PreviewContent(
            url = readyState.url,
            metadata = readyState.metadata,
            initialOptions = options,
            defaultOptions = settings.defaultOptions,
            destinationLabels = destinationLabels(settings),
            cookieProfiles = cookieProfiles,
            templates = templates,
            page = page,
            onPageChange = { pageName = it.name },
            onOpenAdvancedOptions = onOpenAdvancedOptions,
            reduceMotion = reduceMotion,
            onDismiss = actions.clearProbe,
            onMessage = actions.showMessage,
            communityVideoId = actions.communityVideoId,
            communitySegments = actions.communitySegments,
            communityBranding = actions.communityBranding,
            onDownload = {
                    selectedEntries,
                    selectedOptions,
                    scheduledAt,
                    wifiOnly,
                    chargingOnly,
                    effectiveMetadata,
                    perItem,
                    destination,
                ->
                if (!enqueueInFlight) {
                    enqueueInFlight = true
                    onOptionsChange(selectedOptions)
                    actions.enqueueMetadata(
                        readyState.url,
                        effectiveMetadata,
                        selectedEntries,
                        selectedOptions,
                        scheduledAt,
                        wifiOnly,
                        chargingOnly,
                        perItem,
                        destination,
                    ) { event ->
                        enqueueInFlight = false
                        // Navigate only when something was queued
                        // from the preview still on screen; otherwise
                        // stay where the user is so the options can
                        // be adjusted and retried, or the preview
                        // they moved on to is not yanked away.
                        if (event != null && event.count > 0 &&
                            event.previewStillOpen
                        ) {
                            onOpenDownloads()
                        }
                    }
                }
            },
        )
        return
    }
    if (analyzingEntry != null || failedEntryState != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = actions.clearProbe,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
          if (readyState == null) {
            val entry = analyzingEntry ?: failedEntryState!!.previewEntry!!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.preview_media),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = actions.clearProbe) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.preview_close),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (entry.thumbnailUrl.isNotBlank()) {
                        MediaThumbnail(
                            url = entry.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(width = 128.dp, height = 76.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val entryMeta = buildList {
                            if (entry.uploader.isNotBlank()) add(entry.uploader)
                            if (entry.durationSeconds > 0) {
                                add(Formatting.duration(entry.durationSeconds))
                            }
                        }.joinToString(" \u00b7 ")
                        if (entryMeta.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                entryMeta,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (failedEntryState != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.analyze_failed_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        failedEntryState.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(onClick = {
                                actions.analyze(
                                    failedEntryState.url,
                                    options,
                                    entry,
                                )
                            },
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                        failedEntryState.cookieFailureAction?.let { action ->
                            FilledTonalButton(onClick = onOpenCookieProfiles) {
                                Text(
                                    stringResource(
                                        when (action) {
                                            CookieFailureAction.ADD_PROFILE ->
                                                R.string.cookie_add_profile_action
                                            CookieFailureAction.TEST_OR_REFRESH_PROFILE ->
                                                R.string.cookie_test_refresh_action
                                        },
                                    ),
                                )
                            }
                        }
                        FilledTonalButton(onClick = actions.clearProbe) {
                            Text(stringResource(R.string.dismiss))
                        }
                    }
                } else {
                    ProbeLoadingState(
                        fallbackStage = stringResource(
                            R.string.probe_stage_resolving_link,
                        ),
                        activity = analyzingState?.activity.orEmpty(),
                        skeleton = ProbeSkeleton.PREVIEW_CONTROLS,
                        reduceMotion = reduceMotion,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
          }
        }
    }
}

internal fun destinationLabels(
    settings: AppSettings,
): Map<DownloadMode, String> = mapOf(
    DownloadMode.VIDEO to settings.videoDestinationLabel
        .ifBlank { settings.destinationLabel },
    DownloadMode.AUDIO to settings.audioDestinationLabel
        .ifBlank { settings.destinationLabel },
    DownloadMode.SUBTITLES to settings.destinationLabel,
    DownloadMode.CUSTOM to settings.destinationLabel,
)
