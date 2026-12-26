package com.wyzro.cassandra.ui.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.AppearanceSettings
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings pages beyond the root, at a narrower phone width than the other
 * screenshot tests: each category, the advanced disclosure, the row dropdown
 * menu, and the layout at a large font scale. Each test captures several
 * states of one flow so the suite stays within its time budget.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class SettingsScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
    }

    private fun showSettings(
        themeMode: ThemeMode = ThemeMode.LIGHT,
        fontScale: Float = 1f,
    ) {
        val viewModel = ScreenshotFixture.viewModel(
            settings = AppSettings(
                firstRunComplete = true,
                onboardingVersion = 1,
                dynamicColor = false,
                themeMode = themeMode,
                engineVersion = "2025.11.12",
            ),
        )
        composeTestRule.setContent {
            CassandraTheme(appearance = AppearanceSettings(themeMode = themeMode)) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                ) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        SettingsScreen(viewModel = viewModel, onOpenCookieProfiles = {})
                    }
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Appearance")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun capture(name: String) = ScreenshotFixture.capture(composeTestRule, name)

    private fun scrollTo(text: String) {
        composeTestRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText(text))
    }

    private fun openCategory(name: String) {
        composeTestRule.onNodeWithText(name).performClick()
        composeTestRule.waitForIdle()
    }

    /** Returns to the category list; the top-bar back arrow does it when a category is open. */
    private fun backToCategories() {
        composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        composeTestRule.waitForIdle()
    }

    @Test
    fun settingsDownloadsPages() {
        showSettings()
        openCategory("Downloads")
        capture("settings-downloads-top")
        scrollTo("Automatic retry")
        capture("settings-downloads-queue")
        scrollTo("Network and storage")
        capture("settings-downloads-network")
        scrollTo("Advanced")
        composeTestRule.onNodeWithText("Advanced").performClick()
        composeTestRule.waitForIdle()
        scrollTo("Download engine")
        capture("settings-downloads-advanced")
    }

    @Test
    fun settingsAppearancePages() {
        showSettings()
        openCategory("Appearance")
        capture("settings-appearance-light")
        scrollTo("Theme mode")
        composeTestRule.onNodeWithText("Theme mode").performClick()
        composeTestRule.waitForIdle()
        capture("settings-appearance-menu")
    }

    @Test
    fun settingsAppearanceDark() {
        showSettings(themeMode = ThemeMode.DARK)
        openCategory("Appearance")
        capture("settings-appearance-dark")
    }

    @Test
    fun settingsSearchPrivacyAndAbout() {
        showSettings()
        composeTestRule.onNodeWithText("Search settings").performClick()
        composeTestRule.onNodeWithText("Search settings").performTextInput("retr")
        composeTestRule.waitForIdle()
        capture("settings-root-search")
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        composeTestRule.waitForIdle()
        openCategory("Privacy")
        capture("settings-privacy-top")
        scrollTo("Log retention")
        capture("settings-privacy-bottom")
        backToCategories()
        openCategory("About")
        scrollTo("Storage")
        capture("settings-about-storage")
        scrollTo("Backup and data")
        capture("settings-about-backup")
    }

    /** Rows and button pairs must stay readable when the system font is enlarged. */
    @Test
    fun settingsLargeFont() {
        showSettings(fontScale = 1.5f)
        openCategory("Downloads")
        scrollTo("Concurrent downloads")
        capture("settings-large-font")
    }
}
