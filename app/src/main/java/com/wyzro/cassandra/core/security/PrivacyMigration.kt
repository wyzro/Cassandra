package com.wyzro.cassandra.core.security

import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.terminalTaskStatuses
import com.wyzro.cassandra.core.settings.SettingsStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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
 */
class PrivacyMigration(
    private val database: CassandraDatabase,
    private val settingsStore: SettingsStore,
    private val json: Json,
) {
    suspend fun run() {
        runCatching { settingsStore.migratePlaintextSecrets() }
        runCatching { migrateTasks() }
        runCatching { migrateTemplates() }
        runCatching { migrateObservedSources() }
    }

    private suspend fun migrateTasks() {
        database.downloadTasks().deleteIncognitoLogs()
        database.downloadTasks().getAll().forEach { task ->
            runCatching {
                val terminal = task.status in terminalTaskStatuses.map { it.name }
                val spec = runCatching {
                    json.decodeFromString<DownloadSpec>(task.specJson)
                }.getOrNull()
                val needsScrub = task.incognito && (
                    task.title.isNotEmpty() ||
                        task.thumbnailUrl.isNotEmpty() ||
                        task.extractor.isNotEmpty() ||
                        task.mediaId.isNotEmpty() ||
                        task.parentId != null ||
                        (terminal && (task.url.isNotEmpty() || task.outputName.isNotEmpty())) ||
                        (spec != null && spec != spec.copy(incognito = true)
                            .scrubbedForIncognito(terminal))
                    )
                if (!needsScrub && !SecretVault.jsonHasPlaintextSecrets(task.specJson)) {
                    return@runCatching
                }
                if (spec == null) return@runCatching
                val persisted = spec.copy(incognito = task.incognito || spec.incognito)
                    .scrubbedForIncognito(terminal)
                val scrubbed = task.withIncognitoScrub(json.encodeToString(persisted), terminal)
                database.downloadTasks().updateSpecIfUnchanged(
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
            }
        }
    }

    private suspend fun migrateTemplates() {
        database.commandTemplates().getAll().forEach { template ->
            runCatching {
                val argumentsPlaintext = SecretVault.hasPlaintext(template.arguments)
                val optionsPlaintext = template.optionsJson.isNotBlank() &&
                    SecretVault.jsonHasPlaintextSecrets(template.optionsJson)
                if (!argumentsPlaintext && !optionsPlaintext) return@runCatching
                val optionsJson = if (template.optionsJson.isBlank()) {
                    template.optionsJson
                } else {
                    val options = runCatching {
                        json.decodeFromString<DownloadOptions>(template.optionsJson)
                    }.getOrNull() ?: return@runCatching
                    json.encodeToString(options)
                }
                database.commandTemplates().updateSecretsIfUnchanged(
                    id = template.id,
                    oldArguments = template.arguments,
                    oldOptionsJson = template.optionsJson,
                    arguments = if (argumentsPlaintext) {
                        SecretVault.protect(SecretVault.TEMPLATE_ARGUMENTS_FIELD, template.arguments)
                    } else {
                        template.arguments
                    },
                    optionsJson = optionsJson,
                )
            }
        }
    }

    private suspend fun migrateObservedSources() {
        database.observedSources().getAll().forEach { source ->
            runCatching {
                if (!SecretVault.jsonHasPlaintextSecrets(source.optionsJson)) return@runCatching
                val options = runCatching {
                    json.decodeFromString<DownloadOptions>(source.optionsJson)
                }.getOrNull() ?: return@runCatching
                database.observedSources().updateOptionsIfUnchanged(
                    id = source.id,
                    oldOptionsJson = source.optionsJson,
                    optionsJson = json.encodeToString(options),
                )
            }
        }
    }
}
