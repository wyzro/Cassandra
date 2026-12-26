package com.wyzro.cassandra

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
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.home.SearchSubmitOutcome
import com.wyzro.cassandra.feature.settings.SettingsController
import com.wyzro.cassandra.ui.thumbnailBucket
import com.wyzro.cassandra.ui.thumbnailUrlForWidth
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EfficiencyTest {
    @Test
    fun dismissedProbeKeepsRunningAndResultIsReused() = runBlocking {
        val engine = CountingEngine()
        val home = homeController(engine)
        val entry = PlaylistEntry(
            id = "abc",
            url = "https://www.youtube.com/watch?v=abc",
            title = "Title",
        )

        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertEquals(listOf(false), engine.flatFlags)

        home.clearProbe()
        assertEquals(ProbeState.Idle, home.probeState.value)
        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertTrue(home.probeState.value is ProbeState.Analyzing)

        engine.gate.complete(Unit)
        withTimeout(2_000) {
            while (home.probeState.value !is ProbeState.Ready) delay(5)
        }
        home.clearProbe()
        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertTrue(home.probeState.value is ProbeState.Ready)
    }

    @Test
    fun thumbnailVariantMatchesDisplayWidth() {
        val url = "https://i.ytimg.com/vi/abc/maxresdefault.jpg"
        assertEquals(
            "https://i.ytimg.com/vi/abc/mqdefault.jpg",
            thumbnailUrlForWidth(url, 320),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            thumbnailUrlForWidth(url, 640),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/sddefault.jpg",
            thumbnailUrlForWidth(url, 960),
        )
        assertEquals(320, thumbnailBucket(288))
        assertEquals(960, thumbnailBucket(1_080))
        assertEquals(
            "https://example.com/image.jpg",
            thumbnailUrlForWidth("https://example.com/image.jpg", 320),
        )
    }

    @Test
    fun submitSearchRoutesAndRecordsHistoryUnlessIncognito() = runBlocking {
        val engine = CountingEngine().apply { gate.complete(Unit) }
        val settings = EfficiencySettingsRepository()
        val home = homeController(engine, settings)

        assertEquals(
            SearchSubmitOutcome.BLANK,
            home.submitSearch(SearchSource.YOUTUBE, "  ", DownloadOptions()),
        )
        assertEquals(
            SearchSubmitOutcome.BULK,
            home.submitSearch(
                SearchSource.YOUTUBE,
                "https://example.test/a https://example.test/b",
                DownloadOptions(),
            ),
        )
        assertEquals(0, engine.probeCalls)
        assertEquals(
            SearchSubmitOutcome.ANALYZE,
            home.submitSearch(
                SearchSource.YOUTUBE,
                "https://www.youtube.com/watch?v=abc",
                DownloadOptions(),
            ),
        )
        assertTrue(settings.current().searchHistory.isEmpty())

        assertEquals(
            SearchSubmitOutcome.SEARCH,
            home.submitSearch(SearchSource.SOUNDCLOUD, "lofi beats", DownloadOptions()),
        )
        assertEquals("SOUNDCLOUD", settings.current().lastSearchSource)
        assertEquals(1, settings.current().searchHistory.size)
        assertTrue(settings.current().searchHistory.single().contains("lofi beats"))

        settings.replace(settings.current().copy(incognito = true))
        assertEquals(
            SearchSubmitOutcome.SEARCH,
            home.submitSearch(SearchSource.YOUTUBE, "secret query", DownloadOptions()),
        )
        assertEquals(1, settings.current().searchHistory.size)
        assertFalse(
            settings.current().searchHistory.any { it.contains("secret query") },
        )

        home.removeSearchHistory(
            com.wyzro.cassandra.feature.home.SearchHistoryEntry(
                SearchSource.SOUNDCLOUD,
                "lofi beats",
            ),
        )
        assertTrue(settings.current().searchHistory.isEmpty())
    }

    private fun homeController(
        engine: EngineGateway,
        settings: EfficiencySettingsRepository = EfficiencySettingsRepository(),
    ): HomeController {
        val templates = EfficiencyTemplateRepository()
        val observed = EfficiencyObservedRepository()
        val messages = EfficiencyMessageSink()
        val downloads = EfficiencyDownloadGateway()
        val settingsController = SettingsController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            templatesRepository = templates,
            observedSourcesRepository = observed,
            tasks = EfficiencyTaskRepository(),
            engine = engine,
            downloads = downloads,
            backupManager = BackupManager(settings, templates, observed, Json),
            backupFiles = EfficiencyBackupFileStore(),
            temporaryFiles = EfficiencyTemporaryFileCleaner(),
            appUpdates = EfficiencyAppUpdateGateway(),
            platform = EfficiencyPlatformActions(),
            messages = messages,
        )
        return HomeController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            settingsController = settingsController,
            engine = engine,
            cookies = EfficiencyCookieRepository(),
            downloads = downloads,
            platform = EfficiencyPlatformActions(),
            messages = messages,
        )
    }
}

