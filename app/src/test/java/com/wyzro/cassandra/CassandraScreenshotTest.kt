package com.wyzro.cassandra

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.cookies.CookieProfilesScreen
import com.wyzro.cassandra.feature.downloads.DownloadsScreen
import com.wyzro.cassandra.feature.downloads.TaskDetailScreen
import com.wyzro.cassandra.feature.home.HomeScreen
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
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

    private val application: CassandraApplication
        get() = ApplicationProvider.getApplicationContext()

    private fun viewModel(): CassandraViewModel {
        runBlocking {
            application.container.settingsStore.update {
                it.copy(
                    firstRunComplete = true,
                    dynamicColor = false,
                    themeMode = ThemeMode.LIGHT,
                )
            }
        }
        return CassandraViewModel(application)
    }

    private fun capture(name: String) {
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(
            "build/outputs/roborazzi/$name.png",
        )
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
        val viewModel = viewModel()
        runBlocking {
            application.container.settingsStore.update {
                it.copy(themeMode = ThemeMode.DARK, dynamicColor = false)
            }
        }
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
        seedTasks()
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
        seedTasks()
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

    private fun seedTasks() {
        val container = application.container
        val now = System.currentTimeMillis()
        val spec = DownloadSpec(
            url = "https://www.youtube.com/watch?v=cassandra",
            title = "Cassandra design walkthrough",
            extractor = "youtube",
            mediaId = "cassandra",
            uploader = "Cassandra",
            durationSeconds = 754,
        )
        val specJson = container.json.encodeToString(spec)
        runBlocking {
            container.database.downloadTasks().insertAll(
                listOf(
                    DownloadTaskEntity(
                        id = "screenshot-running",
                        url = spec.url,
                        title = spec.title,
                        extractor = spec.extractor,
                        mediaId = spec.mediaId,
                        specJson = specJson,
                        specHash = "running",
                        status = "RUNNING",
                        phase = "DOWNLOADING_VIDEO",
                        progressPercent = 64f,
                        downloadedBytes = 84_000_000,
                        totalBytes = 131_000_000,
                        speedBytesPerSecond = 4_200_000,
                        etaSeconds = 11,
                        attemptCount = 1,
                        sortOrder = 1000,
                        createdAtMillis = now - 60_000,
                        updatedAtMillis = now,
                        startedAtMillis = now - 30_000,
                    ),
                    DownloadTaskEntity(
                        id = "screenshot-completed",
                        url = "https://example.com/media/cassandra",
                        title = "Material 3 media session",
                        extractor = "example",
                        mediaId = "material",
                        specJson = specJson,
                        specHash = "completed",
                        status = "COMPLETED",
                        phase = "COMPLETED",
                        progressPercent = 100f,
                        downloadedBytes = 48_000_000,
                        totalBytes = 48_000_000,
                        attemptCount = 1,
                        outputUri = "content://media/external/downloads/1",
                        outputName = "Material 3 media session.mp4",
                        outputMimeType = "video/mp4",
                        outputSizeBytes = 48_000_000,
                        sortOrder = 2000,
                        createdAtMillis = now - 3_600_000,
                        updatedAtMillis = now - 3_000_000,
                        startedAtMillis = now - 3_500_000,
                        completedAtMillis = now - 3_000_000,
                    ),
                ),
            )
            container.database.taskLogs().insert(
                TaskLogEntity(
                    taskId = "screenshot-completed",
                    level = "info",
                    message = "Saved Material 3 media session.mp4.",
                    createdAtMillis = now - 3_000_000,
                ),
            )
        }
    }
}
