package com.wyzro.cassandra.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsSafeguardsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun legacyPayloadIsSnapshottedBeforeEnvelopeRewrite() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val key = stringPreferencesKey("app_settings_json")
        val legacy = """{"maxConcurrentDownloads":4,"safeMode":true}"""
        dataStore.edit { it[key] = legacy }

        assertNull(store.preMigrationSnapshotVersion())
        assertTrue(store.current().safeMode)
        store.update { it.copy(maxConcurrentDownloads = 3) }

        assertEquals(1, store.preMigrationSnapshotVersion())
        val snapshot = dataStore.data.first()[
            stringPreferencesKey("app_settings_json_pre_migration"),
        ]
        assertEquals(legacy, snapshot)
        assertEquals(3, store.current().maxConcurrentDownloads)
        assertTrue(store.current().safeMode)

        // A later write in the current format keeps the original
        // pre-migration snapshot instead of replacing it.
        store.update { it.copy(maxConcurrentDownloads = 2) }
        assertEquals(
            legacy,
            dataStore.data.first()[
                stringPreferencesKey("app_settings_json_pre_migration"),
            ],
        )
    }

    @Test
    fun currentFormatPayloadNeedsNoSnapshot() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "current.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        store.update { it.copy(safeMode = true) }
        store.update { it.copy(maxConcurrentDownloads = 2) }
        assertNull(store.preMigrationSnapshotVersion())
        assertNotNull(store.current())
        assertTrue(store.current().safeMode)
    }

    @Test
    fun storedSearchHistoryIsBoundedOnDecode() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "history.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val key = stringPreferencesKey("app_settings_json")
        val entries = (1..40).joinToString(",") { "\"YOUTUBE\\tquery $it\"" }
        dataStore.edit { it[key] = """{"searchHistory":[$entries]}""" }
        assertEquals(12, store.current().searchHistory.size)
    }

    @Test
    fun unchangedPayloadIsDecodedOnceAndChangedPayloadIsFresh() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "cached.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        store.update { it.copy(safeMode = true) }

        // Same stored payload: the decoded instance is reused instead
        // of parsing the JSON again for every read.
        val first = store.current()
        assertSame(first, store.current())
        assertSame(first, store.settings.first())

        store.update { it.copy(maxConcurrentDownloads = 4) }
        val changed = store.current()
        assertNotSame(first, changed)
        assertEquals(4, changed.maxConcurrentDownloads)
        assertTrue(changed.safeMode)
        assertSame(changed, store.current())
    }

    @Test
    fun corruptPayloadDecodeIsNotCached() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "corrupt.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit { it[key] = "{not json" }

        // A failed decode stays retryable instead of being pinned:
        // each read decodes again and returns a fresh result.
        assertNotSame(store.current(), store.current())
        assertTrue(store.recoveryState.value is SettingsRecoveryState.Corrupt)
    }

    @Test
    fun outOfRangeUpdateIsRejectedAndNothingIsWritten() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "guarded.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        store.update { it.copy(maxConcurrentDownloads = 3) }
        var rejected = false
        try {
            store.update { it.copy(maxConcurrentDownloads = 99) }
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertEquals(3, store.current().maxConcurrentDownloads)
    }

    @Test
    fun storedOutOfRangeValueDoesNotTrapUnrelatedUpdates() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "legacy-range.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit { it[key] = """{"maxConcurrentDownloads":99}""" }
        // The stored value is preserved and unrelated edits still save.
        store.update { it.copy(safeMode = true) }
        assertEquals(99, store.current().maxConcurrentDownloads)
        assertTrue(store.current().safeMode)
        // Fixing the value saves; another invalid value does not.
        store.update { it.copy(maxConcurrentDownloads = 2) }
        assertEquals(2, store.current().maxConcurrentDownloads)
    }
}
