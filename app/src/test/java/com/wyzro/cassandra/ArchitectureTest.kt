package com.wyzro.cassandra

import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CassandraBackup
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
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.FormatOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.withFormat
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.feature.cookies.CookieCapture
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.withQueue
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.settings.SettingsController
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ArchitectureTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private lateinit var secretVault: SecretVault
    private var previousProtector: SecretProtector? = null

    @Before
    fun installTestCipher() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        secretVault = SecretVault(AesGcmSecretCipher { key })
        previousProtector = SecretProtection.protector
        SecretProtection.protector = secretVault
    }

    @After
    fun restoreCipher() {
        SecretProtection.protector = previousProtector
    }

    @Test
    fun featureCodeDependsOnDomainInterfacesOnly() {
        val roots = listOf(
            File("src/main/java/com/wyzro/cassandra/feature"),
            File("app/src/main/java/com/wyzro/cassandra/feature"),
        )
        val featureRoot = roots.firstOrNull { it.isDirectory }
            ?: error("Feature source directory not found from ${File(".").absolutePath}")
        val forbidden = listOf(
            "import com.wyzro.cassandra.core.engine.",
            "import com.wyzro.cassandra.core.data.",
            "import com.wyzro.cassandra.core.security.",
            "import com.wyzro.cassandra.core.update.",
            "import com.wyzro.cassandra.core.storage.",
        )
        val violations = featureRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (forbidden.any { line.startsWith(it) }) {
                        "${file.path}:${index + 1}: $line"
                    } else {
                        null
                    }
                }
            }
            .toList()
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun oldFlatOptionsJsonDecodesAndNewWritesStayFlat() {
        val legacy = """
            {"mode":"AUDIO","preset":"P720","audioFormat":"flac",
             "proxy":"socks5://user:proxy-secret@proxy.example.test:1080",
             "customArguments":"--write-description","writeSubtitles":true,
             "playlistItems":"1-3","retries":4,"futureField":123}
        """.trimIndent()
        val decoded = json.decodeFromString<DownloadOptions>(legacy)
        assertEquals(DownloadMode.AUDIO, decoded.mode)
        assertEquals(QualityPreset.P720, decoded.preset)
        assertEquals("flac", decoded.format.audioFormat)
        assertEquals("socks5://user:proxy-secret@proxy.example.test:1080", decoded.network.proxy)
        assertEquals("--write-description", decoded.custom.customArguments)
        assertTrue(decoded.subtitles.writeSubtitles)
        assertEquals("1-3", decoded.playlist.playlistItems)
        assertEquals(4, decoded.retry.retries)

        val encoded = json.encodeToString(decoded)
        assertTrue(encoded.contains("\"mode\":\"AUDIO\""))
        assertTrue(encoded.contains("\"proxy\":"))
        assertFalse(encoded.contains("\"format\":{"))
        assertFalse(encoded.contains("\"network\":{"))
        assertFalse("secret must stay encrypted", encoded.contains("proxy-secret"))
        assertEquals(decoded, json.decodeFromString<DownloadOptions>(encoded))
    }

    @Test
    fun nestedOptionsJsonDecodes() {
        val nested = """
            {"format":{"mode":"AUDIO","preset":"P480"},
             "network":{"concurrentFragments":8},
             "subtitles":{"writeSubtitles":true}}
        """.trimIndent()
        val decoded = json.decodeFromString<DownloadOptions>(nested)
        assertEquals(DownloadMode.AUDIO, decoded.mode)
        assertEquals(QualityPreset.P480, decoded.preset)
        assertEquals(8, decoded.concurrentFragments)
        assertTrue(decoded.writeSubtitles)
    }

    @Test
    fun groupedAndFlatAccessorsAgree() {
        val grouped = DownloadOptions(
            format = FormatOptions(mode = DownloadMode.AUDIO, preset = QualityPreset.P720),
            subtitles = com.wyzro.cassandra.core.model.SubtitleOptions(writeSubtitles = true),
            metadata = com.wyzro.cassandra.core.model.MetadataOptions(),
            sponsorBlock = com.wyzro.cassandra.core.model.SponsorBlockOptions(),
            file = com.wyzro.cassandra.core.model.FileOptions(),
            auth = com.wyzro.cassandra.core.model.AuthOptions(),
            network = com.wyzro.cassandra.core.model.NetworkOptions(),
            playlist = com.wyzro.cassandra.core.model.PlaylistOptions(),
            retry = com.wyzro.cassandra.core.model.RetryOptions(),
            custom = com.wyzro.cassandra.core.model.CustomOptions(),
        )
        val flat = DownloadOptions(
            mode = DownloadMode.AUDIO,
            preset = QualityPreset.P720,
            writeSubtitles = true,
        )
        assertEquals(flat, grouped)
        assertEquals(QualityPreset.P480, flat.withFormat { it.copy(preset = QualityPreset.P480) }.preset)
        assertEquals(QualityPreset.P360, flat.copy(preset = QualityPreset.P360).format.preset)
        assertEquals(
            DownloadMode.VIDEO,
            flat.copy(format = flat.format.copy(mode = DownloadMode.VIDEO)).mode,
        )
    }

    @Test
    fun oldFlatSettingsJsonDecodesAndNewWritesStayFlat() {
        val legacy = """
            {"destinationUri":"content://downloads","maxConcurrentDownloads":5,
             "themeMode":"DARK","incognito":true,
             "defaultOptions":{"mode":"AUDIO","preset":"P720"}}
        """.trimIndent()
        val decoded = json.decodeFromString<AppSettings>(legacy)
        assertEquals("content://downloads", decoded.destination.destinationUri)
        assertEquals(5, decoded.queue.maxConcurrentDownloads)
        assertEquals(ThemeMode.DARK, decoded.appearance.themeMode)
        assertTrue(decoded.privacy.incognito)
        assertEquals(DownloadMode.AUDIO, decoded.defaultOptions.mode)

        val encoded = json.encodeToString(decoded)
        assertTrue(encoded.contains("\"destinationUri\":\"content://downloads\""))
        assertTrue(encoded.contains("\"maxConcurrentDownloads\":5"))
        assertFalse(encoded.contains("\"destination\":{"))
        assertFalse(encoded.contains("\"queue\":{"))
        assertEquals(decoded, json.decodeFromString<AppSettings>(encoded))

        val nested = json.decodeFromString<AppSettings>(
            """{"queue":{"maxConcurrentDownloads":7},"appearance":{"themeMode":"LIGHT"}}""",
        )
        assertEquals(7, nested.maxConcurrentDownloads)
        assertEquals(ThemeMode.LIGHT, nested.themeMode)
        assertEquals(9, nested.withQueue { it.copy(maxConcurrentDownloads = 9) }.maxConcurrentDownloads)
        assertEquals(3, nested.copy(maxConcurrentDownloads = 3).queue.maxConcurrentDownloads)
    }

    @Test
    fun backupOldFlatImportsAndExportRedactsSecrets() = runBlocking {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val observed = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, observed, json)
        val legacyBackup = """
            {"schemaVersion":1,"exportedAtMillis":1,
             "settings":{"destinationUri":"content://x","maxConcurrentDownloads":4,
               "defaultOptions":{"mode":"AUDIO","proxy":"socks5://u:backup-secret@h:1080"}},
             "templates":[{"name":"T","arguments":"--write-description",
               "optionsJson":"{\"mode\":\"AUDIO\",\"customArguments\":\"--write-description\"}"}],
             "observedSources":[{"label":"S","url":"https://example.com/feed",
               "optionsJson":"{\"mode\":\"VIDEO\"}","destinationUri":"",
               "enabled":true,"intervalMinutes":60,"wifiOnly":true,"chargingOnly":false}]}
        """.trimIndent()
        val result = manager.import(legacyBackup, "Template", "Source")
        assertTrue(result.skipped.isEmpty())
        assertTrue(result.migratedSecrets)
        assertEquals(4, settings.current().maxConcurrentDownloads)
        assertEquals(DownloadMode.AUDIO, settings.current().defaultOptions.mode)
        assertEquals(1, templates.saved.size)
        assertEquals("--write-description", templates.saved.single().arguments)
        assertEquals(DownloadMode.AUDIO, templates.saved.single().options?.mode)
        assertEquals(1, observed.saved.size)

        val exported = manager.export()
        assertFalse(exported.contains("backup-secret"))
        assertFalse(exported.contains("--write-description"))
        val decoded = json.decodeFromString<CassandraBackup>(exported)
        assertEquals("", decoded.templates.single().arguments)
        assertEquals("", decoded.settings.defaultOptions.proxy)
        assertEquals(DownloadMode.AUDIO, decoded.settings.defaultOptions.mode)
    }

    @Test
    fun homeEnqueueRunsAgainstFakes() = runBlocking {
        val settings = FakeSettingsRepository()
        val downloads = FakeDownloadGateway()
        val messages = FakeMessageSink()
        val settingsController = settingsController(settings, messages)
        val home = HomeController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            settingsController = settingsController,
            engine = FakeDomainEngineGateway(),
            cookies = FakeCookieRepository(),
            downloads = downloads,
            platform = FakePlatformActions(),
            messages = messages,
        )
        val event = home.enqueueUrlsNow("https://www.youtube.com/watch?v=abc")
        assertEquals(1, event?.count)
        assertEquals(1, downloads.enqueued.size)
        assertEquals("https://www.youtube.com/watch?v=abc", downloads.enqueued.single().url)
        assertTrue(downloads.started)
    }

    @Test
    fun settingsUpdateAndAppUpdateRunAgainstFakes() {
        val settings = FakeSettingsRepository()
        val messages = FakeMessageSink()
        val controller = settingsController(settings, messages)

        controller.updateSettings {
            it.copy(defaultOptions = it.defaultOptions.copy(customArguments = "-o/tmp/x"))
        }
        assertEquals("", settings.value.defaultOptions.customArguments)
        assertTrue(messages.shown.isNotEmpty())

        controller.checkForAppUpdate("1.0.0")
        assertEquals("available", controller.appUpdateState.value.phase)
        assertEquals("2.0.0", controller.appUpdateState.value.info?.version)

        var installReady: File? = null
        controller.downloadAppUpdate(
            canInstall = true,
            onInstallReady = { installReady = it },
            onInstallPermissionNeeded = {},
        )
        assertEquals("ready", controller.appUpdateState.value.phase)
        assertTrue(installReady?.isFile == true)
    }

    @Test
    fun cookieCaptureParsesSetCookie() {
        val record = CookieCapture.parseSetCookie(
            "SID=abc123; Domain=.youtube.com; Path=/; Secure; HttpOnly; Max-Age=3600",
            "https://www.youtube.com/",
        )
        assertEquals("SID", record?.name)
        assertEquals("abc123", record?.value)
        assertEquals(".youtube.com", record?.domain)
        assertTrue(record?.secure == true)
        assertTrue(record?.httpOnly == true)
        assertTrue((record?.expiresAtSeconds ?: 0) > System.currentTimeMillis() / 1000)
        assertEquals(null, CookieCapture.parseSetCookie("not-a-cookie", "https://example.com/"))
    }

    private fun settingsController(
        settings: FakeSettingsRepository,
        messages: FakeMessageSink,
    ): SettingsController {
        val templates = FakeTemplateRepository()
        val observed = FakeObservedSourceRepository()
        return SettingsController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            templatesRepository = templates,
            observedSourcesRepository = observed,
            tasks = FakeTaskRepository(),
            engine = FakeDomainEngineGateway(),
            downloads = FakeDownloadGateway(),
            backupManager = BackupManager(settings, templates, observed, json),
            backupFiles = FakeBackupFileStore(),
            temporaryFiles = FakeTemporaryFileCleaner(),
            appUpdates = FakeAppUpdateGateway(),
            platform = FakePlatformActions(),
            messages = messages,
        )
    }
}

