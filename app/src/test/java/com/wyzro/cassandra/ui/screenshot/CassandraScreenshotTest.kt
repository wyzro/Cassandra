package com.wyzro.cassandra.ui.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.CassandraApp
import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.SponsorSegment
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.AppearanceSettings
import com.wyzro.cassandra.core.settings.DestinationSettings
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.downloads.TaskDetailScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.home.SponsorSegmentPreview
import com.wyzro.cassandra.feature.onboarding.OnboardingScreen
import com.wyzro.cassandra.feature.options.AdvancedEditingSection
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
            onboardingVersion = 1,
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
                appearance = AppearanceSettings(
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
    fun onboarding() {
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        destination = DestinationSettings(),
                        engineVersion = "2025.11.12",
                        onDestinationChange = { _, _ -> },
                        onNotificationsEnabledChange = {},
                        onInitializeEngine = {},
                        onComplete = {},
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Where downloads go")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        capture("onboarding")
    }

    @Test
    fun settings() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
                appearance = AppearanceSettings(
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        viewModel = viewModel,
                        initialInput = "https://example.com/one\n" +
                            "https://example.com/two\nhttps://example.com/three",
                        onOpenDownloads = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Download all 3").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-xhdpi")
    fun homeLandscape() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        viewModel = viewModel,
                        initialInput = "https://example.com/one\nhttps://example.com/two",
                        onOpenDownloads = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        capture("home-small-bulk")
    }

    @Test
    fun homeSearch() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        viewModel = viewModel,
                        initialInput = "cassandra",
                        onOpenDownloads = {},
                        onOpenTask = {},
                    )
                }
            }
        }
        capture("home-search")
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-xhdpi")
    fun appShellLandscape() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
        capture("app-shell-landscape")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun appShell() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
            composeTestRule.onAllNodesWithText("Search or paste URL").fetchSemanticsNodes().isNotEmpty()
        }
        capture("app-shell")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun appShellExpanded() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
        capture("downloads-expanded")
    }

    @Test
    @Config(qualifiers = "w840dp-h1200dp-xhdpi")
    fun downloadsTabletBulkSelection() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
    fun editingOptions() {
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var options by remember {
                        mutableStateOf(
                            DownloadOptions(
                                cropAspect = CropAspect.RATIO_9_16,
                                downloadSections = "*00:01:00-00:02:30; *00:05:00-inf",
                                previewSegments = true,
                                deArrow = true,
                            ),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    ) {
                        AdvancedEditingSection(
                            options = options,
                            onOptionsChange = { options = it },
                            visible = true,
                            expanded = true,
                            onToggle = {},
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("Editing").assertExists()
        capture("editing-options")
    }

    @Test
    fun sponsorSegmentPreview() {
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = false)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    ) {
                        SponsorSegmentPreview(
                            segments = listOf(
                                SponsorSegment(0.0, 12.0, "intro"),
                                SponsorSegment(65.0, 95.0, "sponsor"),
                                SponsorSegment(540.0, 600.0, "outro"),
                            ),
                            durationSeconds = 600,
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("SponsorBlock segments").assertExists()
        capture("sponsor-segment-preview")
    }

    @Test
    fun settingsDynamicColor() {
        val viewModel = viewModel(dynamicColor = true)
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(dynamicColor = true)) {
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
