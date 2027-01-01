package com.wyzro.cassandra

import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.FormatOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.withFormat
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.withQueue
import com.wyzro.cassandra.fakes.FakeAppUpdateGateway
import com.wyzro.cassandra.fakes.FakeBackupFileStore
import com.wyzro.cassandra.fakes.FakeCookieRepository
import com.wyzro.cassandra.fakes.FakeDownloadGateway
import com.wyzro.cassandra.fakes.FakeEngineGateway
import com.wyzro.cassandra.fakes.FakeMessageSink
import com.wyzro.cassandra.fakes.FakeObservedSourceRepository
import com.wyzro.cassandra.fakes.FakePlatformActions
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.fakes.FakeTaskRepository
import com.wyzro.cassandra.fakes.FakeTemplateRepository
import com.wyzro.cassandra.fakes.FakeTemporaryFileCleaner
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import com.wyzro.cassandra.feature.cookies.CookieCapture
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.settings.SettingsController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchitectureTest {
    private val secretVault = testSecretVault()
    private val json = testJson(secretVault)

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
    fun coreModuleDependenciesFlowOneWay() {
        val root = listOf(File("."), File(".."))
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("Repository root not found from ${File(".").absolutePath}")
        val settings = File(root, "settings.gradle.kts").readText()
        listOf(":core:model", ":core:domain", ":core:data", ":core:security", ":core:engine")
            .forEach { module ->
                assertTrue(module, settings.contains("include(\"$module\")"))
            }
        fun dependencies(module: String): Set<String> {
            val buildFile = File(root, "core/$module/build.gradle.kts")
            assertTrue(buildFile.path, buildFile.isFile)
            return Regex("""project\(":core:(\w+)"\)""")
                .findAll(buildFile.readText())
                .map { it.groupValues[1] }
                .toSet()
        }
        assertEquals(setOf("model"), dependencies("domain"))
        assertEquals(setOf("model", "domain"), dependencies("data"))
        assertEquals(setOf("model", "data", "domain"), dependencies("security"))
        assertEquals(
            setOf("model", "domain", "data", "security"),
            dependencies("engine"),
        )
        // Extracted sources live in their modules, not back in the app.
        listOf("domain", "data", "security", "engine").forEach { module ->
            val sources = File(
                root,
                "core/$module/src/main/java/com/wyzro/cassandra/core/$module",
            )
            assertTrue(sources.path, sources.isDirectory)
            assertTrue(
                sources.path,
                sources.walkTopDown().any { it.isFile && it.extension == "kt" },
            )
        }
        val appCore = File(root, "app/src/main/java/com/wyzro/cassandra/core")
        listOf("domain", "engine", "security", "settings", "storage", "util")
            .forEach { area ->
                assertFalse(area, File(appCore, area).exists())
            }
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

        val customTheme = json.decodeFromString<AppSettings>(
            """{"dynamicColor":true,"customThemeEnabled":true,
                "customPrimaryArgb":4281558681,"customRadiusDp":24}""",
        )
        assertFalse(customTheme.appearance.dynamicColor)
        assertEquals(0xFF336699L, customTheme.appearance.seedColorArgb)
        assertFalse(
            json.encodeToString(customTheme).contains("customThemeEnabled"),
        )
    }

    @Test
    fun backupOldFlatImportsAndExportRedactsSecrets() = runTest {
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
        // Secret options from a backup file are stripped on import,
        // matching export redaction; the import is still reported.
        assertEquals("", settings.current().defaultOptions.proxy)
        assertEquals(1, templates.saved.size)
        assertEquals("", templates.saved.single().arguments)
        assertEquals(DownloadMode.AUDIO, templates.saved.single().options?.mode)
        assertEquals("", templates.saved.single().options?.customArguments)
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
    fun homeEnqueueRunsAgainstFakes() = runTest {
        val settings = FakeSettingsRepository()
        val downloads = FakeDownloadGateway()
        val messages = FakeMessageSink()
        val settingsController = settingsController(settings, messages)
        val home = HomeController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            settingsController = settingsController,
            engine = FakeEngineGateway(updateResult = "updated"),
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
            canInstall = { true },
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
            nowSeconds = 1_000,
        )
        assertEquals("SID", record?.name)
        assertEquals("abc123", record?.value)
        assertEquals(".youtube.com", record?.domain)
        assertTrue(record?.secure == true)
        assertTrue(record?.httpOnly == true)
        assertEquals(4_600L, record?.expiresAtSeconds)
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
            engine = FakeEngineGateway(updateResult = "updated"),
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