private class FakeSettingsRepository : SettingsRepository {
    var value = AppSettings()
    override val settings: Flow<AppSettings> get() = flowOf(value)
    override suspend fun current(): AppSettings = value
    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        value = transform(value)
    }
    override suspend fun replace(settings: AppSettings) {
        value = settings
    }
}

private class FakeTemplateRepository : TemplateRepository {
    val saved = mutableListOf<TemplateUi>()
    override fun observeAll(): Flow<List<TemplateUi>> = flowOf(saved)
    override suspend fun getAll(): List<TemplateUi> = saved
    override suspend fun save(
        id: String?,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ) {
        saved += TemplateUi(id ?: "t${saved.size}", name, arguments, options, 1, 1)
    }
    override suspend fun delete(id: String) {
        saved.removeAll { it.id == id }
    }
}

private class FakeObservedSourceRepository : ObservedSourceRepository {
    val saved = mutableListOf<ObservedSourceUi>()
    override fun observeAll(): Flow<List<ObservedSourceUi>> = flowOf(saved)
    override suspend fun getAll(): List<ObservedSourceUi> = saved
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
    ) {
        saved += ObservedSourceUi(
            id = id ?: "s${saved.size}",
            label = label,
            url = url,
            options = options,
            destinationUri = destinationUri,
            enabled = enabled,
            intervalMinutes = intervalMinutes,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
    }
    override suspend fun delete(id: String) {
        saved.removeAll { it.id == id }
    }
}

