package com.wyzro.cassandra.ui.screenshot

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.BuildConfig
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.home.PerItemOverride
import com.wyzro.cassandra.feature.home.PerItemOverrideDialog
import com.wyzro.cassandra.feature.home.PreviewContent
import com.wyzro.cassandra.feature.settings.AboutSection
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.SettingsActions
import com.wyzro.cassandra.feature.settings.SettingsAutomationSection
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
class WorkflowScreenshotTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        ScreenshotFixture.pinLocaleAndZone()
        ScreenshotFixture.useUnmeteredWifi()
    }

    private fun settings() = AppSettings(
        firstRunComplete = true,
        onboardingVersion = 1,
        dynamicColor = false,
        themeMode = ThemeMode.LIGHT,
        engineVersion = "2025.11.12",
    )

    private fun actions() = SettingsActions(
        updateSettings = {},
        showMessage = {},
        saveTemplate = { _, _, _, _ -> },
        deleteTemplate = {},
        saveObservedSource = { _, _, _, _, _, _, _, _ -> },
        deleteObservedSource = {},
        checkObservedSourcesNow = {},
        remove = { _, _ -> },
        clearHistory = {},
        clearLogs = {},
        clearTemporaryFiles = {},
        clearDownloadArchive = {},
        prepareBackupExport = {},
        initializeEngine = {},
        updateEngine = {},
        writePendingBackup = {},
        importBackupFrom = {},
    )

    @Test
    fun playlistPerItem() {
        val entries = listOf(
            PlaylistEntry(
                id = "one",
                url = "https://example.com/watch/one",
                title = "Opening session",
                durationSeconds = 754,
                uploader = "Cassandra",
                index = 1,
            ),
            PlaylistEntry(
                id = "two",
                url = "https://example.com/watch/two",
                title = "Deep dive: formats and presets",
                durationSeconds = 1830,
                uploader = "Cassandra",
                index = 2,
            ),
            PlaylistEntry(
                id = "three",
                url = "https://example.com/watch/three",
                title = "Closing remarks",
                durationSeconds = 402,
                uploader = "Cassandra",
                index = 3,
            ),
        )
        composeTestRule.setContent {
            CassandraTheme(appearance = settings().appearance) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PreviewContent(
                        url = "https://example.com/playlist",
                        metadata = MediaMetadata(
                            id = "playlist",
                            title = "Media sessions",
                            uploader = "Cassandra",
                            extractor = "example",
                            playlistTitle = "Media sessions",
                            playlistEntries = entries,
                        ),
                        initialOptions = DownloadOptions(),
                        cookieProfiles = emptyList(),
                        templates = emptyList(),
                        onDismiss = {},
                        onMessage = {},
                        onDownload = { _, _, _, _, _, _, _ -> },
                    )
                }
            }
        }
        ScreenshotFixture.capture(composeTestRule, "playlist-per-item")
    }

    @Test
    fun perItemDialog() {
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.activity.setContent {
            CassandraTheme(appearance = settings().appearance) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PerItemOverrideDialog(
                        title = "Deep dive: formats and presets",
                        override = PerItemOverride(
                            mode = DownloadMode.AUDIO,
                            preset = QualityPreset.P720,
                            audioFormat = "mp3",
                        ),
                        showPresetAndAudio = true,
                        onSave = {},
                        onDismiss = {},
                    )
                }
            }
        }
        ScreenshotFixture.capturePaused(composeTestRule, "per-item-dialog")
    }

    @Test
    fun settingsAutomation() {
        composeTestRule.setContent {
            CassandraTheme(appearance = settings().appearance) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        SettingsAutomationSection(
                            general = settings().general.copy(
                                automationEnabled = true,
                                automationToken =
                                    "screenshot-fixture-token-0123456789abcd",
                            ),
                            actions = actions(),
                        )
                    }
                }
            }
        }
        ScreenshotFixture.capture(composeTestRule, "settings-automation")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h1000dp-xxhdpi")
    fun aboutUpdateChannel() {
        composeTestRule.setContent {
            CassandraTheme(appearance = settings().appearance) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        AboutSection(
                            engineVersion = settings().engineVersion,
                            appUpdateChannel = AppUpdateChannel.BETA,
                            appVersion = BuildConfig.VERSION_NAME,
                            availableBytes = 12_000_000_000,
                            appUpdate = AppUpdateState(),
                            resumeTick = 0,
                            onShowLicense = {},
                            onShowNotices = {},
                            onCheckUpdate = {},
                            onDownloadUpdate = { _, _, _ -> },
                            onInstallFailed = {},
                            onAppUpdateChannelChange = {},
                        )
                    }
                }
            }
        }
        ScreenshotFixture.capture(composeTestRule, "about-update-channel")
    }
}
