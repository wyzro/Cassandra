package com.wyzro.cassandra.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wyzro.cassandra.core.security.SecretVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "cassandra_settings")

class SettingsStore(
    context: Context,
    private val json: Json,
) {
    private val dataStore = context.applicationContext.settingsDataStore
    private val settingsKey = stringPreferencesKey("app_settings_json")

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error
        }
        .map { preferences ->
            preferences[settingsKey]?.let { encoded ->
                runCatching { json.decodeFromString<AppSettings>(encoded) }.getOrDefault(AppSettings())
            } ?: AppSettings()
        }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val current = preferences[settingsKey]?.let { encoded ->
                runCatching { json.decodeFromString<AppSettings>(encoded) }.getOrDefault(AppSettings())
            } ?: AppSettings()
            preferences[settingsKey] = json.encodeToString(transform(current))
        }
    }

    /**
     * Rewrites legacy settings that still carry plaintext secret options.
     * Decoding keeps the values in memory and re-encoding encrypts them; the
     * DataStore edit is atomic, so plaintext is only replaced after the
     * encrypted form has been produced. Undecodable settings are left
     * untouched rather than discarded.
     */
    suspend fun migratePlaintextSecrets() {
        dataStore.edit { preferences ->
            val encoded = preferences[settingsKey] ?: return@edit
            if (!SecretVault.jsonHasPlaintextSecrets(encoded)) return@edit
            val decoded = runCatching {
                json.decodeFromString<AppSettings>(encoded)
            }.getOrNull() ?: return@edit
            preferences[settingsKey] = json.encodeToString(decoded)
        }
    }

    suspend fun replace(settings: AppSettings) {
        dataStore.edit { preferences ->
            preferences[settingsKey] = json.encodeToString(settings)
        }
    }

    suspend fun clear() {
        dataStore.edit { it.clear() }
    }
}
