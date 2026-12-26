package com.wyzro.cassandra.core.security

import android.content.Context
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.terminalTaskStatuses
import com.wyzro.cassandra.core.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persisted record of the last completed [PrivacyMigration] version. */
interface PrivacyMigrationFlagStore {
    suspend fun completedVersion(): Int
    suspend fun markCompleted(version: Int)
}

class SharedPreferencesPrivacyMigrationFlagStore(context: Context) :
    PrivacyMigrationFlagStore {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override suspend fun completedVersion(): Int =
        preferences.getInt(KEY_COMPLETED_VERSION, 0)

    override suspend fun markCompleted(version: Int) {
        preferences.edit().putInt(KEY_COMPLETED_VERSION, version).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "cassandra_privacy"
        const val KEY_COMPLETED_VERSION = "privacy_migration_completed_version"
    }
}

internal fun shouldRunPrivacyMigration(completedVersion: Int, currentVersion: Int): Boolean =
    completedVersion < currentVersion

/**
 * One pass at startup that brings rows written by older versions in line with
 * the current privacy rules:
 *
 * - plaintext secret options in task specs, templates, observed sources, and
 *   settings are re-encoded in encrypted form;
 * - incognito tasks lose persisted title, thumbnail, extractor, media ID,
 *   and playlist metadata, and terminal incognito tasks also lose the URL.
 *
 * A row is only replaced after its replacement has been produced, guarded by
 * a compare-and-swap on the old value so a concurrent download write is never
 * clobbered. Rows that cannot be decoded or encrypted are left untouched and
 * retried on the next startup instead of being discarded.
 *
 * Once a pass finishes without failures, its version is recorded in
 * [flagStore] and later startups skip the scan. Bump [CURRENT_VERSION]
 * whenever the rules change so rows written before the change are revisited.
 * Incognito logs are still cleared on every startup, since new incognito
 * tasks keep producing them.
 */
