package com.wyzro.cassandra

import com.wyzro.cassandra.core.util.AppLanguage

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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.downloads.TaskDetailScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.notification.NotificationActions
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.serialization.Serializable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Serializable
data object HomeRoute : NavKey

@Serializable
data object DownloadsRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data object CookieProfilesRoute : NavKey

@Serializable
data class TaskDetailRoute(val taskId: String) : NavKey

private enum class TopLevelDestination(
    val route: NavKey,
    val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    HOME(HomeRoute, R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    DOWNLOADS(DownloadsRoute, R.string.nav_downloads, Icons.Outlined.Download, Icons.Filled.Download),
    SETTINGS(SettingsRoute, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private var requestedTaskId by mutableStateOf<String?>(null)
    private var requestedSharedText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTaskId = intent.getStringExtra(NotificationActions.EXTRA_TASK_ID)
        requestedSharedText = intent.getStringExtra(QuickDownloadActivity.EXTRA_SHARED_TEXT)
        setContent {
            val viewModel: CassandraViewModel = viewModel(
                factory = CassandraViewModel.factory(
                    (applicationContext as CassandraApplication).container.viewModelDependencies,
                ),
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            CassandraTheme(settings = settings) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    CassandraApp(
                        viewModel = viewModel,
                        requestedTaskId = requestedTaskId,
                        requestedSharedText = requestedSharedText,
                        onRequestedTaskHandled = { requestedTaskId = null },
                        onRequestedSharedTextHandled = { requestedSharedText = null },
                        onExit = ::finish,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTaskId = intent.getStringExtra(NotificationActions.EXTRA_TASK_ID)
        requestedSharedText = intent.getStringExtra(QuickDownloadActivity.EXTRA_SHARED_TEXT)
    }
}

@Composable
fun CassandraApp(
    viewModel: CassandraViewModel,
    requestedTaskId: String?,
    requestedSharedText: String?,
    onRequestedTaskHandled: () -> Unit,
    onRequestedSharedTextHandled: () -> Unit,
    onExit: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeCount.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(HomeRoute)
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var notificationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    val requestNotificationPermission =
        com.wyzro.cassandra.ui.rememberNotificationPermissionRequester()
    val resources = androidx.compose.ui.platform.LocalResources.current
    val currentRoute = backStack.lastOrNull() ?: HomeRoute
    val previousRoute = backStack.getOrNull(backStack.lastIndex - 1)
    val selectedDestination = when (currentRoute) {
        DownloadsRoute, is TaskDetailRoute -> TopLevelDestination.DOWNLOADS
        CookieProfilesRoute -> if (previousRoute is TaskDetailRoute) {
            TopLevelDestination.DOWNLOADS
        } else {
            TopLevelDestination.SETTINGS
        }
        SettingsRoute -> TopLevelDestination.SETTINGS
        else -> TopLevelDestination.HOME
    }

    SideEffect {
        val window = activity?.window ?: return@SideEffect
        if (settings.secureScreen) {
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
            }
            snackbarHostState.showSnackbar(text)
        }
    }

    LaunchedEffect(activeCount, settings.notificationsEnabled) {
        if (
            activeCount > 0 &&
            settings.notificationsEnabled &&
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

    fun selectDestination(destination: TopLevelDestination) {
        if (destination == TopLevelDestination.HOME) {
            while (backStack.size > 1) backStack.removeLastOrNull()
            if (backStack.isEmpty()) backStack.add(HomeRoute)
            return
        }
        val current = backStack.lastOrNull()
        if (current == destination.route) return
        if (current is TaskDetailRoute || current == CookieProfilesRoute) {
            backStack.removeLastOrNull()
        }
        val updatedCurrent = backStack.lastOrNull()
        if (updatedCurrent == destination.route) return
        if (
            updatedCurrent == DownloadsRoute ||
            updatedCurrent == SettingsRoute
        ) {
            backStack[backStack.lastIndex] = destination.route
        } else {
            backStack.add(destination.route)
        }
    }

    fun goBack() {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        } else {
            onExit()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp && maxHeight >= 480.dp
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        shape = MaterialTheme.shapes.large,
                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        actionColor = MaterialTheme.colorScheme.inversePrimary,
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        TopLevelDestination.entries.forEach { destination ->
                            NavigationBarItem(
                                selected = selectedDestination == destination,
                                onClick = { selectDestination(destination) },
                                icon = {
                                    DestinationIcon(
                                        destination = destination,
                                        activeCount = activeCount,
                                        selected = selectedDestination == destination,
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(destination.labelRes),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        header = {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(vertical = 16.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.padding(10.dp).size(24.dp),
                                )
                            }
                        },
                    ) {
                        Spacer(Modifier.height(12.dp))
                        TopLevelDestination.entries.forEach { destination ->
                            NavigationRailItem(
                                selected = selectedDestination == destination,
                                onClick = { selectDestination(destination) },
                                icon = {
                                    DestinationIcon(
                                        destination = destination,
                                        activeCount = activeCount,
                                        selected = selectedDestination == destination,
                                    )
                                },
                                label = { Text(stringResource(destination.labelRes)) },
                                alwaysShowLabel = true,
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }

                NavDisplay(
                    backStack = backStack,
                    onBack = ::goBack,
                    modifier = Modifier.weight(1f),
                    entryProvider = entryProvider {
                        entry<HomeRoute> {
                            HomeScreen(
                                viewModel = viewModel,
                                initialInput = requestedSharedText.orEmpty(),
                                onInitialInputHandled = onRequestedSharedTextHandled,
                                onOpenDownloads = {
                                    selectDestination(TopLevelDestination.DOWNLOADS)
                                },
                                onOpenTask = { taskId ->
                                    backStack.add(TaskDetailRoute(taskId))
                                },
                            )
                        }
                        entry<DownloadsRoute> {
                            DownloadsScreen(
                                viewModel = viewModel,
                                onOpenTask = { taskId ->
                                    backStack.add(TaskDetailRoute(taskId))
                                },
                            )
                        }
                        entry<SettingsRoute> {
                            SettingsScreen(
                                viewModel = viewModel,
                                onOpenCookieProfiles = {
                                    backStack.add(CookieProfilesRoute)
                                },
                            )
                        }
                        entry<CookieProfilesRoute> {
                            CookieProfilesScreen(
                                viewModel = viewModel,
                                onBack = ::goBack,
                                showBack = backStack.size > 1,
                                onOpenHome = {
                                    selectDestination(TopLevelDestination.HOME)
                                },
                            )
                        }
                        entry<TaskDetailRoute> { route ->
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

@Composable
private fun DestinationIcon(
    destination: TopLevelDestination,
    activeCount: Int,
    selected: Boolean,
) {
    val icon = if (selected) destination.selectedIcon else destination.icon
    if (destination == TopLevelDestination.DOWNLOADS && activeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    modifier = Modifier.offset(x = 8.dp, y = (-6).dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(activeCount.coerceAtMost(99).toString())
                }
            },
        ) {
            Icon(icon, contentDescription = stringResource(destination.labelRes), modifier = Modifier.size(24.dp))
        }
    } else {
        Icon(icon, contentDescription = stringResource(destination.labelRes), modifier = Modifier.size(24.dp))
    }
}
