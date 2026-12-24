package com.wyzro.cassandra

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Public showcase screenshots render the full app shell, including
 * the bottom navigation bar, with one fictional use case: the track
 * "Summer Music" by Harbor Lights. The same captures are copied to
 * `docs/screenshots` for the README.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ShowcaseScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun pinLocaleAndZone() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
        ScreenshotFixture.preloadShowcaseThumbnails()
    }

    private fun viewModel(
        themeMode: ThemeMode = ThemeMode.DARK,
        seedColorArgb: Long = 0xFF6750A4,
    ): CassandraViewModel = ScreenshotFixture.viewModel(
        settings = AppSettings(
            firstRunComplete = true,
            dynamicColor = false,
            themeMode = themeMode,
            seedColorArgb = seedColorArgb,
            engineVersion = "2025.11.12",
        ),
        tasks = ScreenshotFixture.modernTasks(),
    )

    private fun showcaseAppSettings(): AppSettings = AppSettings(
        firstRunComplete = true,
        dynamicColor = false,
        themeMode = ThemeMode.LIGHT,
        engineVersion = "2025.11.12",
        defaultOptions = DownloadOptions(
            mode = DownloadMode.AUDIO,
            audioFormat = "mp3",
            audioQuality = "320K",
        ),
    )

    private fun showcaseViewModel(): CassandraViewModel =
        ScreenshotFixture.viewModel(
            settings = showcaseAppSettings(),
            tasks = ScreenshotFixture.showcaseTasks(),
        )

    private fun capture(name: String) {
        ScreenshotFixture.capture(composeTestRule, name)
    }

    private fun waitForText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(text)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Composable
    private fun ShowcaseSurface(
        themeMode: ThemeMode = ThemeMode.DARK,
        seedColorArgb: Long = 0xFF6750A4,
        content: @Composable () -> Unit,
    ) {
        CassandraTheme(
            settings = AppSettings(
                dynamicColor = false,
                themeMode = themeMode,
                seedColorArgb = seedColorArgb,
            ),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    }

    private fun setShowcaseContent(viewModel: CassandraViewModel) {
        composeTestRule.setContent {
            CassandraTheme(settings = showcaseAppSettings()) {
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

    @Test
    fun showcaseHome() {
        setShowcaseContent(showcaseViewModel())
        composeTestRule.onNodeWithText("Link or search")
            .performTextInput("https://www.youtube.com/watch?v=summer-music")
        waitForText("Link detected.")
        waitForText("Summer Music")
        capture("showcase-home")
    }

    @Test
    fun showcasePreview() {
        val viewModel = showcaseViewModel()
        setShowcaseContent(viewModel)
        composeTestRule.onNodeWithText("Link or search")
            .performTextInput("https://www.youtube.com/watch?v=summer-music")
        viewModel.showProbePreview(
            ProbeState.Ready(
                url = "https://www.youtube.com/watch?v=summer-music",
                metadata = MediaMetadata(
                    id = "summer-music",
                    title = "Summer Music",
                    thumbnailUrl = ScreenshotFixture.showcaseThumbnail("summer-music"),
                    uploader = "Harbor Lights",
                    channel = "Harbor Lights",
                    extractor = "youtube",
                    webpageUrl = "https://www.youtube.com/watch?v=summer-music",
                    durationSeconds = 222,
                    viewCount = 128_000,
                    formats = listOf(
                        MediaFormat(
                            formatId = "251",
                            extension = "webm",
                            audioCodec = "opus",
                            audioBitrateKbps = 160.0,
                            fileSizeBytes = 4_500_000,
                        ),
                        MediaFormat(
                            formatId = "140",
                            extension = "m4a",
                            audioCodec = "mp4a.40.2",
                            audioBitrateKbps = 128.0,
                            fileSizeBytes = 3_600_000,
                        ),
                    ),
                ),
            ),
        )
        waitForText("Harbor Lights \u00b7 3:42 \u00b7 128K views \u00b7 youtube")
        composeTestRule.onNodeWithText("Change").performClick()
        waitForText("Audio format")
        capture("showcase-preview")
    }

    @Test
    fun showcaseDownloads() {
        setShowcaseContent(showcaseViewModel())
        composeTestRule.onNodeWithText("Downloads").performClick()
        waitForText("Summer Music")
        waitForText("Golden Hour Mix")
        capture("showcase-downloads")
    }

    @Test
    fun showcaseHistory() {
        setShowcaseContent(showcaseViewModel())
        composeTestRule.onNodeWithText("Downloads").performClick()
        waitForText("Summer Music")
        composeTestRule.onNodeWithText("History").performClick()
        waitForText("Coastal Walk")
        waitForText("Morning Run")
        capture("showcase-history")
    }

    @Test
    fun showcaseSettings() {
        setShowcaseContent(showcaseViewModel())
        composeTestRule.onNodeWithText("Settings").performClick()
        waitForText("About")
        capture("showcase-settings")
    }

    @Test
    fun showcaseAbout() {
        setShowcaseContent(showcaseViewModel())
        composeTestRule.onNodeWithText("Settings").performClick()
        waitForText("About")
        composeTestRule.onNodeWithText("About").performClick()
        waitForText("Wyzro")
        waitForText("Version 1.0.0")
        capture("showcase-about")
    }

    @Test
    fun advancedOptionsSearch() {
        composeTestRule.setContent {
            ShowcaseSurface {
                var options by remember { mutableStateOf(DownloadOptions()) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                ) {
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        summaryFirst = true,
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Advanced options").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Search advanced options").performClick()
        composeTestRule.onNodeWithText("Search advanced options").performTextInput("playlist")
        composeTestRule.waitForIdle()
        capture("advanced-options")
    }

    @Test
    fun homeAnalyzing() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        viewModel.showProbePreview(ProbeState.Analyzing("https://www.youtube.com/watch?v=showcase"))
        capture("home-analyzing")
    }

    @Test
    fun previewAudioChange() {
        viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                var options by remember {
                    mutableStateOf(DownloadOptions(mode = DownloadMode.AUDIO))
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        summaryFirst = true,
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Change").performClick()
        capture("preview-audio-change")
    }

    @Test
    fun previewVideoChange() {
        viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                var options by remember { mutableStateOf(DownloadOptions()) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        summaryFirst = true,
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Change").performClick()
        capture("preview-video-change")
    }

    @Test
    fun modernHomeLightBlue() {
        val viewModel = viewModel(ThemeMode.LIGHT, 0xFF0B57D0)
        composeTestRule.setContent {
            ShowcaseSurface(ThemeMode.LIGHT, 0xFF0B57D0) {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        composeTestRule.onNodeWithText("Link or search")
            .performTextInput("https://www.youtube.com/watch?v=showcase")
        capture("modern-home-light-blue")
    }

    @Test
    fun modernDownloadsDarkTeal() {
        ScreenshotFixture.preloadShowcaseThumbnails()
        val viewModel = viewModel(ThemeMode.DARK, 0xFF006A63)
        composeTestRule.setContent {
            ShowcaseSurface(ThemeMode.DARK, 0xFF006A63) {
                DownloadsScreen(viewModel = viewModel, onOpenTask = {})
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Summer Music")
                .fetchSemanticsNodes().isNotEmpty()
        }
        capture("modern-downloads-dark-teal")
    }

    @Test
    fun modernSettingsAppearanceLightRose() {
        val viewModel = viewModel(ThemeMode.LIGHT, 0xFF9C4368)
        composeTestRule.setContent {
            ShowcaseSurface(ThemeMode.LIGHT, 0xFF9C4368) {
                SettingsScreen(viewModel = viewModel, onOpenCookieProfiles = {})
            }
        }
        composeTestRule.onNodeWithText("Appearance").performClick()
        capture("modern-settings-appearance-light-rose")
    }

    @Test
    fun modernPreviewAudioDarkAmber() {
        viewModel(ThemeMode.DARK, 0xFF8A5A00)
        composeTestRule.setContent {
            ShowcaseSurface(ThemeMode.DARK, 0xFF8A5A00) {
                var options by remember {
                    mutableStateOf(DownloadOptions(mode = DownloadMode.AUDIO))
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        summaryFirst = true,
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Change").performClick()
        capture("modern-preview-audio-dark-amber")
    }

}
