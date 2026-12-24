package com.wyzro.cassandra

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.downloads.TaskDetailScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CassandraScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun pinLocaleAndZone() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
    }

    private fun viewModel(
        dynamicColor: Boolean = false,
        themeMode: ThemeMode = ThemeMode.LIGHT,
    ): CassandraViewModel = ScreenshotFixture.viewModel(
        settings = AppSettings(
            firstRunComplete = true,
            dynamicColor = dynamicColor,
            themeMode = themeMode,
            engineVersion = "2025.11.12",
        ),
        tasks = ScreenshotFixture.standardTasks(),
        details = ScreenshotFixture.completedDetail(),
        logs = ScreenshotFixture.completedLogs(),
    )

    private fun capture(name: String) {
        ScreenshotFixture.capture(composeTestRule, name)
    }

    @Test
    fun home() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenDownloads = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        capture("home")
    }

    @Test
    fun homeDark() {
        val viewModel = viewModel(themeMode = ThemeMode.DARK)
        composeTestRule.setContent {
            CassandraTheme(
                settings = AppSettings(
                    dynamicColor = false,
                    themeMode = ThemeMode.DARK,
                ),
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenDownloads = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        capture("home-dark")
    }

    @Test
    fun downloads() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DownloadsScreen(
                        viewModel = viewModel,
                        onOpenTask = {},
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Cassandra design walkthrough")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        capture("downloads")
    }

    @Test
    fun taskDetail() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TaskDetailScreen(
                        viewModel = viewModel,
                        taskId = "screenshot-completed",
                        onBack = {},
                        onOpenCookieProfiles = {},
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Material 3 media session")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        capture("task-detail")
    }

    @Test
    fun settings() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenCookieProfiles = {},
                    )
                }
            }
        }
        capture("settings")
    }

    @Test
    fun aboutLight() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenCookieProfiles = {},
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("About").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Wyzro")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        capture("about-light")
    }

    @Test
    fun aboutDark() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(
                settings = AppSettings(
                    dynamicColor = false,
                    themeMode = ThemeMode.DARK,
                ),
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenCookieProfiles = {},
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("About").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Wyzro")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        capture("about-dark")
    }

    @Test
    fun cookieProfiles() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CookieProfilesScreen(
                        viewModel = viewModel,
                        onBack = {},
                        onOpenHome = {},
                    )
                }
            }
        }
        capture("cookie-profiles")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    @Config(sdk = [24], qualifiers = "w320dp-h640dp-xhdpi")
    fun homeSmallApi24() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
                }
            }
        }
        composeTestRule.onNodeWithText("Link or search").performTextInput(
            "https://example.com/one\nhttps://example.com/two\nhttps://example.com/three",
        )
        composeTestRule.onNodeWithText("Download all 3").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-xhdpi")
    fun homeLandscape() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
                }
            }
        }
        capture("home-landscape-dynamic")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun homeSmallBulk() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
                }
            }
        }
        composeTestRule.onNodeWithText("Link or search").performTextInput("https://example.com/one\nhttps://example.com/two")
        capture("home-small-bulk")
    }

    @Test
    fun homeSearch() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
                }
            }
        }
        composeTestRule.onNodeWithText("Link or search").performTextInput("cassandra")
        capture("home-search")
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-xhdpi")
    fun appShellLandscapeBottomBar() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CassandraApp(
                        viewModel = viewModel,
                        requestedTaskId = null,
                        requestedSharedText = null,
                        onRequestedTaskHandled = {},
                        onRequestedSharedTextHandled = {},
                        onExit = {},
                    )
                }
            }
        }
        capture("app-shell-landscape-bottom-bar")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun appShellBottomBar() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CassandraApp(
                        viewModel = viewModel,
                        requestedTaskId = null,
                        requestedSharedText = null,
                        onRequestedTaskHandled = {},
                        onRequestedSharedTextHandled = {},
                        onExit = {},
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Downloads").fetchSemanticsNodes().isNotEmpty()
        }
        capture("app-shell-bottom-bar")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun appShellExpandedRail() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CassandraApp(
                        viewModel = viewModel,
                        requestedTaskId = null,
                        requestedSharedText = null,
                        onRequestedTaskHandled = {},
                        onRequestedSharedTextHandled = {},
                        onExit = {},
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Downloads").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Bulk media item 1").fetchSemanticsNodes().isNotEmpty()
        }
        capture("downloads-expanded-rail")
    }

    @Test
    @Config(qualifiers = "w840dp-h1200dp-xhdpi")
    fun downloadsTabletBulkSelection() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DownloadsScreen(viewModel = viewModel, onOpenTask = {})
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Bulk media item 1").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Select downloads").performClick()
        composeTestRule.onNodeWithText("Bulk media item 1").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("1 selected").fetchSemanticsNodes().isNotEmpty()
        }
        capture("downloads-tablet-bulk")
    }

    @Test
    fun settingsDynamicColor() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(settings = AppSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(viewModel = viewModel, onOpenCookieProfiles = {})
                }
            }
        }
        composeTestRule.onNodeWithText("Appearance").performClick()
        composeTestRule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasText("Dynamic color"))
        capture("settings-dynamic-color")
    }

}
