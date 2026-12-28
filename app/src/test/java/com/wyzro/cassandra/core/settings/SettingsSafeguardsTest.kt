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
import org.junit.Assert.assertNull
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
}
