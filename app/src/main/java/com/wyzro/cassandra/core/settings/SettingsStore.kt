package com.wyzro.cassandra.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wyzro.cassandra.core.security.SecretVault
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cassandra_settings",
)

/**
 * User-visible settings recovery state. [Corrupt] means the stored payload
 * could not be decoded; the original bytes are preserved under a separate
 * key and are never silently overwritten, so the user can restore or
 * discard them from Settings.
 */
sealed interface SettingsRecoveryState {
    data object None : SettingsRecoveryState

    data class Corrupt(
        val preservedAtMillis: Long,
        val payloadBytes: Int,
        /** True when a lenient decode salvaged most values. */
        val salvaged: Boolean,
    ) : SettingsRecoveryState
}

/**
 * Versioned settings storage.
 *
 * Current format is an envelope: `{"version":2,"settings":{...}}`.
 * Legacy payloads (the bare settings object, version 1) still decode and
 * are rewritten as an envelope on the next update. A payload that fails
 * to decode is preserved verbatim under a backup key before anything
 * else is written; the app runs on salvaged or default values meanwhile
 * and surfaces [recoveryState] instead of silently resetting.
 */
class SettingsStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val json: Json,
) {
    constructor(context: Context, json: Json) : this(
        context.applicationContext.settingsDataStore,
        json,
    )

    private val settingsKey = stringPreferencesKey("app_settings_json")
    private val corruptKey = stringPreferencesKey("app_settings_json_corrupt")
    private val corruptAtKey = longPreferencesKey("app_settings_json_corrupt_at")

    private val lenientJson = Json(from = json) { coerceInputValues = true }

    private val _recoveryState =
        MutableStateFlow<SettingsRecoveryState>(SettingsRecoveryState.None)
    val recoveryState: StateFlow<SettingsRecoveryState> = _recoveryState.asStateFlow()

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { preferences -> decodePreferences(preferences).settings }

    suspend fun current(): AppSettings {
        ensureCorruptPreserved()
        return settings.first()
    }

    /**
     * Preserves a corrupt payload as soon as it is detected on a
     * suspending read, not only on the next write, so recovery always
     * has the original bytes available.
     */
    private suspend fun ensureCorruptPreserved() {
        val preferences = dataStore.data.first()
        val decoded = decodePreferences(preferences)
        if (decoded.corruptPayload != null && preferences[corruptKey] == null) {
            dataStore.edit { mutable ->
                preserveCorrupt(mutable, decodePreferences(mutable))
            }
        }
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val decoded = decodePreferences(preferences)
            preserveCorrupt(preferences, decoded)
            preferences[settingsKey] = encodeEnvelope(transform(decoded.settings))
        }
    }

    /**
     * Rewrites legacy settings that still carry plaintext secret options.
     * Decoding keeps the values in memory and re-encoding encrypts them; the
     * DataStore edit is atomic, so plaintext is only replaced after the
     * encrypted form has been produced. Undecodable settings are preserved
     * for recovery rather than discarded.
     */
    suspend fun migratePlaintextSecrets() {
        dataStore.edit { preferences ->
            val encoded = preferences[settingsKey] ?: return@edit
            if (!SecretVault.jsonHasPlaintextSecrets(encoded)) return@edit
            val decoded = decodePayload(encoded)
            if (decoded.corruptPayload != null) {
                preserveCorrupt(preferences, decoded)
                return@edit
            }
            preferences[settingsKey] = encodeEnvelope(decoded.settings)
        }
    }

    suspend fun replace(settings: AppSettings) {
        dataStore.edit { preferences ->
            preserveCorrupt(preferences, decodePreferences(preferences))
            preferences[settingsKey] = encodeEnvelope(settings)
        }
    }

    /**
     * Attempts to restore the preserved corrupt payload (for example after
     * an app update understands it again). Returns false and keeps the
     * payload when it still cannot be decoded.
     */
    suspend fun restoreCorruptPayload(): Boolean {
        ensureCorruptPreserved()
        var restored = false
        dataStore.edit { preferences ->
            val payload = preferences[corruptKey] ?: return@edit
            val decoded = decodePayload(payload)
            if (decoded.corruptPayload != null && !decoded.salvaged) return@edit
            preferences[settingsKey] = encodeEnvelope(decoded.settings)
            preferences.remove(corruptKey)
            preferences.remove(corruptAtKey)
            restored = true
        }
        if (restored) _recoveryState.value = SettingsRecoveryState.None
        return restored
    }

    /** Discards the preserved corrupt payload at the user's request. */
    suspend fun discardCorruptPayload() {
        dataStore.edit { preferences ->
            preferences.remove(corruptKey)
            preferences.remove(corruptAtKey)
        }
        _recoveryState.value = SettingsRecoveryState.None
    }

    suspend fun clear() {
        dataStore.edit { it.clear() }
        _recoveryState.value = SettingsRecoveryState.None
    }

    private data class Decoded(
        val settings: AppSettings,
        val corruptPayload: String? = null,
        val salvaged: Boolean = false,
    )

    private fun decodePreferences(preferences: Preferences): Decoded {
        val preserved = preferences[corruptKey]
        if (preserved != null && _recoveryState.value is SettingsRecoveryState.None) {
            _recoveryState.value = SettingsRecoveryState.Corrupt(
                preservedAtMillis = preferences[corruptAtKey] ?: 0,
                payloadBytes = preserved.toByteArray(Charsets.UTF_8).size,
                salvaged = decodePayload(preserved).salvaged,
            )
        }
        val encoded = preferences[settingsKey] ?: return Decoded(AppSettings())
        val decoded = decodePayload(encoded)
        if (decoded.corruptPayload != null &&
            _recoveryState.value is SettingsRecoveryState.None
        ) {
            _recoveryState.value = SettingsRecoveryState.Corrupt(
                preservedAtMillis = preferences[corruptAtKey] ?: 0,
                payloadBytes = encoded.toByteArray(Charsets.UTF_8).size,
                salvaged = decoded.salvaged,
            )
        }
        return decoded
    }

    /**
     * Decodes an envelope or legacy payload. On failure, tries a lenient
     * decode (unknown enum values coerce to defaults) before falling back
     * to defaults; either way the original payload is reported corrupt so
     * callers preserve it before writing anything.
     */
    private fun decodePayload(encoded: String): Decoded {
        val root = runCatching { json.parseToJsonElement(encoded).jsonObject }
            .getOrNull()
            ?: return Decoded(AppSettings(), corruptPayload = encoded)
        val settingsElement = if (root.containsKey("settings") &&
            root.containsKey("version")
        ) {
            val version = root["version"]?.jsonPrimitive?.intOrNull
            if (version == null || version > CURRENT_VERSION) {
                return Decoded(AppSettings(), corruptPayload = encoded)
            }
            root["settings"] ?: return Decoded(AppSettings(), corruptPayload = encoded)
        } else {
            root
        }
        // A stored payload without onboardingVersion predates the
        // onboarding flow: that install already used the app, so mark
        // onboarding complete instead of showing it after the update.
        // Fresh installs have no payload and keep the default 0; any
        // write from this build encodes the field explicitly.
        val settingsObject = settingsElement as? JsonObject
        val preOnboarding = settingsObject?.containsKey("onboardingVersion") != true &&
            (settingsObject?.get("general") as? JsonObject)
                ?.containsKey("onboardingVersion") != true
        fun migrated(settings: AppSettings): AppSettings = if (preOnboarding) {
            settings.copy(
                onboardingVersion = ONBOARDING_CURRENT_VERSION,
                firstRunComplete = true,
            )
        } else {
            settings
        }
        runCatching { json.decodeFromJsonElement<AppSettings>(settingsElement) }
            .getOrNull()
            ?.let { return Decoded(migrated(it)) }
        val salvaged = runCatching {
            lenientJson.decodeFromJsonElement<AppSettings>(settingsElement)
        }.getOrNull()
        return if (salvaged != null) {
            Decoded(migrated(salvaged), corruptPayload = encoded, salvaged = true)
        } else {
            Decoded(AppSettings(), corruptPayload = encoded)
        }
    }

    private fun encodeEnvelope(settings: AppSettings): String {
        val envelope: JsonObject = buildJsonObject {
            put("version", CURRENT_VERSION)
            put("settings", json.encodeToJsonElement(settings))
        }
        return json.encodeToString(JsonObject.serializer(), envelope)
    }

    /**
     * Stores the corrupt payload under the backup key (once; an earlier
     * preserved payload is never replaced by a later one) and flags the
     * recovery state. Called inside the same edit that writes new
     * settings, so the original can never be lost by an update.
     */
    private fun preserveCorrupt(preferences: MutablePreferences, decoded: Decoded) {
        val payload = decoded.corruptPayload ?: return
        if (preferences[corruptKey] == null) {
            preferences[corruptKey] = payload
            preferences[corruptAtKey] = System.currentTimeMillis()
        }
        _recoveryState.value = SettingsRecoveryState.Corrupt(
            preservedAtMillis = preferences[corruptAtKey] ?: System.currentTimeMillis(),
            payloadBytes = (preferences[corruptKey] ?: payload)
                .toByteArray(Charsets.UTF_8).size,
            salvaged = decoded.salvaged,
        )
    }

    companion object {
        const val CURRENT_VERSION = 2
    }
}
