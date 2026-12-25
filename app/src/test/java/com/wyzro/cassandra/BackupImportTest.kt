package com.wyzro.cassandra

import com.wyzro.cassandra.core.domain.BackupLimits
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.BackupObservedSource
import com.wyzro.cassandra.core.domain.BackupTemplate
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.core.security.PrivacyMigration
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.security.shouldRunPrivacyMigration
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.update.DownloadProgressState
import com.wyzro.cassandra.core.update.DownloadProgressTracker
import com.wyzro.cassandra.core.update.UpdateLogic
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class BackupImportTest {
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

    private fun backupText(
        settings: AppSettings = AppSettings(maxConcurrentDownloads = 3),
        templates: List<BackupTemplate> = listOf(
            BackupTemplate(
                name = "Audio",
                arguments = "",
                optionsJson = json.encodeToString(DownloadOptions()),
            ),
        ),
        sources: List<BackupObservedSource> = listOf(
            BackupObservedSource(
                label = "Channel",
                url = "https://example.com/channel",
                optionsJson = json.encodeToString(DownloadOptions()),
            ),
        ),
    ): String = json.encodeToString(
        CassandraBackup(
            exportedAtMillis = 1,
            settings = settings,
            templates = templates,
            observedSources = sources,
        ),
    )

    @Test
    fun oversizedBackupIsRejectedBeforeAnythingIsWritten() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        val manager = BackupManager(settings, templates, sources, json)
        val oversized = backupText() + " ".repeat(BackupLimits.MAX_BYTES)
        try {
            manager.import(oversized, "Template", "Source")
            fail("Expected the oversized backup to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backup file is too large.", expected.message)
        }
        assertEquals(0, settings.replacements)
        assertTrue(templates.items.isEmpty())
        assertTrue(sources.items.isEmpty())
    }

    @Test
    fun tooManyItemsAreRejectedBeforeAnythingIsWritten() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        val manager = BackupManager(settings, templates, sources, json)
        val manyTemplates = List(BackupLimits.MAX_TEMPLATES + 1) { index ->
            BackupTemplate(name = "T$index", arguments = "")
        }
        try {
            manager.import(backupText(templates = manyTemplates), "Template", "Source")
            fail("Expected the backup to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backup has too many templates.", expected.message)
        }
        assertEquals(0, settings.replacements)
        assertTrue(templates.items.isEmpty())
        assertTrue(sources.items.isEmpty())
    }

    @Test
    fun oversizedSettingsFieldRejectsTheWholeBackup() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText(
            settings = AppSettings(
                destinationUri = "content://" + "x".repeat(BackupLimits.MAX_URI_LENGTH),
            ),
        )
        try {
            manager.import(text, "Template", "Source")
            fail("Expected the backup to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backup settings are too large.", expected.message)
        }
        assertEquals(0, settings.replacements)
        assertTrue(templates.items.isEmpty())
        assertTrue(sources.items.isEmpty())
    }

    @Test
    fun invalidItemsAreSkippedAndValidItemsStillImport() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText(
            templates = listOf(
                BackupTemplate(name = "Good", arguments = ""),
                BackupTemplate(name = "Broken", arguments = "", optionsJson = "{"),
                BackupTemplate(
                    name = "x".repeat(BackupLimits.MAX_NAME_LENGTH + 1),
                    arguments = "",
                ),
            ),
            sources = listOf(
                BackupObservedSource(
                    label = "Good",
                    url = "https://example.com/channel",
                    optionsJson = json.encodeToString(DownloadOptions()),
                    intervalMinutes = 1,
                ),
                BackupObservedSource(
                    label = "NoUrl",
                    url = "",
                    optionsJson = json.encodeToString(DownloadOptions()),
                ),
            ),
        )
        val result = manager.import(text, "Template", "Source")
        assertEquals(3, result.skipped.size)
        assertEquals(listOf("Good"), templates.items.map { it.name })
        assertEquals(listOf("Good"), sources.items.map { it.label })
        assertEquals(
            BackupLimits.MIN_INTERVAL_MINUTES,
            sources.items.single().intervalMinutes,
        )
        assertEquals(3, settings.value.maxConcurrentDownloads)
    }

    @Test
    fun outOfRangeSettingsAreBoundedAndReportedAsAdjusted() = runBlocking {
        val settings = FakeSettings()
        val manager = BackupManager(settings, FakeTemplates(), FakeSources(), json)
        val result = manager.import(
            backupText(
                settings = AppSettings(
                    maxConcurrentDownloads = 99,
                    historyLimit = -5,
                ),
            ),
            "Template",
            "Source",
        )
        assertTrue(result.adjustedSettings)
        assertEquals(5, settings.value.maxConcurrentDownloads)
        assertEquals(0, settings.value.historyLimit)
    }

    @Test
    fun importingTheSameBackupTwiceDoesNotDuplicateItems() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText()
        manager.import(text, "Template", "Source")
        manager.import(text, "Template", "Source")
        assertEquals(1, templates.items.size)
        assertEquals(1, sources.items.size)
        assertEquals(2, settings.replacements)
    }

    @Test
    fun identicalExistingItemsAreNotDuplicated() = runBlocking {
        val settings = FakeSettings()
        val templates = FakeTemplates()
        val sources = FakeSources()
        templates.items += TemplateUi(
            id = "existing-template",
            name = "Audio",
            arguments = "",
            options = DownloadOptions(),
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        sources.items += ObservedSourceUi(
            id = "existing-source",
            label = "Channel",
            url = "https://example.com/channel",
            options = DownloadOptions(),
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val manager = BackupManager(settings, templates, sources, json)
        manager.import(backupText(), "Template", "Source")
        assertEquals(1, templates.items.size)
        assertEquals(1, sources.items.size)
    }

    @Test
    fun failedImportLeavesSettingsUntouchedAndRetryCompletesWithoutDuplicates() =
        runBlocking {
            val settings = FakeSettings()
            val templates = FakeTemplates()
            val sources = FakeSources()
            sources.failNextSave = true
            val manager = BackupManager(settings, templates, sources, json)
            val text = backupText()
            try {
                manager.import(text, "Template", "Source")
                fail("Expected the import to fail.")
            } catch (expected: IllegalStateException) {
                assertEquals("save failed", expected.message)
            }
            assertEquals(0, settings.replacements)
            assertEquals(1, templates.items.size)
            assertTrue(sources.items.isEmpty())

            manager.import(text, "Template", "Source")
            assertEquals(1, settings.replacements)
            assertEquals(1, templates.items.size)
            assertEquals(1, sources.items.size)
            assertEquals(3, settings.value.maxConcurrentDownloads)
        }

    @Test
    fun privacyMigrationRunsOnlyUntilItsVersionIsRecorded() {
        assertTrue(shouldRunPrivacyMigration(completedVersion = 0, currentVersion = 1))
        assertFalse(shouldRunPrivacyMigration(completedVersion = 1, currentVersion = 1))
        assertTrue(shouldRunPrivacyMigration(completedVersion = 1, currentVersion = 2))
        assertFalse(shouldRunPrivacyMigration(completedVersion = 2, currentVersion = 1))
        assertTrue(PrivacyMigration.CURRENT_VERSION >= 1)
    }

    @Test
    fun updateVersionCodeMustStrictlyIncrease() {
        assertTrue(UpdateLogic.isVersionCodeUpgrade(2, 1))
        assertTrue(UpdateLogic.isVersionCodeUpgrade(4_000_000_000, 3_999_999_999))
        assertFalse(UpdateLogic.isVersionCodeUpgrade(1, 1))
        assertFalse(UpdateLogic.isVersionCodeUpgrade(1, 2))
    }

    @Test
    fun downloadProgressTrackerBoundsStallsAndTotalTime() {
        val tracker = DownloadProgressTracker(
            startMillis = 0,
            deadlineMillis = 900_000,
            stallWindowMillis = 60_000,
            minBytesPerWindow = 16 * 1024,
        )
        assertEquals(DownloadProgressState.OK, tracker.onBytes(20 * 1024, 30_000))
        assertEquals(DownloadProgressState.OK, tracker.check(60_000))
        assertEquals(DownloadProgressState.STALLED, tracker.onBytes(10, 120_000))

        val slow = DownloadProgressTracker(
            startMillis = 0,
            deadlineMillis = 900_000,
            stallWindowMillis = 60_000,
            minBytesPerWindow = 16 * 1024,
        )
        assertEquals(
            DownloadProgressState.DEADLINE_EXCEEDED,
            slow.onBytes(1024 * 1024, 900_001),
        )
    }

    private class FakeSettings : SettingsRepository {
        var value = AppSettings()
        var replacements = 0
        override val settings: Flow<AppSettings> get() = flowOf(value)
        override suspend fun current(): AppSettings = value
        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            value = transform(value)
        }
        override suspend fun replace(settings: AppSettings) {
            replacements++
            value = settings
        }
    }

    /** Upserts by ID, matching the Room-backed repositories. */
    private class FakeTemplates : TemplateRepository {
        val items = mutableListOf<TemplateUi>()
        override fun observeAll(): Flow<List<TemplateUi>> = flowOf(items)
        override suspend fun getAll(): List<TemplateUi> = items.toList()
        override suspend fun save(
            id: String?,
            name: String,
            arguments: String,
            options: DownloadOptions?,
        ) {
            val item = TemplateUi(id ?: "template-${items.size}", name, arguments, options, 1, 1)
            items.removeAll { it.id == item.id }
            items += item
        }
        override suspend fun delete(id: String) {
            items.removeAll { it.id == id }
        }
    }

    private class FakeSources : ObservedSourceRepository {
        val items = mutableListOf<ObservedSourceUi>()
        var failNextSave = false
        override fun observeAll(): Flow<List<ObservedSourceUi>> = flowOf(items)
        override suspend fun getAll(): List<ObservedSourceUi> = items.toList()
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
            if (failNextSave) {
                failNextSave = false
                throw IllegalStateException("save failed")
            }
            val item = ObservedSourceUi(
                id = id ?: "source-${items.size}",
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
            items.removeAll { it.id == item.id }
            items += item
        }
        override suspend fun delete(id: String) {
            items.removeAll { it.id == id }
        }
    }
}
