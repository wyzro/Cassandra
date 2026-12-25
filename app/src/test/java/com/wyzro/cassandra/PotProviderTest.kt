package com.wyzro.cassandra

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.containsSecrets
import com.wyzro.cassandra.core.domain.redactedForExport
import com.wyzro.cassandra.core.engine.CommandBuilder
import com.wyzro.cassandra.core.engine.CommandContext
import com.wyzro.cassandra.core.engine.DownloadRetryPolicy
import com.wyzro.cassandra.core.engine.PotPluginInstaller
import com.wyzro.cassandra.core.engine.PotProviderInjection
import com.wyzro.cassandra.core.engine.PotProviderPolicy
import com.wyzro.cassandra.core.engine.PotProviderUrl
import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.ONBOARDING_CURRENT_VERSION
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PotProviderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun enabledSettings(
        baseUrl: String = "http://127.0.0.1:4416",
    ) = AppSettings(potProviderEnabled = true, potProviderBaseUrl = baseUrl)

    private fun resolve(
        settings: AppSettings = enabledSettings(),
        url: String = "https://www.youtube.com/watch?v=abc",
        extractor: String = "youtube",
        options: DownloadOptions = DownloadOptions(),
        incognito: Boolean = false,
        engineVersion: String = "2025.11.12",
    ) = PotProviderPolicy.resolveBaseUrl(
        settings, url, extractor, options, incognito, engineVersion,
    )

    @Test
    fun providerUrlValidationMirrorsPluginRules() {
        val valid = mapOf(
            "http://127.0.0.1:4416" to "http://127.0.0.1:4416",
            "http://localhost:4416/" to "http://localhost:4416",
            "http://[::1]:4416" to "http://[::1]:4416",
            "https://pot.example.com/base/" to "https://pot.example.com/base",
            "https://192.168.1.10:8443" to "https://192.168.1.10:8443",
        )
        valid.forEach { (input, expected) ->
            assertEquals(input, expected, PotProviderUrl.normalize(input))
        }
        listOf(
            "http://192.168.1.10:4416",
            "http://example.com",
            "https://user:pass@example.com",
            "https://example.com/?token=1",
            "https://example.com/#fragment",
            "https://169.254.169.254",
            "https://metadata.google.internal",
            "https://[fe80::1]",
            "https://0.0.0.0",
            "https://0177.0.0.1",
            "http://2130706433",
            "https://example.com/a,b",
            "https://example.com/a=b",
            "https://example.com:99999",
            "ftp://example.com",
            "",
        ).forEach { input ->
            assertNull(input, PotProviderUrl.normalize(input))
        }
    }

    @Test
    fun providerInjectionPolicySkipsUnsafeOrRedundantCases() {
        assertEquals("http://127.0.0.1:4416", resolve())
        assertNull(resolve(settings = AppSettings()))
        assertNull(resolve(url = "https://vimeo.com/123", extractor = "vimeo"))
        assertNull(resolve(incognito = true))
        assertNull(resolve(engineVersion = "2025.05.21"))
        assertNotNull(resolve(engineVersion = "2025.05.22"))
        assertNull(resolve(engineVersion = ""))
        assertNull(resolve(options = DownloadOptions(poToken = "mweb.gvs+abcdefgh")))
        assertNull(
            resolve(
                options = DownloadOptions(
                    extractorArguments = "youtube:po_token=mweb.gvs+abcdefgh",
                ),
            ),
        )
        assertNull(
            resolve(
                options = DownloadOptions(
                    extractorArguments = "youtube:fetch_pot=never",
                ),
            ),
        )
        assertNull(
            resolve(
                options = DownloadOptions(
                    customArguments = "--extractor-args youtube:fetch_pot=always",
                ),
            ),
        )
        assertNull(resolve(options = DownloadOptions(proxy = "socks5://127.0.0.1:1080")))
        assertNull(
            resolve(options = DownloadOptions(customArguments = "--proxy socks5://127.0.0.1:1080")),
        )
        assertNull(resolve(settings = enabledSettings("http://example.com")))
        // Search probes and short links count as YouTube.
        assertNotNull(resolve(url = "ytsearch5:cats", extractor = ""))
        assertNotNull(resolve(url = "https://youtu.be/abc", extractor = ""))
    }

    @Test
    fun commandBuilderInjectsOnlyBundledPlugin() {
        val injection = PotProviderInjection(
            pluginDir = File("/tmp/cassandra/pot-plugins-test"),
            baseUrl = "http://127.0.0.1:4416",
        )
        val arguments = CommandBuilder.downloadArguments(
            DownloadSpec(url = "https://www.youtube.com/watch?v=abc"),
            CommandContext(
                outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s",
                potProvider = injection,
            ),
        )
        val noPluginDirs = arguments.indexOf("--no-plugin-dirs")
        val pluginDirs = arguments.indexOf("--plugin-dirs")
        assertTrue(noPluginDirs >= 0)
        assertTrue(pluginDirs > noPluginDirs)
        assertEquals("/tmp/cassandra/pot-plugins-test", arguments[pluginDirs + 1])
        assertTrue(
            arguments.contains(
                "youtubepot-cassandrahttp:base_url=http://127.0.0.1:4416",
            ),
        )
        // Without an injection no plugin arguments appear at all.
        val plain = CommandBuilder.downloadArguments(
            DownloadSpec(url = "https://www.youtube.com/watch?v=abc"),
            CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
        )
        assertFalse(plain.contains("--plugin-dirs"))
        assertFalse(plain.any { it.contains("youtubepot-") })
        // The provider address is redacted from log text.
        val redacted = Redaction.redact(arguments.joinToString(" "))
        assertFalse(redacted.contains("127.0.0.1:4416"))
    }

    @Test
    fun manualPoTokenFormatValidationAndNormalization() {
        assertEquals(
            "mweb.gvs+abcdefgh",
            Arguments.normalizePoToken("mweb.gvs+abcdefgh"),
        )
        assertEquals(
            "web.gvs+abcdefgh,mweb.player+ijklmnop",
            Arguments.normalizePoToken("WEB.GVS+abcdefgh,mweb.player+ijklmnop"),
        )
        // Legacy bare tokens normalize to the mweb GVS scope.
        assertEquals(
            "mweb.gvs+abcDEF123-_+/=",
            Arguments.normalizePoToken("abcDEF123-_+/="),
        )
        listOf(
            "foo.gvs+abcdefgh",
            "mweb.unknown+abcdefgh",
            "mweb.gvs+short",
            "mweb.gvs+abcdefgh,mweb.gvs+ijklmnop",
            "mweb.gvs+abcdefgh,rawtoken123",
            "token with spaces",
            "mweb.gvs+" + "a".repeat(5_000),
        ).forEach { value ->
            assertNull(value, Arguments.normalizePoToken(value))
            assertNotNull(value, Arguments.validatePoToken(value))
        }
        // Manual token plus extractor-level PO configuration conflicts.
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(
                    poToken = "mweb.gvs+abcdefgh",
                    extractorArguments = "youtube:fetch_pot=never",
                ),
            ),
        )
        assertNull(
            Arguments.validateOptions(
                DownloadOptions(poToken = "mweb.gvs+abcdefgh"),
            ),
        )
        // The command carries the normalized form.
        val arguments = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://www.youtube.com/watch?v=abc",
                options = DownloadOptions(poToken = "abcDEF123-_+/="),
            ),
            CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
        )
        assertTrue(arguments.contains("youtube:po_token=mweb.gvs+abcDEF123-_+/="))
    }

    @Test
    fun failSoftRetryRunsOnceBeforeMediaBytes() {
        fun decide(
            used: Boolean = true,
            retried: Boolean = false,
            media: Boolean = false,
            stop: Boolean = false,
            kind: ErrorKind = ErrorKind.PO_TOKEN_REQUIRED,
            output: String = "",
        ) = DownloadRetryPolicy.shouldRetryWithoutPotProvider(
            used, retried, media, stop,
            ClassifiedError(kind = kind, message = "m"), output,
        )
        assertTrue(decide())
        assertTrue(decide(kind = ErrorKind.FORBIDDEN))
        assertTrue(
            decide(
                kind = ErrorKind.UNKNOWN,
                output = "ERROR: [youtube] cassandra-http provider failed",
            ),
        )
        assertFalse(decide(kind = ErrorKind.NETWORK))
        assertFalse(decide(used = false))
        assertFalse(decide(retried = true))
        assertFalse(decide(media = true))
        assertFalse(decide(stop = true))
    }

    @Test
    fun settingsRoundTripKeepsProviderAndOnboardingFields() {
        val settings = enabledSettings().copy(onboardingVersion = 1)
        val decoded = json.decodeFromString<AppSettings>(json.encodeToString(settings))
        assertEquals(settings, decoded)
        assertTrue(decoded.potProviderEnabled)
        assertEquals(1, decoded.onboardingVersion)
        // Flat copy/accessors stay in sync with the grouped form.
        val copied = settings.copy(potProviderEnabled = false, onboardingVersion = 0)
        assertFalse(copied.engine.potProviderEnabled)
        assertEquals(0, copied.general.onboardingVersion)
    }

    @Test
    fun backupExcludesProviderAndImportForcesItOff() = runBlocking {
        val settingsRepository = FakeSettingsRepository(enabledSettings())
        val manager = BackupManager(
            settingsRepository,
            FakeTemplateRepository(),
            FakeObservedSourceRepository(),
            json,
        )
        val exported = manager.export()
        assertFalse(exported.contains("127.0.0.1"))
        val decoded = json.decodeFromString<CassandraBackup>(exported)
        assertFalse(decoded.settings.potProviderEnabled)
        assertEquals("", decoded.settings.potProviderBaseUrl)

        // A hand-crafted backup cannot enable the provider or replay
        // onboarding.
        val crafted = CassandraBackup(
            exportedAtMillis = 1,
            settings = enabledSettings().copy(onboardingVersion = 0),
        )
        assertTrue(crafted.containsSecrets(json))
        assertFalse(crafted.redactedForExport(json).settings.potProviderEnabled)
        manager.import(json.encodeToString(crafted), "Template", "Source")
        val restored = settingsRepository.current()
        assertFalse(restored.potProviderEnabled)
        assertEquals("", restored.potProviderBaseUrl)
        assertEquals(ONBOARDING_CURRENT_VERSION, restored.onboardingVersion)
    }

    @Test
    fun existingSettingsSkipOnboardingFreshInstallDoesNot() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = {
                File(tempFolder.root, "settings-${System.nanoTime()}.preferences_pb")
            },
        )
        val store = SettingsStore(dataStore, json)
        // Fresh install: no payload, onboarding still due.
        assertEquals(0, store.current().onboardingVersion)
        // Payload written before onboarding existed: existing user.
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit { it[key] = """{"maxConcurrentDownloads":4}""" }
        val migrated = store.current()
        assertEquals(4, migrated.maxConcurrentDownloads)
        assertEquals(ONBOARDING_CURRENT_VERSION, migrated.onboardingVersion)
        assertTrue(migrated.firstRunComplete)
        // A payload from this build with onboarding unfinished keeps
        // showing it, even after other settings were written.
        store.update { it.copy(onboardingVersion = 0, firstRunComplete = false) }
        assertEquals(0, store.current().onboardingVersion)
    }

    @Test
    fun pluginAssetHashConstantIsPinned() {
        // The installer refuses to write bytes that do not match this
        // digest; guard the constant's shape so a careless edit fails
        // here instead of silently disabling the provider.
        assertTrue(PotPluginInstaller.EXPECTED_SHA256.matches(Regex("[0-9a-f]{64}")))
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PotPluginInstaller.sha256(ByteArray(0)),
        )
    }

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

    private class FakeTemplateRepository : TemplateRepository {
        override fun observeAll(): Flow<List<TemplateUi>> =
            flowOf(emptyList())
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
        override fun observeAll(): Flow<List<ObservedSourceUi>> =
            flowOf(emptyList())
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
}