class PrivacyMigration(
    private val database: CassandraDatabase,
    private val settingsStore: SettingsStore,
    private val json: Json,
    private val secretVault: SecretVault,
    private val flagStore: PrivacyMigrationFlagStore? = null,
) {
    suspend fun run() {
        attemptUnit { database.downloadTasks().deleteIncognitoLogs() }
        val completedVersion = flagStore?.let {
            runCatchingCancellable { it.completedVersion() }.getOrDefault(0)
        } ?: 0
        if (!shouldRunPrivacyMigration(completedVersion, CURRENT_VERSION)) return
        val settingsDone = attemptUnit { settingsStore.migratePlaintextSecrets() }
        val tasksDone = attempt { migrateTasks() }
        val templatesDone = attempt { migrateTemplates() }
        val sourcesDone = attempt { migrateObservedSources() }
        if (settingsDone && tasksDone && templatesDone && sourcesDone) {
            flagStore?.let { store ->
                attemptUnit { store.markCompleted(CURRENT_VERSION) }
            }
        }
    }

    private suspend fun migrateTasks(): Boolean {
        var complete = true
        var afterId = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = database.downloadTasks()
                .getPrivacyMigrationPage(afterId, CHUNK_SIZE)
            if (page.isEmpty()) break
            page.forEach { task ->
                if (!attempt { migrateTask(task) }) complete = false
            }
            afterId = page.last().id
            if (page.size < CHUNK_SIZE) break
        }
        return complete
    }

    private suspend fun migrateTask(
        task: DownloadTaskEntity,
    ): Boolean {
        val plaintextSecrets = hasPlaintextSecretMarkers(task.specJson) &&
            secretVault.jsonHasPlaintextSecrets(task.specJson)
        if (!task.incognito && !plaintextSecrets) return true
        val terminal = task.status in terminalTaskStatuses.map { it.name }
        val spec = runCatchingCancellable {
            json.decodeFromString<DownloadSpec>(task.specJson)
        }.getOrNull() ?: return false
        val needsScrub = task.incognito && (
            task.title.isNotEmpty() ||
                task.thumbnailUrl.isNotEmpty() ||
                task.extractor.isNotEmpty() ||
                task.mediaId.isNotEmpty() ||
                task.parentId != null ||
                (terminal && (task.url.isNotEmpty() || task.outputName.isNotEmpty())) ||
                spec != spec.copy(incognito = true).scrubbedForIncognito(terminal)
            )
        if (!needsScrub && !plaintextSecrets) return true
        val persisted = spec.copy(incognito = task.incognito || spec.incognito)
            .scrubbedForIncognito(terminal)
        val scrubbed = task.withIncognitoScrub(json.encodeToString(persisted), terminal)
        val updated = database.downloadTasks().updateSpecIfUnchanged(
            id = task.id,
            oldSpecJson = task.specJson,
            specJson = scrubbed.specJson,
            url = scrubbed.url,
            title = scrubbed.title,
            thumbnailUrl = scrubbed.thumbnailUrl,
            extractor = scrubbed.extractor,
            mediaId = scrubbed.mediaId,
            parentId = scrubbed.parentId,
            outputName = scrubbed.outputName,
        )
        return updated > 0
    }

    private suspend fun migrateTemplates(): Boolean {
        var complete = true
        var afterId = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = database.commandTemplates()
                .getPrivacyMigrationPage(afterId, CHUNK_SIZE)
            if (page.isEmpty()) break
            page.forEach { template ->
                if (!attempt { migrateTemplate(template) }) complete = false
            }
            afterId = page.last().id
            if (page.size < CHUNK_SIZE) break
        }
        return complete
    }

    private suspend fun migrateTemplate(
        template: CommandTemplateEntity,
    ): Boolean {
        val argumentsPlaintext = secretVault.hasPlaintext(template.arguments)
        val optionsPlaintext = template.optionsJson.isNotBlank() &&
            hasPlaintextSecretMarkers(template.optionsJson) &&
            secretVault.jsonHasPlaintextSecrets(template.optionsJson)
        if (!argumentsPlaintext && !optionsPlaintext) return true
        val optionsJson = if (!optionsPlaintext) {
            template.optionsJson
        } else {
            val options = runCatchingCancellable {
                json.decodeFromString<DownloadOptions>(template.optionsJson)
            }.getOrNull() ?: return false
            json.encodeToString(options)
        }
        val updated = database.commandTemplates().updateSecretsIfUnchanged(
            id = template.id,
            oldArguments = template.arguments,
            oldOptionsJson = template.optionsJson,
            arguments = if (argumentsPlaintext) {
                secretVault.protect(SecretVault.TEMPLATE_ARGUMENTS_FIELD, template.arguments)
            } else {
                template.arguments
            },
            optionsJson = optionsJson,
        )
        return updated > 0
    }

    private suspend fun migrateObservedSources(): Boolean {
        var complete = true
        var afterId = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = database.observedSources()
                .getPrivacyMigrationPage(afterId, CHUNK_SIZE)
            if (page.isEmpty()) break
            page.forEach { source ->
                if (!attempt { migrateObservedSource(source) }) complete = false
            }
            afterId = page.last().id
            if (page.size < CHUNK_SIZE) break
        }
        return complete
    }

    private suspend fun migrateObservedSource(
        source: ObservedSourceEntity,
    ): Boolean {
        if (!hasPlaintextSecretMarkers(source.optionsJson) ||
            !secretVault.jsonHasPlaintextSecrets(source.optionsJson)
        ) {
            return true
        }
        val options = runCatchingCancellable {
            json.decodeFromString<DownloadOptions>(source.optionsJson)
        }.getOrNull() ?: return false
        val updated = database.observedSources().updateOptionsIfUnchanged(
            id = source.id,
            oldOptionsJson = source.optionsJson,
            optionsJson = json.encodeToString(options),
        )
        return updated > 0
    }


    /** Runs [block], reporting failure instead of throwing; cancellation propagates. */
    private suspend fun attempt(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        false
    }

    private suspend fun attemptUnit(block: suspend () -> Unit): Boolean = attempt {
        block()
        true
    }

    companion object {
        const val CURRENT_VERSION = 2
        private const val CHUNK_SIZE = 200
    }
}

/** Like [runCatching], but cancellation is never swallowed. */
internal suspend inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    Result.failure(error)
}

/**
 * Cheap pre-check so rows without any secret field name are never parsed
 * or decoded. Unicode escapes are decoded first, so an escaped key such
 * as `"pr\u006fxy"` cannot slip past; rows that pass are still
 * confirmed by parsing the JSON.
 */
internal fun hasPlaintextSecretMarkers(encoded: String): Boolean {
    val decoded = if ("\\u" in encoded) {
        UNICODE_ESCAPE.replace(encoded) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
    } else {
        encoded
    }
    return SecretVault.secretOptionFields.any { field -> "\"$field\"" in decoded }
}

private val UNICODE_ESCAPE = Regex("\\\\u([0-9a-fA-F]{4})")
