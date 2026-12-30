package com.wyzro.cassandra.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.shouldSnapshotBeforeMigration
import com.wyzro.cassandra.core.util.guardedSettingsUpdate
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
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

private const val SETTINGS_DATASTORE_NAME = "cassandra_settings"

/**
 * Files directory of the running app, registered by [SettingsStore]
 * before the store is first read so the corruption handler below can
 * preserve the unreadable file. The handler receives no file handle,
 * so the path is derived from the well-known DataStore location.
 */
@Volatile
private var settingsFilesDir: File? = null

/**
 * Recorded by the corruption handler before it tries to preserve the
 * unreadable file, so the incident is surfaced even when the
 * preservation copy itself fails. Scoped to one datastore directory.
 */
@Volatile
private var corruptFileSeen: CorruptFileSeen? = null

private data class CorruptFileSeen(
    val datastoreDirPath: String,
    val atMillis: Long,
    val fileBytes: Long,
)

/**
 * Preserved copies of an unreadable settings file, oldest first.
 * Order comes from the incident timestamp encoded in the file name
 * not from
 * modification times, which copies and restores can rewrite.
 */
private fun listQuarantineFiles(datastoreDir: File): List<File> {
    val prefix = "$SETTINGS_DATASTORE_NAME.corrupt"
    return datastoreDir.listFiles { file ->
        file.isFile && file.name.startsWith(prefix) &&
            file.name.endsWith(".preferences_pb")
    }?.sortedWith(
        compareBy<File> { quarantineIncidentMillis(it.name, prefix) }
            .thenBy { it.name },
    ) ?: emptyList()
}

private fun quarantineIncidentMillis(name: String, prefix: String): Long {
    val suffix = name.removePrefix(prefix)
        .removeSuffix(".preferences_pb")
        .removePrefix("-")
    return suffix.substringBefore("-").toLongOrNull() ?: 0L
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
    corruptionHandler = ReplaceFileCorruptionHandler {
        // File-level corruption (unreadable preferences file): copy
        // the original bytes aside before DataStore replaces the file
        // with empty preferences, so settings are never silently wiped
        // without a preserved copy. SettingsStore surfaces the copy
        // through its recovery state.
        settingsFilesDir?.let { filesDir ->
            SettingsStore.quarantineCorruptFile(File(filesDir, "datastore"))
        }
        emptyPreferences()
    },
)

private fun settingsDataStoreFor(context: Context): DataStore<Preferences> {
    // Register before the store can be read, so the corruption
    // handler can always locate the file it must preserve.
    settingsFilesDir = context.applicationContext.filesDir
    return context.applicationContext.settingsDataStore
}

/**
 * Versioned settings storage.
 *
 * Current format is an envelope: `{"version":2,"settings":{...}}`.
 * Legacy payloads (the bare settings object, version 1) still decode and
 * are rewritten as an envelope on the next update. A payload that fails
 * to decode is preserved verbatim under a backup key before anything
 * else is written; the app runs on salvaged or default values meanwhile
 * and surfaces [recoveryState] instead of silently resetting. An
 * unreadable settings file is likewise copied aside before it is
 * replaced and surfaced the same way.
 */
class SettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val json: Json,
    private val datastoreDir: File? = null,
) {
    constructor(context: Context, json: Json) : this(
        settingsDataStoreFor(context),
        json,
        File(context.applicationContext.filesDir, "datastore"),
    )

    private val settingsKey = stringPreferencesKey("app_settings_json")
    private val corruptKey = stringPreferencesKey("app_settings_json_corrupt")
    private val corruptAtKey = longPreferencesKey("app_settings_json_corrupt_at")
    private val preMigrationKey =
        stringPreferencesKey("app_settings_json_pre_migration")
    private val preMigrationVersionKey =
        intPreferencesKey("app_settings_json_pre_migration_version")
    private val preMigrationAtKey =
        longPreferencesKey("app_settings_json_pre_migration_at")

    private val lenientJson = Json(from = json) { coerceInputValues = true }

    private val _recoveryState =
        MutableStateFlow<SettingsRecoveryState>(SettingsRecoveryState.None)
    val recoveryState: StateFlow<SettingsRecoveryState> = _recoveryState.asStateFlow()

    // Preserved-file listing is cached so healthy emissions do not
    // scan the directory; a newly seen corrupt file invalidates it.
    @Volatile
    private var quarantineCache: List<File>? = null

    @Volatile
    private var quarantineCacheFlagAtMillis = 0L

    // What the user already discarded, so a stale in-flight decode of
    // the pre-discard snapshot cannot resurrect the recovery banner.
    @Volatile
    private var dismissedPayload: String? = null

    @Volatile
    private var dismissedQuarantineNames: Set<String> = emptySet()

    // The settings flow decodes once per collector and current()
    // decodes again, so an unchanged payload would be parsed many
    // times over. The last healthy payload and its result are kept;
    // a changed payload simply replaces them. Failed decodes are
    // never kept: a transient secret-reveal failure must stay
    // retryable, and a corrupt payload must not be retained.
    @Volatile
    private var decodeCache: CachedDecode? = null

    private data class CachedDecode(
        val encoded: String,
        val decoded: Decoded,
    )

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
        try {
            val preferences = dataStore.data.first()
            val decoded = decodePreferences(preferences)
            if (decoded.corruptPayload != null && preferences[corruptKey] == null) {
                dataStore.edit { mutable ->
                    preserveCorrupt(mutable, decodePreferences(mutable))
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            // Unreadable store: current() falls back to defaults via
            // the settings flow's IOException handling below.
        }
    }

    /**
     * Stores an update after configuration validation: a newly
     * introduced out-of-range or unsafe value is rejected and
     * nothing is written, while a value already stored out of range
     * may be carried over unchanged by an unrelated edit.
     */
    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val decoded = decodePreferences(preferences)
            val guarded = guardedSettingsUpdate(
                decoded.settings,
                transform(decoded.settings),
            )
            preserveCorrupt(preferences, decoded)
            preservePreMigrationSnapshot(preferences)
            preferences[settingsKey] = encodeEnvelope(guarded)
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
            if (!SecretProtection.jsonHasPlaintextSecrets(encoded)) return@edit
            val decoded = decodePayload(encoded)
            if (decoded.corruptPayload != null) {
                preserveCorrupt(preferences, decoded)
                return@edit
            }
            preservePreMigrationSnapshot(preferences)
            preferences[settingsKey] = encodeEnvelope(decoded.settings)
        }
        // The pre-migration payload may carry plaintext secrets; do
        // not keep it in the decode cache after the rewrite.
        decodeCache = null
    }

    suspend fun replace(settings: AppSettings) {
        dataStore.edit { preferences ->
            val decoded = decodePreferences(preferences)
            val guarded = guardedSettingsUpdate(decoded.settings, settings)
            preserveCorrupt(preferences, decoded)
            preservePreMigrationSnapshot(preferences)
            preferences[settingsKey] = encodeEnvelope(guarded)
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
            preservePreMigrationSnapshot(preferences)
            preferences[settingsKey] = encodeEnvelope(decoded.settings)
            preferences.remove(corruptKey)
            preferences.remove(corruptAtKey)
            restored = true
        }
        if (restored) {
            quarantineCache = null
            // A preserved unreadable file may still be waiting behind
            // the restored payload; surface it instead of going quiet.
            _recoveryState.value = fileRecoveryState()
                ?: SettingsRecoveryState.None
        }
        return restored
    }

    /**
     * Atomically restores [restored] only when the stored settings
     * still equal [expected]. The check and the write happen in one
     * DataStore edit, which runs after any already-queued edit, so a
     * concurrent write that landed in between is never overwritten.
     * Returns true when the restore was applied.
     */
    suspend fun restoreIfCurrent(
        expected: AppSettings,
        restored: AppSettings,
    ): Boolean {
        var applied = false
        dataStore.edit { preferences ->
            val decoded = decodePreferences(preferences)
            if (decoded.settings != expected) return@edit
            val guarded = guardedSettingsUpdate(decoded.settings, restored)
            preserveCorrupt(preferences, decoded)
            preservePreMigrationSnapshot(preferences)
            preferences[settingsKey] = encodeEnvelope(guarded)
            applied = true
        }
        return applied
    }

    /**
     * Discards the preserved corrupt copy the user was shown, and
     * only that kind: discarding a payload copy leaves a preserved
     * unreadable file (which then surfaces next), and discarding
     * the file copy leaves a payload copy the user has not seen.
     */
    suspend fun discardCorruptPayload() {
        decodeCache = null
        val surfaced = _recoveryState.value as? SettingsRecoveryState.Corrupt
            ?: return
        when (surfaced.kind) {
            SettingsRecoveryState.Corrupt.Kind.PAYLOAD -> {
                var discardedPayload: String? = null
                dataStore.edit { preferences ->
                    discardedPayload = preferences[corruptKey]
                    preferences.remove(corruptKey)
                    preferences.remove(corruptAtKey)
                }
                dismissedPayload = discardedPayload ?: dismissedPayload
                quarantineCache = null
                _recoveryState.value = fileRecoveryState()
                    ?: SettingsRecoveryState.None
            }
            SettingsRecoveryState.Corrupt.Kind.FILE -> {
                val quarantined = quarantinedFiles()
                dismissedQuarantineNames =
                    dismissedQuarantineNames + quarantined.map { it.name }
                quarantined.forEach { it.delete() }
                clearCorruptFileSeen()
                quarantineCache = null
                // A payload copy that arrived unseen surfaces now
                // instead of being discarded with the file copy.
                _recoveryState.value = SettingsRecoveryState.None
                decodePreferences(dataStore.data.first())
            }
        }
    }

    /**
     * Source version of the preserved pre-migration settings payload,
     * or null when no migration snapshot exists.
     */
    suspend fun preMigrationSnapshotVersion(): Int? =
        dataStore.data.first()[preMigrationVersionKey]

    suspend fun clear() {
        decodeCache = null
        var discardedPayload: String? = null
        dataStore.edit { preferences ->
            discardedPayload = preferences[corruptKey]
            preferences.clear()
        }
        val quarantined = quarantinedFiles()
        dismissedPayload = discardedPayload ?: dismissedPayload
        dismissedQuarantineNames =
            dismissedQuarantineNames + quarantined.map { it.name }
        quarantined.forEach { it.delete() }
        clearCorruptFileSeen()
        quarantineCache = null
        _recoveryState.value = SettingsRecoveryState.None
    }

    private fun clearCorruptFileSeen() {
        val dir = datastoreDir ?: return
        if (corruptFileSeen?.datastoreDirPath == dir.absolutePath) {
            corruptFileSeen = null
        }
    }

    /** Preserved copies of an unreadable settings file, oldest first. */
    private fun quarantinedFiles(): List<File> {
        val dir = datastoreDir ?: return emptyList()
        return listQuarantineFiles(dir)
    }

    private fun cachedQuarantinedFiles(): List<File> {
        val seenAt = corruptFileSeen?.atMillis ?: 0L
        quarantineCache?.let { cached ->
            if (seenAt <= quarantineCacheFlagAtMillis) return cached
        }
        val files = quarantinedFiles()
        quarantineCache = files
        quarantineCacheFlagAtMillis = seenAt
        return files
    }

    /**
     * Recovery state for a preserved unreadable settings file, or
     * null when there is none. Falls back to the handler's record
     * when the preservation copy failed, so the incident is still
     * surfaced instead of silently running on defaults.
     */
    private fun fileRecoveryState(): SettingsRecoveryState.Corrupt? {
        cachedQuarantinedFiles()
            .firstOrNull { it.name !in dismissedQuarantineNames }
            ?.let { quarantined ->
                return SettingsRecoveryState.Corrupt(
                    preservedAtMillis = quarantined.lastModified(),
                    payloadBytes = quarantined.length().toInt(),
                    salvaged = false,
                    kind = SettingsRecoveryState.Corrupt.Kind.FILE,
                )
            }
        val dir = datastoreDir ?: return null
        val seen = corruptFileSeen
            ?.takeIf { it.datastoreDirPath == dir.absolutePath }
            ?: return null
        return SettingsRecoveryState.Corrupt(
            preservedAtMillis = seen.atMillis,
            payloadBytes = seen.fileBytes.toInt(),
            salvaged = false,
            kind = SettingsRecoveryState.Corrupt.Kind.FILE,
        )
    }

    private data class Decoded(
        val settings: AppSettings,
        val corruptPayload: String? = null,
        val salvaged: Boolean = false,
    )

    private fun decodePreferences(preferences: Preferences): Decoded {
        val encoded = preferences[settingsKey]
        val decoded = encoded?.let { decodePayload(it) } ?: Decoded(AppSettings())
        surfaceRecovery(preferences, decoded)
        return decoded
    }

    /**
     * Surfaces preserved corrupt settings, payload copies first: they
     * can be restored, while a preserved unreadable file can only be
     * discarded, so a mixed state offers the restore first and the
     * file copy surfaces after it is resolved.
     */
    private fun surfaceRecovery(preferences: Preferences, decoded: Decoded) {
        val current = _recoveryState.value
        val preserved = preferences[corruptKey]
        val payload = preserved ?: decoded.corruptPayload
        if (payload != null && payload != dismissedPayload) {
            val alreadyPayload = current is SettingsRecoveryState.Corrupt &&
                current.kind == SettingsRecoveryState.Corrupt.Kind.PAYLOAD
            if (!alreadyPayload) {
                _recoveryState.value = SettingsRecoveryState.Corrupt(
                    preservedAtMillis = preferences[corruptAtKey] ?: 0,
                    payloadBytes = payload.toByteArray(Charsets.UTF_8).size,
                    salvaged = if (preserved != null) {
                        decodePayload(preserved).salvaged
                    } else {
                        decoded.salvaged
                    },
                    kind = SettingsRecoveryState.Corrupt.Kind.PAYLOAD,
                )
            }
            return
        }
        if (current is SettingsRecoveryState.None) {
            fileRecoveryState()?.let { _recoveryState.value = it }
        }
    }

    /**
     * Decodes an envelope or legacy payload. On failure, tries a lenient
     * decode (unknown enum values coerce to defaults) before falling back
     * to defaults; either way the original payload is reported corrupt so
     * callers preserve it before writing anything.
     */
    private fun decodePayload(encoded: String): Decoded {
        decodeCache?.let { cached ->
            if (cached.encoded == encoded) return cached.decoded
        }
        val decoded = decodePayloadUncached(encoded)
        if (decoded.corruptPayload == null) {
            decodeCache = CachedDecode(encoded, decoded)
        }
        return decoded
    }

    private fun decodePayloadUncached(encoded: String): Decoded {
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
        fun migrated(settings: AppSettings): AppSettings {
            // Bound stored search history on decode so a payload
            // written by any build cannot grow settings without limit.
            val bounded = if (
                settings.searchHistory.size > LoadCaps.MAX_SEARCH_HISTORY_ENTRIES
            ) {
                settings.copy(
                    searchHistory = settings.searchHistory
                        .take(LoadCaps.MAX_SEARCH_HISTORY_ENTRIES),
                )
            } else {
                settings
            }
            return if (preOnboarding) {
                bounded.copy(
                    onboardingVersion = ONBOARDING_CURRENT_VERSION,
                    firstRunComplete = true,
                )
            } else {
                bounded
            }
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
     * Preserves the stored payload verbatim before a write rewrites
     * an older format in the current envelope, once per source
     * version. The snapshot is never replaced by a later rewrite of
     * the same migration, so an update that misreads old settings
     * still has the original bytes to recover from. Payloads already
     * in the current format and undecodable payloads (handled by
     * [preserveCorrupt]) are not snapshotted.
     */
    private fun preservePreMigrationSnapshot(preferences: MutablePreferences) {
        val encoded = preferences[settingsKey] ?: return
        // Never retain a legacy payload that still carries plaintext
        // secrets; the atomic rewrite encrypts it instead.
        if (SecretProtection.jsonHasPlaintextSecrets(encoded)) return
        if (decodePayload(encoded).corruptPayload != null) return
        val root = runCatching { json.parseToJsonElement(encoded).jsonObject }
            .getOrNull() ?: return
        val payloadVersion = if (root.containsKey("settings") &&
            root.containsKey("version")
        ) {
            root["version"]?.jsonPrimitive?.intOrNull ?: return
        } else {
            LEGACY_VERSION
        }
        if (!shouldSnapshotBeforeMigration(
                payloadVersion = payloadVersion,
                existingSnapshotVersion = preferences[preMigrationVersionKey],
                currentVersion = CURRENT_VERSION,
            )
        ) {
            return
        }
        preferences[preMigrationKey] = encoded
        preferences[preMigrationVersionKey] = payloadVersion
        preferences[preMigrationAtKey] = System.currentTimeMillis()
    }

    /**
     * Stores the corrupt payload under the backup key (once; an earlier
     * preserved payload is never replaced by a later one) and flags the
     * recovery state. Called inside the same edit that writes new
     * settings, so the original can never be lost by an update.
     */
    private fun preserveCorrupt(preferences: MutablePreferences, decoded: Decoded) {
        val payload = decoded.corruptPayload ?: return
        // The user already discarded this exact payload; a later
        // write must not preserve or surface it again.
        if (payload == dismissedPayload) return
        dismissedPayload = null
        if (preferences[corruptKey] == null) {
            preferences[corruptKey] = payload
            preferences[corruptAtKey] = System.currentTimeMillis()
        }
        _recoveryState.value = SettingsRecoveryState.Corrupt(
            preservedAtMillis = preferences[corruptAtKey] ?: System.currentTimeMillis(),
            payloadBytes = (preferences[corruptKey] ?: payload)
                .toByteArray(Charsets.UTF_8).size,
            salvaged = decoded.salvaged,
            kind = SettingsRecoveryState.Corrupt.Kind.PAYLOAD,
        )
    }

    companion object {
        /**
         * Copies an unreadable settings file aside before it is
         * replaced, returning the preserved copy. An earlier preserved
         * copy is never overwritten; each incident gets a
         * timestamped name, identical bytes are not copied twice, and
         * at most [MAX_QUARANTINE_FILES] copies are kept so repeated
         * failures cannot fill the directory. The incident is
         * recorded before copying, so it is surfaced even when the
         * copy fails. Returns null when there is nothing to preserve
         * or the copy fails.
         */
        fun quarantineCorruptFile(
            datastoreDir: File,
            nowMillis: Long = System.currentTimeMillis(),
        ): File? {
            val source = File(
                datastoreDir,
                "$SETTINGS_DATASTORE_NAME.preferences_pb",
            )
            if (!source.isFile) return null
            corruptFileSeen = CorruptFileSeen(
                datastoreDirPath = datastoreDir.absolutePath,
                atMillis = nowMillis,
                fileBytes = source.length(),
            )
            val existing = listQuarantineFiles(datastoreDir)
            existing.firstOrNull { sameContent(it, source) }?.let { duplicate ->
                pruneQuarantineFiles(datastoreDir, keep = duplicate)
                return duplicate
            }
            // Always timestamped: reusing a fixed name after pruning
            // would make the newest copy look like the oldest.
            var target = File(
                datastoreDir,
                "$SETTINGS_DATASTORE_NAME.corrupt-$nowMillis.preferences_pb",
            )
            var suffix = 1
            while (target.exists()) {
                target = File(
                    datastoreDir,
                    "$SETTINGS_DATASTORE_NAME.corrupt-$nowMillis-$suffix" +
                        ".preferences_pb",
                )
                suffix++
            }
            val staging = File(target.path + ".tmp")
            val preserved = runCatching {
                source.copyTo(staging, overwrite = true)
                check(staging.renameTo(target)) {
                    "Could not preserve the corrupt settings file."
                }
                target
            }.getOrElse {
                staging.delete()
                null
            }
            if (preserved != null) {
                pruneQuarantineFiles(datastoreDir, keep = preserved)
            }
            return preserved
        }

        private fun sameContent(first: File, second: File): Boolean {
            if (first.length() != second.length()) return false
            if (first.length() > MAX_DEDUPE_BYTES) return false
            return runCatching {
                first.readBytes().contentEquals(second.readBytes())
            }.getOrDefault(false)
        }

        private fun pruneQuarantineFiles(datastoreDir: File, keep: File) {
            val files = listQuarantineFiles(datastoreDir)
            var excess = files.size - MAX_QUARANTINE_FILES
            for (file in files) {
                if (excess <= 0) break
                if (file == keep) continue
                if (file.delete()) excess--
            }
        }

        const val MAX_QUARANTINE_FILES = 3

        private const val MAX_DEDUPE_BYTES = 16L * 1024 * 1024

        const val CURRENT_VERSION = 2

        /** Bare settings object written before the versioned envelope. */
        const val LEGACY_VERSION = 1
    }
}
