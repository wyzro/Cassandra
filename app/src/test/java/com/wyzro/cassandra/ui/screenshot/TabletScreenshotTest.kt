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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.CassandraApp
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Simulated tablet captures: medium/expanded widths show the stock
 * navigation rail sidebar with dynamic color, in landscape and
 * portrait, light and dark.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-xhdpi")
class TabletScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun pinLocaleAndZone() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
        ScreenshotFixture.preloadShowcaseThumbnails()
    }

    private fun settings(themeMode: ThemeMode): AppSettings = AppSettings(
        firstRunComplete = true,
        onboardingVersion = 1,
        dynamicColor = true,
        themeMode = themeMode,
        engineVersion = "2025.11.12",
        searchHistory = listOf(
            "YOUTUBE\tsummer music",
            "SOUNDCLOUD\tgolden hour mix",
        ),
    )

    private fun setAppContent(themeMode: ThemeMode): CassandraViewModel {
        val viewModel = ScreenshotFixture.viewModel(
            settings = settings(themeMode),
            tasks = ScreenshotFixture.showcaseTasks(),
        )
        composeTestRule.setContent {
            CassandraTheme(appearance = settings(themeMode).appearance) {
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
        return viewModel
    }

    private fun waitForText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(text)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun capture(name: String) {
        ScreenshotFixture.capture(composeTestRule, name)
    }

    @Test
    fun tabletHomeLandscapeLight() {
        setAppContent(ThemeMode.LIGHT)
        waitForText("Search or paste URL")
        waitForText("Downloads")
        capture("tablet-home-landscape-light")
    }

    @Test
    fun tabletSearchLandscapeLight() {
        setAppContent(ThemeMode.LIGHT)
        waitForText("Search or paste URL")
        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        waitForText("Recent searches")
        capture("tablet-search-landscape-light")
    }

    @Test
    fun tabletDownloadsLandscapeDark() {
        setAppContent(ThemeMode.DARK)
        waitForText("Downloads")
        composeTestRule.onNodeWithText("Downloads").performClick()
        waitForText("Summer Music")
        capture("tablet-downloads-landscape-dark")
    }

    @Test
    fun tabletSettingsLandscapeLight() {
        setAppContent(ThemeMode.LIGHT)
        waitForText("Settings")
        composeTestRule.onAllNodesWithText("Settings")[0].performClick()
        waitForText("Appearance")
        capture("tablet-settings-landscape-light")
    }

    @Test
    fun tabletAppearanceLandscapeDark() {
        setAppContent(ThemeMode.DARK)
        waitForText("Settings")
        composeTestRule.onAllNodesWithText("Settings")[0].performClick()
        waitForText("Appearance")
        composeTestRule.onNodeWithText("Appearance").performClick()
        waitForText("Dynamic color")
        capture("tablet-appearance-landscape-dark")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
    fun tabletHomePortraitDark() {
        setAppContent(ThemeMode.DARK)
        waitForText("Search or paste URL")
        waitForText("Downloads")
        capture("tablet-home-portrait-dark")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-xhdpi")
    fun tabletSettingsPortraitLight() {
        setAppContent(ThemeMode.LIGHT)
        waitForText("Settings")
        composeTestRule.onAllNodesWithText("Settings")[0].performClick()
        waitForText("Appearance")
        capture("tablet-settings-portrait-light")
    }

    @Test
    fun tabletAdvancedOptionsLandscapeLight() {
        composeTestRule.setContent {
            CassandraTheme(appearance = settings(ThemeMode.LIGHT).appearance) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var options by remember {
                        mutableStateOf(
                            DownloadOptions(
                                sponsorBlockApi = "https://sponsor.ajay.app",
                                downloadSections = "*00:01:00-00:02:30",
                                removeChapters = "intro|outro",
                            ),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 32.dp, vertical = 20.dp),
                    ) {
                        DownloadOptionsEditor(
                            options = options,
                            onOptionsChange = { options = it },
                            summaryFirst = true,
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("Advanced options").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodes(hasSetTextAction())[0].performClick()
        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextInput("sponsor")
        composeTestRule.waitForIdle()
        waitForText("SponsorBlock API")
        capture("tablet-advanced-options-landscape-light")
    }
}
