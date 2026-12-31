package com.wyzro.cassandra

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.wyzro.cassandra.core.settings.ONBOARDING_CURRENT_VERSION
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.downloads.TaskDetailScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.home.SearchScreen
import com.wyzro.cassandra.feature.onboarding.OnboardingScreen
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.notification.NotificationActions
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.outlined.Download
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : NavKey

@Serializable
data class SearchRoute(val initialQuery: String = "") : NavKey

@Serializable
data object DownloadsRoute : NavKey

@Serializable
data class SettingsRoute(val openAdvancedOptions: Boolean = false) : NavKey

@Serializable
data object CookieProfilesRoute : NavKey

@Serializable
data class TaskDetailRoute(val taskId: String) : NavKey

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private var requestedTaskId by mutableStateOf<String?>(null)
    private var requestedSharedText by mutableStateOf<String?>(null)
    private var updateBannerPreview by mutableStateOf<String?>(null)
    private var whatsNewPreview by mutableStateOf<String?>(null)

    // Last handled request, kept so recreation can tell a redelivered
    // original intent apart from a new one delivered while the
    // process was dead. Shared text is recorded as hash and length
    // only, to keep the saved-state bundle small.
    private var handledTaskId: String? = null
    private var handledSharedTextHash: Int? = null
    private var handledSharedTextLength: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Consume incoming extras exactly once. On recreation, restore
        // what is still pending, then consume the delivered intent
        // only where it differs from the last handled request: a
        // redelivered original intent never replays, while a new
        // share or task request delivered while the process was dead
        // is not lost. An intent carrying neither leaves the restored
        // pending values untouched.
        if (savedInstanceState == null) {
            consumeIntentExtras(intent, skipHandled = false)
        } else {
            requestedTaskId = savedInstanceState.getString(STATE_TASK_ID)
            requestedSharedText = savedInstanceState.getString(STATE_SHARED_TEXT)
            updateBannerPreview = savedInstanceState.getString(STATE_UPDATE_PREVIEW)
            whatsNewPreview = savedInstanceState.getString(STATE_WHATS_NEW_PREVIEW)
            handledTaskId = savedInstanceState.getString(STATE_HANDLED_TASK_ID)
            handledSharedTextHash =
                if (savedInstanceState.containsKey(STATE_HANDLED_SHARED_HASH)) {
                    savedInstanceState.getInt(STATE_HANDLED_SHARED_HASH)
                } else {
                    null
                }
            handledSharedTextLength = savedInstanceState
                .getInt(STATE_HANDLED_SHARED_LENGTH, -1)
                .takeIf { it >= 0 }
            consumeIntentExtras(intent, skipHandled = true)
        }
        setContent {
            val viewModel: CassandraViewModel = viewModel(
                factory = CassandraViewModel.factory(
                    (applicationContext as CassandraApplication).container.viewModelDependencies,
                ),
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            CassandraTheme(appearance = settings.appearance) {
              androidx.compose.runtime.CompositionLocalProvider(
                com.wyzro.cassandra.ui.LocalReduceMotion provides
                    com.wyzro.cassandra.ui.rememberEffectiveReduceMotion(
                        settings.reduceMotion,
                    ),
              ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    CassandraApp(
                        viewModel = viewModel,
                        requestedTaskId = requestedTaskId,
                        requestedSharedText = requestedSharedText,
                        onRequestedTaskHandled = {
                            requestedTaskId?.let { handledTaskId = it }
                            requestedTaskId = null
                        },
                        onRequestedSharedTextHandled = {
                            requestedSharedText?.let {
                                handledSharedTextHash = it.hashCode()
                                handledSharedTextLength = it.length
                            }
                            requestedSharedText = null
                        },
                        updateBannerPreview = updateBannerPreview,
                        whatsNewPreview = whatsNewPreview,
                        onExit = ::finish,
                    )
                }
              }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A live delivery is a new request even when it repeats the
        // last handled one, so the handled marker does not apply.
        consumeIntentExtras(intent, skipHandled = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TASK_ID, requestedTaskId)
        // Oversized shares stay out of the saved-state bundle, which
        // shares a ~1 MB binder limit.
        if ((requestedSharedText?.length ?: 0) <= MAX_SAVED_SHARED_TEXT) {
            outState.putString(STATE_SHARED_TEXT, requestedSharedText)
        }
        outState.putString(STATE_UPDATE_PREVIEW, updateBannerPreview)
        outState.putString(STATE_WHATS_NEW_PREVIEW, whatsNewPreview)
        outState.putString(STATE_HANDLED_TASK_ID, handledTaskId)
        handledSharedTextHash?.let {
            outState.putInt(STATE_HANDLED_SHARED_HASH, it)
        }
        outState.putInt(
            STATE_HANDLED_SHARED_LENGTH,
            handledSharedTextLength ?: -1,
        )
    }

    private fun consumeIntentExtras(source: Intent, skipHandled: Boolean) {
        // Only overwrite pending values the new intent actually
        // carries, so an unrelated intent cannot wipe a share or task
        // request that is still waiting to be handled.
        val incomingTaskId =
            source.getStringExtra(NotificationActions.EXTRA_TASK_ID)
        val taskId = if (skipHandled) {
            restoredTaskToConsume(incomingTaskId, handledTaskId)
        } else {
            incomingTaskId
        }
        taskId?.let { requestedTaskId = it }
        source.removeExtra(NotificationActions.EXTRA_TASK_ID)
        val incomingSharedText =
            source.getStringExtra(QuickDownloadActivity.EXTRA_SHARED_TEXT)
        val sharedText = if (skipHandled) {
            restoredSharedTextToConsume(
                incomingSharedText,
                handledSharedTextHash,
                handledSharedTextLength,
            )
        } else {
            incomingSharedText
        }
        sharedText?.let { requestedSharedText = it }
        source.removeExtra(QuickDownloadActivity.EXTRA_SHARED_TEXT)
        // Debug builds only: preview the update banner without a
        // newer release, for screenshots and layout checks.
        if (BuildConfig.DEBUG) {
            val preview = source
                .getStringExtra("update_banner_preview")
                ?.takeIf { it == "normal" || it == "very_old" }
                ?: source.data
                    ?.takeIf {
                        it.scheme == "cassandra-preview" &&
                            it.host == "update-banner"
                    }
                    ?.lastPathSegment
                    ?.takeIf { it == "normal" || it == "very_old" }
            if (preview != null) updateBannerPreview = preview
            source.removeExtra("update_banner_preview")
            val whatsNew = source
                .getStringExtra("whats_new_preview")
                ?.takeIf { it == "popup" || it == "notice" }
                ?: source.data
                    ?.takeIf {
                        it.scheme == "cassandra-preview" &&
                            it.host == "whats-new"
                    }
                    ?.lastPathSegment
                    ?.takeIf { it == "popup" || it == "notice" }
            if (whatsNew != null) whatsNewPreview = whatsNew
            source.removeExtra("whats_new_preview")
        }
    }

    private companion object {
        const val STATE_TASK_ID = "pending_task_id"
        const val STATE_SHARED_TEXT = "pending_shared_text"
        const val STATE_UPDATE_PREVIEW = "pending_update_preview"
        const val STATE_WHATS_NEW_PREVIEW = "pending_whats_new_preview"
        const val STATE_HANDLED_TASK_ID = "handled_task_id"
        const val STATE_HANDLED_SHARED_HASH = "handled_shared_hash"
        const val STATE_HANDLED_SHARED_LENGTH = "handled_shared_length"
        const val MAX_SAVED_SHARED_TEXT = 100_000
    }
}

