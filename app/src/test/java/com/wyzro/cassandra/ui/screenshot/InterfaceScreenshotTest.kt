package com.wyzro.cassandra.ui.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.CassandraApp
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.SearchState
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
class InterfaceScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
        ScreenshotFixture.preloadShowcaseThumbnails()
    }

    private fun settings(
        themeMode: ThemeMode = ThemeMode.LIGHT,
        seedColorArgb: Long = 0xFF006A63,
    ) = AppSettings(
        firstRunComplete = true,
        onboardingVersion = 1,
        dynamicColor = false,
        themeMode = themeMode,
        seedColorArgb = seedColorArgb,
        engineVersion = "2026.12.12",
        lastSearchSource = SearchSource.YOUTUBE.name,
        searchHistory = listOf(
            "YOUTUBE\tsummer music",
            "SOUNDCLOUD\tgolden hour mix",
            "YOUTUBE\tcoastal walk",
        ),
        defaultOptions = DownloadOptions(
            mode = DownloadMode.AUDIO,
            audioFormat = "mp3",
            audioQuality = "320K",
        ),
    )

    private fun tasks() = ScreenshotFixture.showcaseTasks() + listOf(
        ScreenshotFixture.showcaseTasks().first {
            it.id == "showcase-coastal-walk"
        }.copy(
            id = "qc-duplicate-coastal",
            outputSizeBytes = 5_900_000,
            downloadedBytes = 5_900_000,
            totalBytes = 5_900_000,
            updatedAtMillis = ScreenshotFixture.BASE_MILLIS - 6_000_000,
            completedAtMillis = ScreenshotFixture.BASE_MILLIS - 6_000_000,
        ),
        ScreenshotFixture.showcaseTasks().first {
            it.id == "showcase-morning-run"
        }.copy(
            id = "qc-failed",
            title = "Rainy Day Tape",
            status = TaskStatus.FAILED,
            phase = DownloadPhase.QUEUED,
            progressPercent = 0f,
            outputUri = "",
            outputName = "",
            outputMimeType = "",
            outputSizeBytes = 0,
            updatedAtMillis = ScreenshotFixture.BASE_MILLIS - 5_000_000,
            completedAtMillis = 0,
        ),
    )

    private fun cookies() = listOf(
        CookieProfileUi(
            id = "qc-youtube",
            label = "YouTube",
            siteKey = "youtube.com",
            cookieCount = 24,
            earliestExpiryMillis = ScreenshotFixture.BASE_MILLIS + 86_400_000L * 90,
            status = "valid",
            isDefaultForSite = true,
            createdAtMillis = ScreenshotFixture.BASE_MILLIS - 86_400_000,
            updatedAtMillis = ScreenshotFixture.BASE_MILLIS,
            lastValidatedAtMillis = ScreenshotFixture.BASE_MILLIS,
        ),
        CookieProfileUi(
            id = "qc-instagram",
            label = "Instagram",
            siteKey = "instagram.com",
            cookieCount = 18,
            earliestExpiryMillis = ScreenshotFixture.BASE_MILLIS + 86_400_000L * 30,
            status = "valid",
            createdAtMillis = ScreenshotFixture.BASE_MILLIS - 172_800_000,
            updatedAtMillis = ScreenshotFixture.BASE_MILLIS - 3_600_000,
            lastValidatedAtMillis = ScreenshotFixture.BASE_MILLIS - 3_600_000,
        ),
    )

    private fun viewModel(
        themeMode: ThemeMode = ThemeMode.LIGHT,
        seedColorArgb: Long = 0xFF006A63,
        withTasks: Boolean = true,
        withCookies: Boolean = true,
    ): CassandraViewModel = ScreenshotFixture.viewModel(
        settings = settings(themeMode, seedColorArgb),
        tasks = if (withTasks) tasks() else emptyList(),
        cookieProfiles = if (withCookies) cookies() else emptyList(),
    )

    private fun setContent(
        viewModel: CassandraViewModel,
        themeMode: ThemeMode = ThemeMode.LIGHT,
        seedColorArgb: Long = 0xFF006A63,
    ) {
        composeTestRule.setContent {
            CassandraTheme(appearance = settings(themeMode, seedColorArgb).appearance) {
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
    }

    private fun capture(name: String) {
        ScreenshotFixture.capture(composeTestRule, name)
    }

    private fun waitForText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(text)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openSearch() {
        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        waitForText("Recent searches")
    }

    private fun openDownloads() {
        composeTestRule.onNodeWithContentDescription("History").performClick()
        waitForText("Summer Music")
    }

    private fun openSettings() {
        composeTestRule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Cookies")
    }

    @Test
    fun qcHome() {
        setContent(viewModel())
        waitForText("Search or paste URL")
        waitForText("Summer Music")
        capture("qc-home")
    }

    @Test
    fun qcSearchInitial() {
        setContent(viewModel())
        openSearch()
        capture("qc-search-initial")
    }

    @Test
    fun qcSearchResults() {
        val viewModel = viewModel()
        viewModel.showSearchPreview(
            SearchState.Results(
                source = SearchSource.YOUTUBE,
                query = "summer music",
                entries = listOf(
                    PlaylistEntry(
                        id = "summer-music",
                        url = "https://www.youtube.com/watch?v=summer-music",
                        title = "Summer Music",
                        thumbnailUrl = ScreenshotFixture.showcaseThumbnail(
                            "summer-music",
                        ),
                        durationSeconds = 222,
                        uploader = "Harbor Lights",
                        index = 0,
                    ),
                    PlaylistEntry(
                        id = "golden-hour",
                        url = "https://www.youtube.com/watch?v=golden-hour",
                        title = "Golden Hour Mix",
                        thumbnailUrl = ScreenshotFixture.showcaseThumbnail(
                            "golden-hour",
                        ),
                        durationSeconds = 1_845,
                        uploader = "Harbor Lights",
                        index = 1,
                    ),
                    PlaylistEntry(
                        id = "coastal-walk",
                        url = "https://www.youtube.com/watch?v=coastal-walk",
                        title = "Coastal Walk",
                        thumbnailUrl = ScreenshotFixture.showcaseThumbnail(
                            "coastal-walk",
                        ),
                        durationSeconds = 196,
                        uploader = "North Pier",
                        index = 2,
                    ),
                ),
            ),
        )
        setContent(viewModel)
        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        waitForText("Results for “summer music”")
        capture("qc-search-results")
    }

    @Test
    fun qcSearchNoResults() {
        val viewModel = viewModel()
        viewModel.showSearchPreview(
            SearchState.Results(
                source = SearchSource.YOUTUBE,
                query = "zzzz summer",
                entries = emptyList(),
            ),
        )
        setContent(viewModel)
        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        waitForText("Nothing found")
        capture("qc-search-no-results")
    }

    @Test
    fun qcDownloadsQueue() {
        setContent(viewModel())
        openDownloads()
        capture("qc-downloads-queue")
    }

    @Test
    fun qcDownloadsFilter() {
        setContent(viewModel())
        openDownloads()
        composeTestRule.onNodeWithContentDescription("Filter and sort")
            .performClick()
        waitForText("Status")
        capture("qc-downloads-filter")
    }

    @Test
    fun qcDownloadsOverflow() {
        setContent(viewModel())
        openDownloads()
        composeTestRule.onNodeWithText("History").performClick()
        waitForText("Coastal Walk")
        composeTestRule.onNodeWithContentDescription("More actions").performClick()
        waitForText("Remove duplicates (1)")
        capture("qc-downloads-overflow")
    }

    @Test
    fun qcDownloadsHistory() {
        setContent(viewModel())
        openDownloads()
        composeTestRule.onNodeWithText("History").performClick()
        waitForText("Coastal Walk")
        capture("qc-downloads-history")
    }

    @Test
    fun qcDownloadsEmpty() {
        setContent(viewModel(withTasks = false))
        composeTestRule.onNodeWithContentDescription("History").performClick()
        waitForText("Queue is empty")
        capture("qc-downloads-empty")
    }

    @Test
    fun qcSettingsRoot() {
        setContent(viewModel())
        openSettings()
        capture("qc-settings-root")
    }

    @Test
    fun qcCookies() {
        setContent(viewModel())
        openSettings()
        composeTestRule.onNodeWithText("Cookies").performClick()
        waitForText("Saved profiles")
        capture("qc-cookies")
    }

    @Test
    fun qcCookiesEmpty() {
        setContent(viewModel(withCookies = false))
        openSettings()
        composeTestRule.onNodeWithText("Cookies").performClick()
        waitForText("No cookie profiles")
        capture("qc-cookies-empty")
    }

    @Test
    fun qcAppearanceLight() {
        setContent(viewModel())
        openSettings()
        composeTestRule.onNodeWithText("Appearance").performClick()
        waitForText("Accent")
        capture("qc-appearance-light")
    }

    @Test
    fun qcAppearanceDark() {
        setContent(
            viewModel(themeMode = ThemeMode.DARK, seedColorArgb = 0xFF9C4368),
            themeMode = ThemeMode.DARK,
            seedColorArgb = 0xFF9C4368,
        )
        openSettings()
        composeTestRule.onNodeWithText("Appearance").performClick()
        waitForText("Accent")
        capture("qc-appearance-dark")
    }
}