private class CountingEngine : EngineGateway {
    val gate = CompletableDeferred<Unit>()
    var probeCalls = 0
    val flatFlags = mutableListOf<Boolean>()
    override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.READY)
    override fun version(): String = "2026.01.01"
    override fun isStale(version: String): Boolean = false
    override suspend fun initialize() = Unit
    override suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File?,
        processId: String,
        potProvider: PotProviderInjection?,
    ): MediaMetadata {
        probeCalls += 1
        flatFlags += flatPlaylist
        gate.await()
        return MediaMetadata(id = "abc", title = "Title", webpageUrl = url)
    }
    override fun cancel(processId: String): Boolean = true
    override suspend fun update(channel: UpdateChannel): String = "updated"
    override suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult =
        EngineFreshnessResult(EngineFreshnessStatus.CURRENT, version(), version(), "")
}

private class EfficiencySettingsRepository : SettingsRepository {
    private val state = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.value
    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.value = transform(state.value)
    }
    override suspend fun replace(settings: AppSettings) {
        state.value = settings
    }
}

private class EfficiencyTemplateRepository : TemplateRepository {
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

private class EfficiencyObservedRepository : ObservedSourceRepository {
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

private class EfficiencyTaskRepository : TaskRepository {
    override fun queueSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun historySummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun recentSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun activeQueueSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun taskListCounts(): Flow<TaskListCounts> = flowOf(TaskListCounts())
    override fun storageProjection(): Flow<StorageProjection> =
        flowOf(StorageProjection())
    override fun activeCount(): Flow<Int> = flowOf(0)
    override fun observeTask(taskId: String): Flow<TaskDetailUi?> = flowOf(null)
    override fun observeLogs(taskId: String): Flow<List<TaskLogUi>> = flowOf(emptyList())
    override suspend fun protectedTaskIds(): Set<String> = emptySet()
    override suspend fun provenanceJson(taskId: String): String = "{}"
    override suspend fun clearHistory() = Unit
    override suspend fun clearLogs() = Unit
    override suspend fun clearTaskLogs(taskId: String) = Unit
    override suspend fun clearDownloadArchive() = Unit
}

private class EfficiencyCookieRepository : CookieRepository {
    override fun observeProfiles(): Flow<List<CookieProfileUi>> = flowOf(emptyList())
    override suspend fun profile(profileId: String): CookieProfileUi? = null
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

private class EfficiencyDownloadGateway : DownloadGateway {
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

private class EfficiencyPlatformActions : PlatformActions {
    override fun string(resId: Int, vararg args: Any): String = "string-$resId"
    override fun isMeteredNetwork(): Boolean = false
    override fun scheduleDownload(
        scheduledAtMillis: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
    ) = Unit
    override fun schedulePeriodic() = Unit
    override fun checkObservedSourcesNow() = Unit
}

private class EfficiencyMessageSink : MessageSink {
    override fun show(message: String) = Unit
    override fun showRes(resId: Int, vararg args: Any) = Unit
}

private class EfficiencyBackupFileStore : BackupFileStore {
    override suspend fun write(uri: String, text: String) = Unit
    override suspend fun read(uri: String): String = ""
}

private class EfficiencyTemporaryFileCleaner : TemporaryFileCleaner {
    override suspend fun clear(protectedTaskIds: Set<String>) = Unit
}

private class EfficiencyAppUpdateGateway : AppUpdateGateway {
    override suspend fun check(
        currentVersion: String,
        channel: com.wyzro.cassandra.core.model.AppUpdateChannel,
    ): UpdateInfo? = null
    override suspend fun download(
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File = File.createTempFile("update", ".apk")
}
