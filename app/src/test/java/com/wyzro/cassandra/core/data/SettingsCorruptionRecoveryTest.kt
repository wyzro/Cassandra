package com.wyzro.cassandra.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end file corruption through the real context-backed store.
 * Runs on its own SDK level so the process-wide DataStore delegate
 * starts uninitialized, like a fresh app start.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsCorruptionRecoveryTest {
    @Test
    fun corruptSettingsFileIsPreservedAndSurfacedOnFirstRead() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val datastoreDir = File(context.filesDir, "datastore")
        datastoreDir.deleteRecursively()
        datastoreDir.mkdirs()
        val settingsFile = File(
            datastoreDir,
            "cassandra_settings.preferences_pb",
        )
        val corruptBytes = byteArrayOf(-1, -1, -1, -1)
        settingsFile.writeBytes(corruptBytes)

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
        val store = SettingsStore(context, json)

        // The app runs on defaults, but the unreadable file is kept
        // aside and the incident is surfaced, not silently wiped.
        assertEquals(
            AppSettings().maxConcurrentDownloads,
            store.current().maxConcurrentDownloads,
        )
        val recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        recovery as SettingsRecoveryState.Corrupt
        assertEquals(SettingsRecoveryState.Corrupt.Kind.FILE, recovery.kind)
        assertEquals(corruptBytes.size, recovery.payloadBytes)
        val preserved = File(
            datastoreDir,
            "cassandra_settings.corrupt.preferences_pb",
        )
        assertTrue(preserved.isFile)
        assertTrue(preserved.readBytes().contentEquals(corruptBytes))

        // A preserved file cannot be restored automatically; discard
        // clears the copy and the recovery state.
        assertFalse(store.restoreCorruptPayload())
        assertTrue(preserved.isFile)
        store.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)
        assertFalse(preserved.exists())
    }
}