/**
 * Task request to take from an intent delivered on recreation, or
 * null when it carries none or repeats the last handled request.
 * A request still pending compares unequal to the handled marker, so
 * it is taken again and simply restores the same pending value.
 */
internal fun restoredTaskToConsume(
    incomingTaskId: String?,
    handledTaskId: String?,
): String? = incomingTaskId?.takeIf { it != handledTaskId }

/**
 * Shared text to take from an intent delivered on recreation, or
 * null when it carries none or matches the last handled share by
 * hash and length.
 */
internal fun restoredSharedTextToConsume(
    incomingSharedText: String?,
    handledHash: Int?,
    handledLength: Int?,
): String? = incomingSharedText?.takeIf {
    it.hashCode() != handledHash || it.length != handledLength
}

@Composable
fun CassandraApp(
    viewModel: CassandraViewModel,
    requestedTaskId: String?,
    requestedSharedText: String?,
    onRequestedTaskHandled: () -> Unit,
    onRequestedSharedTextHandled: () -> Unit,
    onExit: () -> Unit,
    updateBannerPreview: String? = null,
    whatsNewPreview: String? = null,
) {
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val secureScreen by viewModel.secureScreen.collectAsStateWithLifecycle()
    val userReduceMotion by viewModel.reduceMotion.collectAsStateWithLifecycle()
    val reduceMotion = com.wyzro.cassandra.ui
        .rememberEffectiveReduceMotion(userReduceMotion)
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeCount.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(HomeRoute)
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var notificationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    var showBackgroundPrompt by rememberSaveable { mutableStateOf(false) }
    val requestNotificationPermission =
        com.wyzro.cassandra.ui.rememberNotificationPermissionRequester()
    val resources = androidx.compose.ui.platform.LocalResources.current
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        if (secureScreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    LaunchedEffect(requestedTaskId) {
        val taskId = requestedTaskId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (backStack.lastOrNull() != TaskDetailRoute(taskId)) {
            backStack.add(TaskDetailRoute(taskId))
        }
        onRequestedTaskHandled()
    }

    LaunchedEffect(requestedSharedText) {
        if (!requestedSharedText.isNullOrBlank()) {
            while (backStack.size > 1) backStack.removeLastOrNull()
            if (backStack.isEmpty()) backStack.add(HomeRoute)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (message) {
                is com.wyzro.cassandra.feature.UiMessage.Text -> message.text
                is com.wyzro.cassandra.feature.UiMessage.Resource ->
                    resources.getString(message.resId, *message.args.toTypedArray())
                is com.wyzro.cassandra.feature.UiMessage.Plural ->
                    resources.getQuantityString(
                        message.resId,
                        message.quantity,
                        *message.args.toTypedArray(),
                    )
            }
            snackbarHostState.showSnackbar(text)
        }
    }

    LaunchedEffect(activeCount, notificationsEnabled) {
        if (
            activeCount > 0 &&
            notificationsEnabled &&
            !notificationPermissionRequested &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionRequested = true
            requestNotificationPermission()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.downloadStarted.collect {
            if (
                com.wyzro.cassandra.ui.BackgroundActivity.shouldPrompt(
                    allowed = com.wyzro.cassandra.ui.BackgroundActivity
                        .isAllowed(context),
                    dismissed = com.wyzro.cassandra.ui.BackgroundActivity
                        .promptDismissed(context),
                )
            ) {
                showBackgroundPrompt = true
            }
        }
    }

    val loadedSettings = (settingsState as? SettingsState.Loaded)?.settings
    val onboardingComplete = loadedSettings != null &&
        loadedSettings.onboardingVersion >= ONBOARDING_CURRENT_VERSION

    if (showBackgroundPrompt && onboardingComplete) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundPrompt = false
                com.wyzro.cassandra.ui.BackgroundActivity
                    .rememberPromptDismissed(context)
            },
            title = { Text(stringResource(R.string.background_prompt_title)) },
            text = { Text(stringResource(R.string.background_prompt_body)) },
            confirmButton = {
                TextButton(onClick = {
                        showBackgroundPrompt = false
                        com.wyzro.cassandra.ui.BackgroundActivity
                            .rememberPromptDismissed(context)
                        com.wyzro.cassandra.ui.BackgroundActivity
                            .request(context)
                    },
                ) {
                    Text(stringResource(R.string.background_prompt_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                        showBackgroundPrompt = false
                        com.wyzro.cassandra.ui.BackgroundActivity
                            .rememberPromptDismissed(context)
                    },
                ) {
                    Text(stringResource(R.string.background_prompt_not_now))
                }
            },
        )
    }

    fun goHome() {
        while (backStack.size > 1) backStack.removeLastOrNull()
        if (backStack.isEmpty()) backStack.add(HomeRoute)
    }

    fun openPage(route: NavKey) {
        while (
            backStack.lastOrNull() is TaskDetailRoute ||
            backStack.lastOrNull() == CookieProfilesRoute
        ) {
            backStack.removeLastOrNull()
        }
        val current = backStack.lastOrNull()
        when {
            current == route -> Unit
            current == HomeRoute || current == null -> backStack.add(route)
            else -> backStack[backStack.lastIndex] = route
        }
    }

    fun openSearch(query: String) {
        while (
            backStack.lastOrNull() is TaskDetailRoute ||
            backStack.lastOrNull() == CookieProfilesRoute
        ) {
            backStack.removeLastOrNull()
        }
        val route = SearchRoute(query)
        val current = backStack.lastOrNull()
        when {
            current is SearchRoute -> backStack[backStack.lastIndex] = route
            current == HomeRoute || current == null -> backStack.add(route)
            else -> backStack[backStack.lastIndex] = route
        }
    }

    fun goBack() {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        } else {
            onExit()
        }
    }

    // First-run setup comes before the main shell. Shared or quick
    // input is held until it finishes: Home is not composed yet, so
    // the pending shared text is processed only afterwards. While
    // settings load, render nothing instead of flashing either UI.
    if (loadedSettings == null) {
        Box(modifier = Modifier.fillMaxSize())
        return
    }
    if (!onboardingComplete) {
        OnboardingScreen(
            destination = loadedSettings.destination,
            engineVersion = loadedSettings.engineVersion,
            onDestinationChange = { uri, label ->
                viewModel.updateSettings {
                    it.copy(destinationUri = uri, destinationLabel = label)
                }
            },
            onNotificationsEnabledChange = { granted ->
                viewModel.updateSettings { it.copy(notificationsEnabled = granted) }
            },
            onInitializeEngine = viewModel::initializeEngine,
            onComplete = {
                viewModel.updateSettings {
                    it.copy(
                        onboardingVersion = ONBOARDING_CURRENT_VERSION,
                        firstRunComplete = true,
                    )
                }
            },
        )
        return
    }

    Scaffold(
        // Each destination owns its insets through its own scaffold.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) { data ->
                Snackbar(snackbarData = data)
            }
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val showNavigationRail = maxWidth >= 600.dp
            Row(modifier = Modifier.fillMaxSize()) {
                // Medium and expanded widths get a stock navigation
                // rail sidebar; compact phones keep the single-page
                // layout with top-bar actions and no bottom bar.
                if (showNavigationRail) {
                    CassandraNavigationRail(
                        currentRoute = backStack.lastOrNull(),
                        activeCount = activeCount,
                        onHome = ::goHome,
                        onDownloads = { openPage(DownloadsRoute) },
                        onSettings = { openPage(SettingsRoute()) },
                    )
                }
                NavDisplay(
                    backStack = backStack,
                    // Retain each entry's rememberSaveable state while
                    // it sits under another destination, so returning
                    // from Settings restores the download flow as left.
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                    ),
                    onBack = ::goBack,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                    entryProvider = entryProvider {
                        entry<HomeRoute> {
                            HomeScreen(
                                viewModel = viewModel,
                                initialInput = requestedSharedText.orEmpty(),
                                onInitialInputHandled = onRequestedSharedTextHandled,
                                activeCount = activeCount,
                                showNavigationActions = !showNavigationRail,
                                onOpenSettings = { openPage(SettingsRoute()) },
                                onOpenAdvancedOptions = {
                                    // Push, never replace: Back pops
                                    // back to this exact download flow.
                                    val route = SettingsRoute(
                                        openAdvancedOptions = true,
                                    )
                                    if (backStack.lastOrNull() != route) {
                                        backStack.add(route)
                                    }
                                },
                                onOpenCookieProfiles = {
                                    if (backStack.lastOrNull() !=
                                        CookieProfilesRoute
                                    ) {
                                        backStack.add(CookieProfilesRoute)
                                    }
                                },
                                onOpenDownloads = { openPage(DownloadsRoute) },
                                onOpenTask = { taskId ->
                                    backStack.add(TaskDetailRoute(taskId))
                                },
                                onOpenSearch = { query -> openSearch(query) },
                                updateBannerPreview = updateBannerPreview,
                                whatsNewPreview = whatsNewPreview,
                            )
                        }
                        entry<SearchRoute>(
                            metadata = metadata {
                                val duration = if (reduceMotion) 0 else 280
                                put(NavDisplay.TransitionKey) {
                                    if (duration == 0) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        slideInVertically(
                                            initialOffsetY = { it / 3 },
                                            animationSpec = tween(
                                                durationMillis = duration,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        ) + fadeIn(
                                            animationSpec = tween(durationMillis = 180),
                                        ) togetherWith ExitTransition.KeepUntilTransitionsFinished
                                    }
                                }
                                put(NavDisplay.PopTransitionKey) {
                                    if (duration == 0) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        EnterTransition.None togetherWith
                                            slideOutVertically(
                                                targetOffsetY = { it / 3 },
                                                animationSpec = tween(
                                                    durationMillis = duration,
                                                    easing = FastOutSlowInEasing,
                                                ),
                                            ) + fadeOut(
                                                animationSpec = tween(durationMillis = 180),
                                            )
                                    }
                                }
                                put(NavDisplay.PredictivePopTransitionKey) {
                                    if (duration == 0) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        EnterTransition.None togetherWith
                                            slideOutVertically(
                                                targetOffsetY = { it / 3 },
                                                animationSpec = tween(
                                                    durationMillis = duration,
                                                    easing = FastOutSlowInEasing,
                                                ),
                                            ) + fadeOut(
                                                animationSpec = tween(durationMillis = 180),
                                            )
                                    }
                                }
                            },
                        ) { route ->
                            androidx.compose.runtime.key(route.initialQuery) {
                            SearchScreen(
                                viewModel = viewModel,
                                initialQuery = route.initialQuery,
                                onBack = ::goBack,
                                onOpenDownloads = { openPage(DownloadsRoute) },
                                onOpenHome = ::goHome,
                                onOpenCookieProfiles = {
                                    if (backStack.lastOrNull() !=
                                        CookieProfilesRoute
                                    ) {
                                        backStack.add(CookieProfilesRoute)
                                    }
                                },
                            )
                            }
                        }
                        entry<DownloadsRoute>(
                            metadata = sharedAxisMetadata(reduceMotion),
                        ) {
                            DownloadsScreen(
                                viewModel = viewModel,
                                onBack = ::goBack,
                                onOpenTask = { taskId ->
                                    backStack.add(TaskDetailRoute(taskId))
                                },
                                onOpenHome = ::goHome,
                                onOpenSearch = { openSearch("") },
                                detailViewModel = viewModel,
                                onOpenCookieProfiles = {
                                    backStack.add(CookieProfilesRoute)
                                },
                            )
                        }
                        entry<SettingsRoute>(
                            metadata = sharedAxisMetadata(reduceMotion),
                        ) { route ->
                            SettingsScreen(
                                viewModel = viewModel,
                                onBack = ::goBack,
                                onOpenCookieProfiles = {
                                    backStack.add(CookieProfilesRoute)
                                },
                                openAdvancedOptions =
                                    route.openAdvancedOptions,
                            )
                        }
                        entry<CookieProfilesRoute>(
                            metadata = sharedAxisMetadata(reduceMotion),
                        ) {
                            CookieProfilesScreen(
                                viewModel = viewModel,
                                onBack = ::goBack,
                                showBack = backStack.size > 1,
                                onOpenHome = ::goHome,
                            )
                        }
                        entry<TaskDetailRoute>(
                            metadata = sharedAxisMetadata(reduceMotion),
                        ) { route ->
                            TaskDetailScreen(
                                viewModel = viewModel,
                                taskId = route.taskId,
                                onBack = ::goBack,
                                onOpenCookieProfiles = {
                                    backStack.add(CookieProfilesRoute)
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * Rail labels wrap to centered lines instead of overflowing
 * the fixed rail width at large font scales.
 */
@Composable
internal fun NavigationRailLabel(text: String) {
    Text(
        text,
        modifier = Modifier.widthIn(max = 72.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun CassandraNavigationRail(
    currentRoute: NavKey?,
    activeCount: Int,
    onHome: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
) {
    val homeSelected = currentRoute == HomeRoute || currentRoute is SearchRoute
    val downloadsSelected = currentRoute == DownloadsRoute ||
        currentRoute is TaskDetailRoute
    val settingsSelected = currentRoute is SettingsRoute ||
        currentRoute == CookieProfilesRoute
    NavigationRail(
        header = {
            Icon(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = stringResource(R.string.app_name),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
        },
    ) {
        NavigationRailItem(
            selected = homeSelected,
            onClick = onHome,
            icon = {
                Icon(
                    if (homeSelected) Icons.Filled.Home else Icons.Outlined.Home,
                    contentDescription = stringResource(R.string.nav_home),
                )
            },
            label = { NavigationRailLabel(stringResource(R.string.nav_home)) },
            alwaysShowLabel = true,
        )
        NavigationRailItem(
            selected = downloadsSelected,
            onClick = onDownloads,
            icon = {
                BadgedBox(
                    badge = {
                        if (activeCount > 0) {
                            Badge { Text(activeCount.toString()) }
                        }
                    },
                ) {
                    Icon(
                        if (downloadsSelected) {
                            Icons.Filled.Download
                        } else {
                            Icons.Outlined.Download
                        },
                        contentDescription = stringResource(R.string.nav_downloads),
                    )
                }
            },
            label = { NavigationRailLabel(stringResource(R.string.nav_downloads)) },
            alwaysShowLabel = true,
        )
        NavigationRailItem(
            selected = settingsSelected,
            onClick = onSettings,
            icon = {
                Icon(
                    if (settingsSelected) {
                        Icons.Filled.Settings
                    } else {
                        Icons.Outlined.Settings
                    },
                    contentDescription = stringResource(R.string.nav_settings),
                )
            },
            label = { NavigationRailLabel(stringResource(R.string.nav_settings)) },
            alwaysShowLabel = true,
        )
    }
}

/**
 * Material shared-axis transition for page navigation: the incoming
 * page slides in from the trailing edge with a fade, the outgoing page
 * slides toward the leading edge; pop reverses the axis. Reduced
 * motion disables the transition entirely.
 */
private fun sharedAxisMetadata(reduceMotion: Boolean) = metadata {
    val duration = if (reduceMotion) 0 else 300
    put(NavDisplay.TransitionKey) {
        if (duration == 0) {
            EnterTransition.None togetherWith ExitTransition.None
        } else {
            slideInHorizontally(
                initialOffsetX = { it / 4 },
                animationSpec = tween(
                    durationMillis = duration,
                    easing = FastOutSlowInEasing,
                ),
            ) + fadeIn(animationSpec = tween(durationMillis = 180)) togetherWith
                slideOutHorizontally(
                    targetOffsetX = { -it / 4 },
                    animationSpec = tween(
                        durationMillis = duration,
                        easing = FastOutSlowInEasing,
                    ),
                ) + fadeOut(animationSpec = tween(durationMillis = 120))
        }
    }
    put(NavDisplay.PopTransitionKey) {
        if (duration == 0) {
            EnterTransition.None togetherWith ExitTransition.None
        } else {
            slideInHorizontally(
                initialOffsetX = { -it / 4 },
                animationSpec = tween(
                    durationMillis = duration,
                    easing = FastOutSlowInEasing,
                ),
            ) + fadeIn(animationSpec = tween(durationMillis = 180)) togetherWith
                slideOutHorizontally(
                    targetOffsetX = { it / 4 },
                    animationSpec = tween(
                        durationMillis = duration,
                        easing = FastOutSlowInEasing,
                    ),
                ) + fadeOut(animationSpec = tween(durationMillis = 120))
        }
    }
    put(NavDisplay.PredictivePopTransitionKey) {
        if (duration == 0) {
            EnterTransition.None togetherWith ExitTransition.None
        } else {
            slideInHorizontally(
                initialOffsetX = { -it / 4 },
                animationSpec = tween(
                    durationMillis = duration,
                    easing = FastOutSlowInEasing,
                ),
            ) + fadeIn(animationSpec = tween(durationMillis = 180)) togetherWith
                slideOutHorizontally(
                    targetOffsetX = { it / 4 },
                    animationSpec = tween(
                        durationMillis = duration,
                        easing = FastOutSlowInEasing,
                    ),
                ) + fadeOut(animationSpec = tween(durationMillis = 120))
        }
    }
}
