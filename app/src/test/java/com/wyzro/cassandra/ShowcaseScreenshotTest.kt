package com.wyzro.cassandra

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ShowcaseScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val application: CassandraApplication
        get() = ApplicationProvider.getApplicationContext()

    private fun viewModel(
        themeMode: ThemeMode = ThemeMode.DARK,
        seedColorArgb: Long = 0xFF6750A4,
    ): CassandraViewModel {
        runBlocking {
            application.container.settingsStore.update {
                it.copy(
                    firstRunComplete = true,
                    dynamicColor = false,
                    themeMode = themeMode,
                    seedColorArgb = seedColorArgb,
                )
            }
        }
        return CassandraViewModel(application)
    }

    private fun capture(name: String) {
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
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

    @Test
    fun showcaseHomeSingle() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        capture("showcase-home-single")
    }

    @Test
    fun showcaseHomeBulk() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        composeTestRule.onNodeWithText("Link or search").performTextInput("https://example.com/one\nhttps://example.com/two")
        capture("showcase-home-bulk")
    }

    @Test
    fun showcaseSearchResults() {
        val viewModel = viewModel()
        val entries = listOf(
            PlaylistEntry(
                id = "showcase-1",
                url = "https://www.youtube.com/watch?v=showcase-1",
                title = "Cassandra design walkthrough",
                durationSeconds = 754,
                uploader = "Cassandra",
                index = 1,
            ),
            PlaylistEntry(
                id = "showcase-2",
                url = "https://www.youtube.com/watch?v=showcase-2",
                title = "Material 3 media session",
                durationSeconds = 482,
                uploader = "Cassandra",
                index = 2,
            ),
            PlaylistEntry(
                id = "showcase-3",
                url = "https://www.youtube.com/watch?v=showcase-3",
                title = "Bulk downloads, explained",
                durationSeconds = 366,
                uploader = "Cassandra",
                index = 3,
            ),
        )
        val field = CassandraViewModel::class.java.getDeclaredField("_searchState")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val state = field.get(viewModel) as MutableStateFlow<SearchState>
        composeTestRule.setContent {
            ShowcaseSurface {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        composeTestRule.onNodeWithText("Link or search").performTextInput("cassandra")
        state.value = SearchState.Results(SearchSource.YOUTUBE, "cassandra", entries)
        capture("showcase-search-results")
    }

    @Test
    fun showcasePreviewOptions() {
        viewModel()
        val metadata = MediaMetadata(
            id = "showcase",
            title = "Cassandra design walkthrough",
            uploader = "Cassandra",
            durationSeconds = 754,
            extractor = "youtube",
            formats = listOf(
                MediaFormat(
                    formatId = "137",
                    extension = "mp4",
                    width = 1920,
                    height = 1080,
                    fps = 30.0,
                    videoCodec = "avc1.640028",
                    fileSizeBytes = 131_000_000,
                ),
                MediaFormat(
                    formatId = "136",
                    extension = "mp4",
                    width = 1280,
                    height = 720,
                    fps = 30.0,
                    videoCodec = "avc1.4d401f",
                    fileSizeBytes = 74_000_000,
                ),
                MediaFormat(
                    formatId = "135",
                    extension = "mp4",
                    width = 854,
                    height = 480,
                    fps = 30.0,
                    videoCodec = "avc1.4d401e",
                    fileSizeBytes = 38_000_000,
                ),
                MediaFormat(
                    formatId = "140",
                    extension = "m4a",
                    audioCodec = "mp4a.40.2",
                    fileSizeBytes = 12_000_000,
                ),
            ),
            subtitles = listOf(
                SubtitleTrack(language = "en", name = "English", automatic = true),
                SubtitleTrack(language = "id", name = "Indonesian", automatic = true),
                SubtitleTrack(language = "es", name = "Spanish", automatic = true),
            ),
        )
        composeTestRule.setContent {
            ShowcaseSurface {
                var options by remember { mutableStateOf(DownloadOptions()) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                ) {
                    Text("Media preview")
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        metadata = metadata,
                        summaryFirst = true,
                    )
                }
            }
        }
        capture("showcase-preview-options")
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
        val field = CassandraViewModel::class.java.getDeclaredField("_probeState")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val state = field.get(viewModel) as MutableStateFlow<ProbeState>
        composeTestRule.setContent {
            ShowcaseSurface {
                HomeScreen(viewModel = viewModel, onOpenDownloads = {}, onOpenTask = {})
            }
        }
        state.value = ProbeState.Analyzing("https://www.youtube.com/watch?v=showcase")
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
    fun showcaseDownloads() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                DownloadsScreen(viewModel = viewModel, onOpenTask = {})
            }
        }
        capture("showcase-downloads")
    }

    @Test
    fun showcaseCookies() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                CookieProfilesScreen(
                    viewModel = viewModel,
                    onBack = {},
                    showBack = false,
                    onOpenHome = {},
                )
            }
        }
        capture("showcase-cookies")
    }

    @Test
    fun showcaseSettings() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                SettingsScreen(viewModel = viewModel, onOpenCookieProfiles = {})
            }
        }
        capture("showcase-settings")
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
        val viewModel = viewModel(ThemeMode.DARK, 0xFF006A63)
        runBlocking {
            application.container.database.downloadTasks().insertAll(
                listOf(
                    com.wyzro.cassandra.core.data.DownloadTaskEntity(
                        id = "modern-running",
                        url = "https://www.youtube.com/watch?v=modern",
                        title = "Touch-Tone Telephone",
                        extractor = "youtube",
                        specJson = "{}",
                        specHash = "modern-running",
                        status = "RUNNING",
                        phase = "DOWNLOADING",
                        progressPercent = 42f,
                        downloadedBytes = 5_400_000,
                        totalBytes = 12_800_000,
                        speedBytesPerSecond = 1_900_000,
                        etaSeconds = 4,
                        createdAtMillis = 2,
                        updatedAtMillis = 2,
                    ),
                    com.wyzro.cassandra.core.data.DownloadTaskEntity(
                        id = "modern-paused",
                        url = "https://www.youtube.com/watch?v=paused",
                        title = "Fine",
                        extractor = "youtube",
                        specJson = "{}",
                        specHash = "modern-paused",
                        status = "PAUSED",
                        phase = "PAUSED",
                        progressPercent = 18f,
                        downloadedBytes = 900_000,
                        totalBytes = 5_000_000,
                        createdAtMillis = 1,
                        updatedAtMillis = 1,
                    ),
                ),
            )
        }
        composeTestRule.setContent {
            ShowcaseSurface(ThemeMode.DARK, 0xFF006A63) {
                DownloadsScreen(viewModel = viewModel, onOpenTask = {})
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Touch-Tone Telephone")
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

    @Test
    fun settingsAutoDownloadSharedLinks() {
        val viewModel = viewModel()
        composeTestRule.setContent {
            ShowcaseSurface {
                SettingsScreen(viewModel = viewModel, onOpenCookieProfiles = {})
            }
        }
        composeTestRule.onNodeWithText("Downloads").performClick()
        composeTestRule.onNodeWithText("Auto-download shared links").performScrollTo()
        capture("settings-auto-download-shared-links")
    }
}
