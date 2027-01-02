package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.fakes.FakeBackupFileStore
import com.wyzro.cassandra.fakes.FakeMessageSink
import com.wyzro.cassandra.fakes.FakeObservedSourceRepository
import com.wyzro.cassandra.fakes.FakePlatformActions
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.fakes.FakeTemplateRepository
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupControllerTest {
    /** Counts exports and can hold one open, like a slow settings read. */
    private class GatedSettings(
        private val delegate: FakeSettingsRepository = FakeSettingsRepository(),
    ) : SettingsRepository by delegate {
        var currentCalls = 0
            private set
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null

        override suspend fun current(): AppSettings {
            currentCalls++
            gate?.await()
            failure?.let { throw it }
            return delegate.current()
        }
    }

    private fun controller(
        scope: CoroutineScope,
        settings: GatedSettings,
        files: FakeBackupFileStore = FakeBackupFileStore(),
    ): BackupController = BackupController(
        scope = scope,
        backupManager = BackupManager(
            settings,
            FakeTemplateRepository(),
            FakeObservedSourceRepository(),
            testJson(testSecretVault()),
        ),
        backupFiles = files,
        platform = FakePlatformActions(),
        messages = FakeMessageSink(),
    )

    @Test
    fun secondExportTapIsIgnoredUntilPickerResultArrives() = runTest {
        val settings = GatedSettings()
        val gate = CompletableDeferred<Unit>()
        settings.gate = gate
        val files = FakeBackupFileStore()
        val controller = controller(backgroundScope, settings, files)
        var ready = 0

        controller.prepareBackupExport { ready++ }
        runCurrent()
        // Double tap while the first export is still preparing.
        controller.prepareBackupExport { ready++ }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, settings.currentCalls)
        assertEquals(1, ready)

        // Picker still open: another tap must not launch a second one.
        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(1, settings.currentCalls)
        assertEquals(1, ready)

        // Picker result releases the guard; the next export runs.
        controller.writePendingBackup("content://backup")
        runCurrent()
        assertTrue(files.stored.isNotBlank())
        settings.gate = null
        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(2, settings.currentCalls)
        assertEquals(2, ready)

        // Cancelling the picker also releases the guard.
        controller.writePendingBackup(null)
        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(3, settings.currentCalls)
        assertEquals(3, ready)
        controller.writePendingBackup(null)
    }

    @Test
    fun pickerLaunchFailureReleasesTheGuardForRetry() = runTest {
        val settings = GatedSettings()
        val controller = controller(backgroundScope, settings)
        var ready = 0

        controller.prepareBackupExport {
            throw IllegalStateException("picker unavailable")
        }
        runCurrent()
        assertEquals(0, ready)

        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(2, settings.currentCalls)
        assertEquals(1, ready)
        controller.writePendingBackup(null)
    }

    @Test
    fun failedExportReleasesTheGuardForRetry() = runTest {
        val settings = GatedSettings()
        settings.failure = IllegalStateException("settings unavailable")
        val controller = controller(backgroundScope, settings)
        var ready = 0

        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(0, ready)

        settings.failure = null
        controller.prepareBackupExport { ready++ }
        runCurrent()
        assertEquals(2, settings.currentCalls)
        assertEquals(1, ready)
        controller.writePendingBackup(null)
    }
}
