package com.wyzro.cassandra

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.RoborazziOptions
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.github.takahirom.roborazzi.captureRoboImage
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotProviderInjection
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.feature.CassandraViewModel
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
        return CassandraViewModel(
            CassandraViewModel.Dependencies(
                settings = settingsRepository,
                tasks = FakeTaskRepository(tasks, details, logs),
                cookies = FakeCookieRepository(cookieProfiles),
                templates = templates,
                observedSources = observed,
                engine = FakeEngineGateway(),
                downloads = FakeDownloadGateway(),
                backupManager = BackupManager(settingsRepository, templates, observed, json),
                backupFiles = FakeBackupFileStore(),
                temporaryFiles = FakeTemporaryFileCleaner(),
                appUpdates = FakeAppUpdateGateway(),
                platform = FakePlatformActions(),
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

    private class FakeSettingsRepository(initial: AppSettings) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = state
        override suspend fun current(): AppSettings = state.value
        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            state.value = transform(state.value)
        }
        override suspend fun replace(settings: AppSettings) {
            state.value = settings
        }
    }

    private class FakeTaskRepository(
        private val tasks: List<TaskSummary>,
        private val details: Map<String, TaskDetailUi>,
        private val logs: Map<String, List<TaskLogUi>>,
    ) : TaskRepository {
        override fun queueSummaries(): Flow<List<TaskSummary>> = flowOf(
            tasks.filter { it.status in TaskStatuses.queue }
                .sortedWith(compareBy({ it.sortOrder }, { it.createdAtMillis })),
        )
        override fun historySummaries(): Flow<List<TaskSummary>> = flowOf(
            tasks.filter { it.status in TaskStatuses.terminal && !it.incognito }
                .sortedByDescending { it.updatedAtMillis },
        )
        override fun recentSummaries(): Flow<List<TaskSummary>> = flowOf(
            tasks.filter { it.status in TaskStatuses.recent }
                .sortedByDescending { it.updatedAtMillis }
                .take(3),
        )
        override fun storageSummaries(): Flow<List<TaskSummary>> = flowOf(
            tasks.filter { it.status in TaskStatuses.storage }
                .sortedWith(compareBy({ it.sortOrder }, { it.createdAtMillis })),
        )
        override fun activeCount(): Flow<Int> =
            flowOf(tasks.count { it.status in TaskStatuses.active })
        override fun observeTask(taskId: String): Flow<TaskDetailUi?> =
            flowOf(details[taskId])
        override fun observeLogs(taskId: String): Flow<List<TaskLogUi>> =
            flowOf(logs[taskId].orEmpty())
        override suspend fun protectedTaskIds(): Set<String> = emptySet()
        override suspend fun provenanceJson(taskId: String): String = "{}"
        override suspend fun clearHistory() = Unit
        override suspend fun clearLogs() = Unit
        override suspend fun clearTaskLogs(taskId: String) = Unit
        override suspend fun clearDownloadArchive() = Unit
    }

    private class FakeCookieRepository(
        private val profiles: List<CookieProfileUi>,
    ) : CookieRepository {
        override fun observeProfiles(): Flow<List<CookieProfileUi>> = flowOf(profiles)
        override suspend fun profile(profileId: String): CookieProfileUi? =
            profiles.firstOrNull { it.id == profileId }
        override suspend fun saveProfile(
            existingId: String?,
            label: String,
            siteKey: String,
            records: List<CookieRecord>,
            captureMode: String,
            isDefaultForSite: Boolean,
        ) = Unit
        override suspend fun resolveProfileId(explicitProfileId: String?, url: String): String? = null
        override suspend fun materialize(profileId: String, jobId: String): File =
            File.createTempFile("cookies", ".txt")
        override suspend fun readBackAndDelete(profileId: String, file: File) {
            file.delete()
        }
        override suspend fun exportText(profileId: String): String = ""
        override suspend fun markStatus(profileId: String, status: String) = Unit
        override suspend fun setDefault(profileId: String, isDefault: Boolean) = Unit
        override suspend fun delete(profileId: String) = Unit
        override suspend fun clearAll() = Unit
    }

    private class FakeTemplateRepository : TemplateRepository {
        override fun observeAll(): Flow<List<TemplateUi>> = flowOf(emptyList())
        override suspend fun getAll(): List<TemplateUi> = emptyList()
        override suspend fun save(
            id: String?,
            name: String,
            arguments: String,
            options: DownloadOptions?,
        ) = Unit
        override suspend fun delete(id: String) = Unit
    }

    private class FakeObservedSourceRepository : ObservedSourceRepository {
        override fun observeAll(): Flow<List<ObservedSourceUi>> = flowOf(emptyList())
        override suspend fun getAll(): List<ObservedSourceUi> = emptyList()
        override suspend fun save(
            id: String?,
            label: String,
            url: String,
            options: DownloadOptions,
            destinationUri: String,
            intervalMinutes: Long,
            wifiOnly: Boolean,
            chargingOnly: Boolean,
            enabled: Boolean,
        ) = Unit
        override suspend fun delete(id: String) = Unit
    }

    private class FakeEngineGateway : EngineGateway {
        override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.READY)
        override fun version(): String = "2025.11.12"
        override fun isStale(version: String): Boolean = false
        override suspend fun initialize() = Unit
        override suspend fun probe(
            url: String,
            flatPlaylist: Boolean,
            options: DownloadOptions,
            cookieFile: File?,
            processId: String,
            potProvider: PotProviderInjection?,
        ): MediaMetadata = MediaMetadata(id = "id", title = "Title", webpageUrl = url)
        override fun cancel(processId: String): Boolean = true
        override suspend fun update(channel: UpdateChannel): String = version()
        override suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult =
            EngineFreshnessResult(EngineFreshnessStatus.CURRENT, version(), version(), "")
    }

    private class FakeDownloadGateway : DownloadGateway {
        override suspend fun enqueueNow(
            specs: List<DownloadSpec>,
            scheduledAtMillis: Long,
            wifiOnly: Boolean?,
            chargingOnly: Boolean?,
        ): List<String> = specs.indices.map { "task-$it" }
        override fun startService() = Unit
        override fun pause(taskId: String) = Unit
        override fun resume(taskId: String) = Unit
        override fun cancel(taskId: String) = Unit
        override fun retry(taskId: String) = Unit
        override fun remove(taskId: String, deleteFile: Boolean) = Unit
        override fun reorder(taskId: String, direction: Int) = Unit
        override fun pauseAll() = Unit
        override fun resumeAll() = Unit
        override fun cancelAll() = Unit
        override suspend fun runningCount(): Int = 0
    }

    private class FakePlatformActions : PlatformActions {
        private val context: Context get() = ApplicationProvider.getApplicationContext()
        override fun string(resId: Int, vararg args: Any): String =
            context.getString(resId, *args)
        override fun isMeteredNetwork(): Boolean = false
        override fun scheduleDownload(
            scheduledAtMillis: Long,
            wifiOnly: Boolean,
            chargingOnly: Boolean,
        ) = Unit
        override fun schedulePeriodic() = Unit
        override fun checkObservedSourcesNow() = Unit
    }

    private class FakeBackupFileStore : BackupFileStore {
        override suspend fun write(uri: String, text: String) = Unit
        override suspend fun read(uri: String): String = ""
    }

    private class FakeTemporaryFileCleaner : TemporaryFileCleaner {
        override suspend fun clear(protectedTaskIds: Set<String>) = Unit
    }

    private class FakeAppUpdateGateway : AppUpdateGateway {
        override suspend fun check(
            currentVersion: String,
            channel: com.wyzro.cassandra.core.model.AppUpdateChannel,
        ): UpdateInfo? = null
        override suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File =
            File.createTempFile("update", ".apk")
    }
}
