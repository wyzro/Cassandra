package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.hasSecrets
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.ONBOARDING_CURRENT_VERSION
import com.wyzro.cassandra.core.util.Arguments
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CassandraBackup(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long,
    val settings: AppSettings,
    val templates: List<BackupTemplate> = emptyList(),
    val observedSources: List<BackupObservedSource> = emptyList(),
)

@Serializable
data class BackupTemplate(
    val name: String,
    val arguments: String,
    val optionsJson: String = "",
)

@Serializable
data class BackupObservedSource(
    val label: String,
    val url: String,
    val optionsJson: String,
    val destinationUri: String = "",
    val enabled: Boolean = true,
    val intervalMinutes: Long = 360,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
)

/**
 * Backups never carry secret option values or search history: proxy
 * credentials, tokens, headers, custom arguments, and similar fields are
 * blanked, the external PO token provider is disabled with its address
 * removed, and template
 * arguments are omitted entirely. They must be entered again after a
 * restore. Options that cannot be decoded are dropped rather than exported
 * raw.
 */
fun CassandraBackup.redactedForExport(json: Json): CassandraBackup {
    fun redactedOptionsJson(optionsJson: String): String {
        if (optionsJson.isBlank()) return ""
        val options = runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson)
        }.getOrNull() ?: return ""
        return json.encodeToString(options.withoutSecrets())
    }
    return copy(
        settings = settings.copy(
            defaultOptions = settings.defaultOptions.withoutSecrets(),
            searchHistory = emptyList(),
            potProviderEnabled = false,
            potProviderBaseUrl = "",
            automationEnabled = false,
            automationToken = "",
        ),
        templates = templates.map { template ->
            template.copy(arguments = "", optionsJson = redactedOptionsJson(template.optionsJson))
        },
        observedSources = observedSources.map { source ->
            source.copy(optionsJson = redactedOptionsJson(source.optionsJson))
        },
    )
}

fun CassandraBackup.containsSecrets(json: Json): Boolean {
    fun optionsHaveSecrets(optionsJson: String): Boolean {
        if (optionsJson.isBlank()) return false
        return runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson).hasSecrets()
        }.getOrDefault(false)
    }
    return settings.defaultOptions.hasSecrets() ||
        settings.automationEnabled ||
        settings.automationToken.isNotBlank() ||
        settings.potProviderEnabled ||
        settings.potProviderBaseUrl.isNotBlank() ||
        templates.any { it.arguments.isNotBlank() || optionsHaveSecrets(it.optionsJson) } ||
        observedSources.any { optionsHaveSecrets(it.optionsJson) }
}

data class BackupImportResult(
    val skipped: List<String>,
    val adjustedSettings: Boolean,
    val migratedSecrets: Boolean,
)

/**
 * Backup export/import against repository seams. Settings, template, and
 * observed-source options use the flat-compatible [DownloadOptions] /
 * [AppSettings] JSON, so backups written by older builds import unchanged
 * and new exports stay readable by them.
 */
class BackupManager(
    private val settings: SettingsRepository,
    private val templates: TemplateRepository,
    private val observedSources: ObservedSourceRepository,
    private val json: Json,
) {
    suspend fun export(): String {
        val backup = CassandraBackup(
            exportedAtMillis = System.currentTimeMillis(),
            settings = settings.current(),
            templates = templates.getAll().map { template ->
                BackupTemplate(
                    name = template.name,
                    arguments = template.arguments,
                    optionsJson = template.options?.let { json.encodeToString(it) }.orEmpty(),
                )
            },
            observedSources = observedSources.getAll().map { source ->
                BackupObservedSource(
                    label = source.label,
                    url = source.url,
                    optionsJson = source.options?.let { json.encodeToString(it) }.orEmpty(),
                    destinationUri = source.destinationUri,
                    enabled = source.enabled,
                    intervalMinutes = source.intervalMinutes,
                    wifiOnly = source.wifiOnly,
                    chargingOnly = source.chargingOnly,
                )
            },
        )
        return json.encodeToString(backup.redactedForExport(json))
    }

    suspend fun import(
        text: String,
        defaultTemplateName: String,
        defaultObservedSourceName: String,
    ): BackupImportResult {
        val backup = json.decodeFromString<CassandraBackup>(text)
        require(backup.schemaVersion == 1) { "Unsupported backup version." }
        val skipped = mutableListOf<String>()
        var adjustedSettings = false
        val migratedSecrets = backup.containsSecrets(json)
        // A restored backup belongs to an existing user: never enable a
        // PO token provider from a file, and never replay onboarding.
        val importedSettings = backup.settings.copy(
            searchHistory = emptyList(),
            potProviderEnabled = false,
            potProviderBaseUrl = "",
            automationEnabled = false,
            automationToken = "",
            onboardingVersion = maxOf(
                backup.settings.onboardingVersion,
                ONBOARDING_CURRENT_VERSION,
            ),
            firstRunComplete = true,
        )
        val restoredSettings = if (
            Arguments.validateOptions(importedSettings.defaultOptions) == null
        ) {
            importedSettings
        } else {
            adjustedSettings = true
            importedSettings.copy(
                defaultOptions = importedSettings.defaultOptions.copy(
                    customArguments = "",
                    customCommand = "",
                    extractorArguments = "",
                    poToken = "",
                    jsRuntime = "quickjs",
                    filenameTemplate = DownloadOptions().filenameTemplate,
                ),
            )
        }
        settings.replace(restoredSettings)
        backup.templates.forEach { template ->
            val templateOptions = template.optionsJson
                .takeIf { it.isNotBlank() }
                ?.let {
                    runCatching {
                        json.decodeFromString<DownloadOptions>(it)
                    }.getOrNull()
                }
            val valid = Arguments.validateCustomArgumentText(template.arguments) == null &&
                (template.optionsJson.isBlank() || templateOptions != null) &&
                (templateOptions == null ||
                    Arguments.validateOptions(templateOptions) == null)
            if (!valid) {
                skipped += template.name.ifBlank { defaultTemplateName }
                return@forEach
            }
            templates.save(
                id = null,
                name = template.name,
                arguments = template.arguments,
                options = templateOptions,
            )
        }
        backup.observedSources.forEach { source ->
            val sourceOptions = runCatching {
                json.decodeFromString<DownloadOptions>(source.optionsJson)
            }.getOrNull()
            if (sourceOptions == null ||
                Arguments.validateOptions(sourceOptions) != null
            ) {
                skipped += source.label.ifBlank { defaultObservedSourceName }
                return@forEach
            }
            observedSources.save(
                id = null,
                label = source.label,
                url = source.url,
                options = sourceOptions,
                destinationUri = source.destinationUri,
                intervalMinutes = source.intervalMinutes,
                wifiOnly = source.wifiOnly,
                chargingOnly = source.chargingOnly,
                enabled = source.enabled,
            )
        }
        return BackupImportResult(skipped, adjustedSettings, migratedSecrets)
    }
}
