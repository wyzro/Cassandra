package com.wyzro.cassandra.ui.screenshot

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.fakes.FakeAppUpdateGateway
import com.wyzro.cassandra.fakes.FakeBackupFileStore
import com.wyzro.cassandra.fakes.FakeCookieRepository
import com.wyzro.cassandra.fakes.FakeDownloadGateway
import com.wyzro.cassandra.fakes.FakeEngineGateway
import com.wyzro.cassandra.fakes.FakeObservedSourceRepository
import com.wyzro.cassandra.fakes.FakePlatformActions
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.fakes.FakeTaskRepository
import com.wyzro.cassandra.fakes.FakeTemplateRepository
import com.wyzro.cassandra.fakes.FakeTemporaryFileCleaner
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.feature.CassandraViewModel
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkInfo

/**
 * Stateless screenshot fixture: every screen renders from in-memory
 * fakes with fixed timestamps, never from the production container,
 * database, or settings store. Goldens live in `src/test/snapshots`
 * and are verified in CI; recording is a manual workflow that
 */
object ScreenshotFixture {
    const val BASE_MILLIS = 1_730_000_000_000L

    /** Fixed locale and zone so dates and numbers render identically everywhere. */
    fun pinLocaleAndZone() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    /**
     * Presents an unmetered Wi-Fi connection so queue rows and the
     * preview sheet render their normal online state instead of
     * network-blocked warnings.
     */
    fun useUnmeteredWifi() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
            ?: return
        val shadow = Shadows.shadowOf(connectivity)
        // Robolectric resolves the active network by connection type.
        val network = ShadowNetwork.newInstance(ConnectivityManager.TYPE_WIFI)
        val info = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            NetworkInfo.State.CONNECTED,
        )
        shadow.addNetwork(network, info)
        shadow.setActiveNetworkInfo(info)
        shadow.setDefaultNetworkActive(true)
        val capabilities = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(capabilities).apply {
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        }
        shadow.setNetworkCapabilities(network, capabilities)
    }

    fun capture(rule: AndroidComposeTestRule<*, *>, name: String) {
        rule.waitForIdle()
        rule.onRoot().captureGolden(name)
    }

    /** For content whose animations never idle under Robolectric. */
    fun capturePaused(rule: AndroidComposeTestRule<*, *>, name: String) {
        rule.mainClock.advanceTimeBy(1_000)
        rule.onRoot().captureGolden(name)
    }

    private fun SemanticsNodeInteraction.captureGolden(name: String) {
        captureRoboImage(
            filePath = "src/test/snapshots/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(
                    // Absorbs cross-machine antialiasing noise only; a
                    // real layout or color change moves far more pixels.
                    changeThreshold = 0.01f,
                ),
            ),
        )
    }

    fun viewModel(
        settings: AppSettings = AppSettings(
            firstRunComplete = true,
            onboardingVersion = 1,
            dynamicColor = false,
            themeMode = ThemeMode.LIGHT,
            engineVersion = "2025.11.12",
        ),
        tasks: List<TaskSummary> = emptyList(),
        details: Map<String, TaskDetailUi> = emptyMap(),
        logs: Map<String, List<TaskLogUi>> = emptyMap(),
        cookieProfiles: List<CookieProfileUi> = emptyList(),
    ): CassandraViewModel {
        val settingsRepository = FakeSettingsRepository(settings)
        val templates = FakeTemplateRepository()
        val observed = FakeObservedSourceRepository()
        val json = testJson()
        return CassandraViewModel(
            CassandraViewModel.Dependencies(
                settings = settingsRepository,
                tasks = FakeTaskRepository(tasks, details, logs),
                cookies = FakeCookieRepository(cookieProfiles),
                templates = templates,
                observedSources = observed,
                engine = FakeEngineGateway(versionName = "2025.11.12"),
                downloads = FakeDownloadGateway(),
                backupManager = BackupManager(settingsRepository, templates, observed, json),
                backupFiles = FakeBackupFileStore(retain = false),
                temporaryFiles = FakeTemporaryFileCleaner(),
                appUpdates = FakeAppUpdateGateway(updateInfo = null),
                platform = FakePlatformActions { resId, args ->
                    ApplicationProvider.getApplicationContext<Context>()
                        .getString(resId, *args)
                },
            ),
        )
    }

    /** Queue, history, and bulk rows used by the downloads screenshots. */
    fun standardTasks(): List<TaskSummary> = listOf(
        TaskSummary(
            id = "screenshot-running",
            url = "https://www.youtube.com/watch?v=cassandra",
            title = "Cassandra design walkthrough",
            extractor = "youtube",
            mediaId = "cassandra",
            status = TaskStatus.RUNNING,
            phase = DownloadPhase.DOWNLOADING_VIDEO,
            progressPercent = 64f,
            downloadedBytes = 84_000_000,
            totalBytes = 131_000_000,
            speedBytesPerSecond = 4_200_000,
            etaSeconds = 11,
            sortOrder = 1000,
            createdAtMillis = BASE_MILLIS - 60_000,
            updatedAtMillis = BASE_MILLIS,
            startedAtMillis = BASE_MILLIS - 30_000,
        ),
        TaskSummary(
            id = "screenshot-completed",
            url = "https://example.com/media/cassandra",
            title = "Material 3 media session",
            extractor = "example",
            mediaId = "material",
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 48_000_000,
            totalBytes = 48_000_000,
            outputUri = "content://media/external/downloads/1",
            outputName = "Material 3 media session.mp4",
            outputMimeType = "video/mp4",
            outputSizeBytes = 48_000_000,
            sortOrder = 2000,
            createdAtMillis = BASE_MILLIS - 3_600_000,
            updatedAtMillis = BASE_MILLIS - 3_000_000,
            startedAtMillis = BASE_MILLIS - 3_500_000,
            completedAtMillis = BASE_MILLIS - 3_000_000,
        ),
    ) + (1..6).map { index ->
        TaskSummary(
            id = "screenshot-queue-$index",
            url = "https://example.com/media/$index",
            title = "Bulk media item $index",
            extractor = "example",
            mediaId = "bulk-$index",
            status = if (index % 3 == 0) TaskStatus.PAUSED else TaskStatus.QUEUED,
            phase = DownloadPhase.QUEUED,
            progressPercent = index * 9f,
            sortOrder = 3000L + index,
            createdAtMillis = BASE_MILLIS - index * 10_000L,
            updatedAtMillis = BASE_MILLIS - index * 1_000L,
        )
    }

    fun modernTasks(): List<TaskSummary> = listOf(
        TaskSummary(
            id = "modern-running",
            url = "https://www.youtube.com/watch?v=modern",
            title = "Summer Music",
            thumbnailUrl = showcaseThumbnail("summer-music"),
            extractor = "youtube",
            status = TaskStatus.RUNNING,
            phase = DownloadPhase.DOWNLOADING,
            progressPercent = 42f,
            downloadedBytes = 5_400_000,
            totalBytes = 12_800_000,
            speedBytesPerSecond = 1_900_000,
            etaSeconds = 4,
            createdAtMillis = BASE_MILLIS - 20_000,
            updatedAtMillis = BASE_MILLIS,
        ),
        TaskSummary(
            id = "modern-paused",
            url = "https://www.youtube.com/watch?v=paused",
            title = "Golden Hour Mix",
            thumbnailUrl = showcaseThumbnail("golden-hour"),
            extractor = "youtube",
            status = TaskStatus.PAUSED,
            phase = DownloadPhase.QUEUED,
            progressPercent = 18f,
            downloadedBytes = 900_000,
            totalBytes = 5_000_000,
            createdAtMillis = BASE_MILLIS - 30_000,
            updatedAtMillis = BASE_MILLIS - 10_000,
        ),
    )

    /**
     * Beach thumbnail from test resources. The photos are public
     * domain / CC0 (Wikimedia Commons: "Phuket - Nai Harn Beach 008"
     * and "Palmbeach1"); they ship only in tests, never in the APK.
     */
    fun showcaseThumbnail(name: String): String =
        File("src/test/resources/showcase/$name.jpg").absoluteFile.toURI().toString()

    /** Loads showcase thumbnails into the image cache before capture. */
    fun preloadShowcaseThumbnails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = SingletonImageLoader.get(context)
        runBlocking {
            listOf("summer-music", "coastal-walk", "golden-hour", "morning-run")
                .forEach { name ->
                    loader.execute(
                        ImageRequest.Builder(context)
                            .data(showcaseThumbnail(name))
                            .build(),
                    )
                }
        }
    }

    /**
     * One coherent fictional use case for the public showcase:
     * "Summer Music" by Harbor Lights downloading as MP3, one queued
     * and one paused track behind it, and two completed tracks in
     * history. All titles, channels, and links are fictional.
     */
    fun showcaseTasks(): List<TaskSummary> = listOf(
        TaskSummary(
            id = "showcase-summer-music",
            url = "https://www.youtube.com/watch?v=summer-music",
            title = "Summer Music",
            thumbnailUrl = showcaseThumbnail("summer-music"),
            extractor = "youtube",
            mediaId = "summer-music",
            status = TaskStatus.RUNNING,
            phase = DownloadPhase.DOWNLOADING_AUDIO,
            progressPercent = 62f,
            downloadedBytes = 5_600_000,
            totalBytes = 9_000_000,
            speedBytesPerSecond = 1_800_000,
            etaSeconds = 2,
            sortOrder = 1000,
            createdAtMillis = BASE_MILLIS - 120_000,
            updatedAtMillis = BASE_MILLIS,
            startedAtMillis = BASE_MILLIS - 90_000,
        ),
        TaskSummary(
            id = "showcase-golden-hour",
            url = "https://www.youtube.com/watch?v=golden-hour",
            title = "Golden Hour Mix",
            thumbnailUrl = showcaseThumbnail("golden-hour"),
            extractor = "youtube",
            mediaId = "golden-hour",
            status = TaskStatus.QUEUED,
            phase = DownloadPhase.QUEUED,
            sortOrder = 2000,
            createdAtMillis = BASE_MILLIS - 100_000,
            updatedAtMillis = BASE_MILLIS - 100_000,
        ),
        TaskSummary(
            id = "showcase-shoreline",
            url = "https://www.youtube.com/watch?v=shoreline",
            title = "Shoreline",
            thumbnailUrl = showcaseThumbnail("morning-run"),
            extractor = "youtube",
            mediaId = "shoreline",
            status = TaskStatus.PAUSED,
            phase = DownloadPhase.DOWNLOADING_AUDIO,
            progressPercent = 18f,
            downloadedBytes = 1_400_000,
            totalBytes = 7_800_000,
            sortOrder = 3000,
            createdAtMillis = BASE_MILLIS - 3_600_000,
            updatedAtMillis = BASE_MILLIS - 1_800_000,
            startedAtMillis = BASE_MILLIS - 3_500_000,
        ),
        TaskSummary(
            id = "showcase-coastal-walk",
            url = "https://www.youtube.com/watch?v=coastal-walk",
            title = "Coastal Walk",
            thumbnailUrl = showcaseThumbnail("coastal-walk"),
            extractor = "youtube",
            mediaId = "coastal-walk",
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 7_400_000,
            totalBytes = 7_400_000,
            outputUri = "content://media/external/downloads/11",
            outputName = "Coastal Walk.mp3",
            outputMimeType = "audio/mpeg",
            outputSizeBytes = 7_400_000,
            sortOrder = 4000,
            createdAtMillis = BASE_MILLIS - 7_200_000,
            updatedAtMillis = BASE_MILLIS - 7_000_000,
            startedAtMillis = BASE_MILLIS - 7_100_000,
            completedAtMillis = BASE_MILLIS - 7_000_000,
        ),
        TaskSummary(
            id = "showcase-morning-run",
            url = "https://www.youtube.com/watch?v=morning-run",
            title = "Morning Run",
            thumbnailUrl = showcaseThumbnail("morning-run"),
            extractor = "youtube",
            mediaId = "morning-run",
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            progressPercent = 100f,
            downloadedBytes = 6_100_000,
            totalBytes = 6_100_000,
            outputUri = "content://media/external/downloads/12",
            outputName = "Morning Run.mp3",
            outputMimeType = "audio/mpeg",
            outputSizeBytes = 6_100_000,
            sortOrder = 5000,
            createdAtMillis = BASE_MILLIS - 86_400_000,
            updatedAtMillis = BASE_MILLIS - 86_200_000,
            startedAtMillis = BASE_MILLIS - 86_300_000,
            completedAtMillis = BASE_MILLIS - 86_200_000,
        ),
    )

    fun completedDetail(): Map<String, TaskDetailUi> {
        val summary = standardTasks().first { it.id == "screenshot-completed" }
        return mapOf(
            summary.id to TaskDetailUi(
                id = summary.id,
                url = summary.url,
                title = summary.title,
                extractor = summary.extractor,
                mediaId = summary.mediaId,
                spec = DownloadSpec(
                    url = "https://www.youtube.com/watch?v=cassandra",
                    title = "Cassandra design walkthrough",
                    extractor = "youtube",
                    mediaId = "cassandra",
                    uploader = "Cassandra",
                    durationSeconds = 754,
                ),
                status = summary.status,
                phase = summary.phase,
                progressPercent = summary.progressPercent,
                downloadedBytes = summary.downloadedBytes,
                totalBytes = summary.totalBytes,
                attemptCount = 1,
                outputUri = summary.outputUri,
                outputName = summary.outputName,
                outputMimeType = summary.outputMimeType,
                outputSizeBytes = summary.outputSizeBytes,
                sortOrder = summary.sortOrder,
                createdAtMillis = summary.createdAtMillis,
                updatedAtMillis = summary.updatedAtMillis,
                startedAtMillis = summary.startedAtMillis,
                completedAtMillis = summary.completedAtMillis,
            ),
        )
    }

    fun completedLogs(): Map<String, List<TaskLogUi>> = mapOf(
        "screenshot-completed" to listOf(
            TaskLogUi(
                id = 1,
                taskId = "screenshot-completed",
                level = "info",
                message = "Saved Material 3 media session.mp4.",
                createdAtMillis = BASE_MILLIS - 3_000_000,
            ),
        ),
    )
}
