package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.security.PrivacyMigration
import com.wyzro.cassandra.core.security.shouldRunPrivacyMigration
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.fakes.FakeObservedSourceRepository
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.fakes.FakeTemplateRepository
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupImportTest {
    private val secretVault = testSecretVault()
    private val json = testJson(secretVault)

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
    fun oversizedBackupIsRejectedBeforeAnythingIsWritten() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, sources, json)
        val oversized = backupText() + " ".repeat(BackupLimits.MAX_BYTES)
        try {
            manager.import(oversized, "Template", "Source")
            fail("Expected the oversized backup to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backup file is too large.", expected.message)
        }
        assertEquals(0, settings.replacements)
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
    }

    @Test
    fun tooManyItemsAreRejectedBeforeAnythingIsWritten() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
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
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
    }

    @Test
    fun oversizedSettingsFieldRejectsTheWholeBackup() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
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
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
    }

    @Test
    fun invalidItemsAreSkippedAndValidItemsStillImport() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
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
        assertEquals(listOf("Good"), templates.saved.map { it.name })
        assertEquals(listOf("Good"), sources.saved.map { it.label })
        assertEquals(
            BackupLimits.MIN_INTERVAL_MINUTES,
            sources.saved.single().intervalMinutes,
        )
        assertEquals(3, settings.value.maxConcurrentDownloads)
    }

    @Test
    fun unsafeObservedSourceUrlsAreSkippedAndSecretsStripped() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, sources, json)
        val optionsJson = json.encodeToString(DownloadOptions())
        val text = backupText(
            settings = AppSettings(
                destinationUri = "file:///tmp/not-a-tree",
                defaultOptions = DownloadOptions(proxy = "http://u:p@proxy.test:8080"),
            ),
            sources = listOf(
                BackupObservedSource(
                    label = "Good",
                    url = "https://example.com/channel",
                    optionsJson = optionsJson,
                ),
                BackupObservedSource(
                    label = "Dash",
                    url = "--exec=evil",
                    optionsJson = optionsJson,
                ),
                BackupObservedSource(
                    label = "Creds",
                    url = "https://user:pass@example.com/feed",
                    optionsJson = optionsJson,
                ),
                BackupObservedSource(
                    label = "Ftp",
                    url = "ftp://example.com/feed",
                    optionsJson = optionsJson,
                ),
            ),
        )
        val result = manager.import(text, "Template", "Source")
        assertEquals(listOf("Dash", "Creds", "Ftp"), result.skipped)
        assertEquals(listOf("Good"), sources.saved.map { it.label })
        assertEquals("", settings.value.defaultOptions.proxy)
        assertEquals("", settings.value.destinationUri)
        assertTrue(result.migratedSecrets)
    }

    @Test
    fun outOfRangeSettingsAreBoundedAndReportedAsAdjusted() = runTest {
        val settings = FakeSettingsRepository()
        val manager = BackupManager(settings, FakeTemplateRepository(), FakeObservedSourceRepository(), json)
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
    fun importingTheSameBackupTwiceDoesNotDuplicateItems() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText()
        manager.import(text, "Template", "Source")
        manager.import(text, "Template", "Source")
        assertEquals(1, templates.saved.size)
        assertEquals(1, sources.saved.size)
        assertEquals(2, settings.replacements)
    }

    @Test
    fun identicalExistingItemsAreNotDuplicated() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        templates.saved += TemplateUi(
            id = "existing-template",
            name = "Audio",
            arguments = "",
            options = DownloadOptions(),
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        sources.saved += ObservedSourceUi(
            id = "existing-source",
            label = "Channel",
            url = "https://example.com/channel",
            options = DownloadOptions(),
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val manager = BackupManager(settings, templates, sources, json)
        manager.import(backupText(), "Template", "Source")
        assertEquals(1, templates.saved.size)
        assertEquals(1, sources.saved.size)
    }

    @Test
    fun failedImportRollsBackAndRetryCompletesWithoutDuplicates() =
        runTest {
            val settings = FakeSettingsRepository()
            val templates = FakeTemplateRepository()
            val sources = FakeObservedSourceRepository()
            sources.failNextSave = true
            val manager = BackupManager(settings, templates, sources, json)
            val text = backupText()
            try {
                manager.import(text, "Template", "Source")
                fail("Expected the import to fail.")
            } catch (expected: IllegalStateException) {
                assertEquals("save failed", expected.message)
            }
            // The template written before the failure is rolled back,
            // so nothing from the failed import remains.
            assertEquals(0, settings.replacements)
            assertTrue(templates.saved.isEmpty())
            assertTrue(sources.saved.isEmpty())

            manager.import(text, "Template", "Source")
            assertEquals(1, settings.replacements)
            assertEquals(1, templates.saved.size)
            assertEquals(1, sources.saved.size)
            assertEquals(3, settings.value.maxConcurrentDownloads)
        }

    @Test
    fun failedSettingsReplaceRollsBackTemplatesAndSources() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(maxConcurrentDownloads = 2),
        )
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        settings.failNextReplace = true
        val manager = BackupManager(settings, templates, sources, json)
        try {
            manager.import(backupText(), "Template", "Source")
            fail("Expected the import to fail.")
        } catch (expected: IllegalStateException) {
            assertEquals("replace failed", expected.message)
        }
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
        assertEquals(2, settings.value.maxConcurrentDownloads)
    }

    @Test
    fun existingTemplateWithSameIdIsNeverOverwritten() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText()
        manager.import(text, "Template", "Source")
        // The user later adds arguments to the imported template; its
        // content-derived ID no longer matches its content.
        val edited = templates.saved.single().copy(arguments = "--no-playlist")
        templates.saved.clear()
        templates.saved += edited
        val result = manager.import(text, "Template", "Source")
        assertEquals(listOf("Audio"), result.skipped)
        assertEquals("--no-playlist", templates.saved.single().arguments)
    }

    @Test
    fun settingsReplaceThatLandsThenFailsIsRolledBack() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(maxConcurrentDownloads = 2),
        )
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        settings.landThenThrowNextReplace = true
        val manager = BackupManager(settings, templates, sources, json)
        try {
            manager.import(backupText(), "Template", "Source")
            fail("Expected the import to fail.")
        } catch (expected: IllegalStateException) {
            assertEquals("replace landed then failed", expected.message)
        }
        // The imported settings landed before the failure, so the
        // rollback restores the previous settings instead of leaving
        // the half-finished import in place.
        assertEquals(2, settings.value.maxConcurrentDownloads)
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
    }

    @Test
    fun cancellingMidImportRollsBackWhatWasWritten() = runTest {
        val settings = FakeSettingsRepository(
            AppSettings(maxConcurrentDownloads = 2),
        )
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        templates.saveGate = CompletableDeferred()
        val manager = BackupManager(settings, templates, sources, json)
        val importing = async { manager.import(backupText(), "Template", "Source") }
        runCurrent()
        // The template write landed and the import is suspended in it.
        assertEquals(1, templates.saved.size)
        importing.cancel()
        try {
            importing.await()
            fail("Expected the import to be cancelled.")
        } catch (expected: CancellationException) {
            // Expected: cancellation still rolls back.
        }
        assertTrue(templates.saved.isEmpty())
        assertTrue(sources.saved.isEmpty())
        assertEquals(2, settings.value.maxConcurrentDownloads)
        assertEquals(0, settings.replacements)
    }

    @Test
    fun concurrentImportsRunOneAtATimeWithoutDuplicates() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val gate = CompletableDeferred<Unit>()
        templates.saveGate = gate
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText()
        val first = async { manager.import(text, "Template", "Source") }
        runCurrent()
        val second = async { manager.import(text, "Template", "Source") }
        runCurrent()
        // The second import waits instead of racing the first one's
        // existing-item checks.
        assertFalse(second.isCompleted)
        gate.complete(Unit)
        first.await()
        second.await()
        assertEquals(1, templates.saved.size)
        assertEquals(1, sources.saved.size)
    }

    @Test
    fun rollbackKeepsImportedItemEditedDuringTheImport() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        // While the import runs, the user edits the template it just
        // wrote; the source write then fails and rolls back.
        sources.onSave = {
            val edited = templates.saved.single()
                .copy(arguments = "--no-playlist")
            templates.saved.clear()
            templates.saved += edited
        }
        sources.failNextSave = true
        val manager = BackupManager(settings, templates, sources, json)
        try {
            manager.import(backupText(), "Template", "Source")
            fail("Expected the import to fail.")
        } catch (expected: IllegalStateException) {
            assertEquals("save failed", expected.message)
        }
        // The edited template no longer matches what the import
        // wrote, so rollback leaves the user's version alone.
        assertEquals("--no-playlist", templates.saved.single().arguments)
        assertTrue(sources.saved.isEmpty())
    }

    @Test
    fun existingObservedSourceWithSameIdIsNeverOverwritten() = runTest {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val sources = FakeObservedSourceRepository()
        val manager = BackupManager(settings, templates, sources, json)
        val text = backupText()
        manager.import(text, "Template", "Source")
        // The user later renames the imported source; its
        // content-derived ID no longer matches its content.
        val edited = sources.saved.single().copy(label = "Renamed")
        sources.saved.clear()
        sources.saved += edited
        val result = manager.import(text, "Template", "Source")
        assertEquals(listOf("Channel"), result.skipped)
        assertEquals("Renamed", sources.saved.single().label)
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
}