private class FakeTaskRepository : TaskRepository {
    override fun queueSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun historySummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun recentSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
    override fun storageSummaries(): Flow<List<TaskSummary>> = flowOf(emptyList())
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

private class FakeCookieRepository : CookieRepository {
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

private class FakeDomainEngineGateway : EngineGateway {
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
    ): MediaMetadata = MediaMetadata(id = "id", title = "Title", webpageUrl = url)
    override fun cancel(processId: String): Boolean = true
    override suspend fun update(channel: UpdateChannel): String = "updated"
    override suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult =
        EngineFreshnessResult(EngineFreshnessStatus.CURRENT, version(), version(), "")
}

private class FakeDownloadGateway : DownloadGateway {
    val enqueued = mutableListOf<DownloadSpec>()
    var started = false
    override suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
    ): List<String> {
        enqueued += specs
        return specs.indices.map { "task-$it" }
    }
    override fun startService() {
        started = true
    }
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

private class FakeMessageSink : MessageSink {
    val shown = mutableListOf<String>()
    override fun show(message: String) {
        shown += message
    }
    override fun showRes(resId: Int, vararg args: Any) {
        shown += "res-$resId"
    }
}

private class FakeBackupFileStore : BackupFileStore {
    var stored = ""
    override suspend fun write(uri: String, text: String) {
        stored = text
    }
    override suspend fun read(uri: String): String = stored
}

private class FakeTemporaryFileCleaner : TemporaryFileCleaner {
    override suspend fun clear(protectedTaskIds: Set<String>) = Unit
}

private class FakeAppUpdateGateway : AppUpdateGateway {
    override suspend fun check(
        currentVersion: String,
        channel: com.wyzro.cassandra.core.model.AppUpdateChannel,
    ): UpdateInfo =
        UpdateInfo(
            version = "2.0.0",
            notes = "notes",
            apkUrl = "https://example.com/app.apk",
            apkName = "app.apk",
        )

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File {
        onProgress(0.5f)
        return File.createTempFile("update", ".apk").apply { writeText("apk") }
    }
}
