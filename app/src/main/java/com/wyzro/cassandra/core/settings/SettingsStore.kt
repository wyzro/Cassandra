package com.wyzro.cassandra.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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

    suspend fun replace(settings: AppSettings) {
        dataStore.edit { preferences ->
            preferences[settingsKey] = json.encodeToString(settings)
        }
    }

    suspend fun clear() {
        dataStore.edit { it.clear() }
    }
}
