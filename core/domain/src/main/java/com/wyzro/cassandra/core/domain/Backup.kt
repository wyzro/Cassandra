package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.hasSecrets
import com.wyzro.cassandra.core.model.withNumericRangesClamped
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.ONBOARDING_CURRENT_VERSION
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

/**
 * Destination URIs from a backup file must be SAF tree URIs. Anything
 * else (plain paths, web schemes, malformed values) is cleared so the
 * default destination applies instead of writing to an arbitrary URI.
 * Permission checks still happen at publish time in the data layer.
 */
private fun sanitizedTreeUri(uri: String): String {
    if (uri.isEmpty()) return uri
    val valid = runCatching {
        val parsed = java.net.URI(uri)
        val path = parsed.rawPath.orEmpty()
        parsed.scheme.equals("content", ignoreCase = true) &&
            !parsed.authority.isNullOrBlank() &&
            (path.startsWith("/tree/") || "/tree/" in path) &&
            path.substringAfter("/tree/").isNotBlank()
    }.getOrDefault(false)
    return if (valid) uri else ""
}

data class BackupImportResult(
    val skipped: List<String>,
    val adjustedSettings: Boolean,
    val migratedSecrets: Boolean,
)

/** Size limits for imported backups; exports stay well below all of them. */
object BackupLimits {
    const val MAX_BYTES = 4 * 1024 * 1024
    const val MAX_TEMPLATES = 500
    const val MAX_OBSERVED_SOURCES = 500
    const val MAX_NAME_LENGTH = 200
    const val MAX_ARGUMENTS_LENGTH = 32 * 1024
    const val MAX_OPTIONS_JSON_LENGTH = 64 * 1024
    const val MAX_URL_LENGTH = 4 * 1024
    const val MAX_URI_LENGTH = 4 * 1024
    const val MAX_LABEL_LENGTH = 200
    const val MAX_SHORT_FIELD_LENGTH = 64
    const val MAX_SETTINGS_JSON_LENGTH = 128 * 1024
    const val MIN_INTERVAL_MINUTES = 15L
    const val MAX_INTERVAL_MINUTES = 365L * 24 * 60
}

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
    // Imports run one at a time: overlapping imports would race the
    // existing-item checks and each other's rollback.
    private val importMutex = Mutex()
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

    /**
     * Imports a backup in two phases: the whole file is decoded and
     * validated first, and only then is anything written. Templates and
     * observed sources are written before settings. If any write fails
     * or the import is cancelled, everything written so far is rolled
     * back and the previous settings are restored, so a failed import
     * never leaves a half-restored state behind. Imported items get IDs
     * derived from their content and items that already exist unchanged
     * are not saved again, so retrying the same file never duplicates
     * them. An existing item with the same ID but different content is
     * never overwritten; the imported copy is reported as skipped.
     */
    suspend fun import(
        text: String,
        defaultTemplateName: String,
        defaultObservedSourceName: String,
    ): BackupImportResult = importMutex.withLock {
        importLocked(text, defaultTemplateName, defaultObservedSourceName)
    }

    // The broad catch below is the rollback path: every failure,
    // cancellation included, must undo the partial import.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun importLocked(
        text: String,
        defaultTemplateName: String,
        defaultObservedSourceName: String,
    ): BackupImportResult {
        require(text.length <= BackupLimits.MAX_BYTES &&
            text.toByteArray(Charsets.UTF_8).size <= BackupLimits.MAX_BYTES) {
            "Backup file is too large."
        }
        val backup = json.decodeFromString<CassandraBackup>(text)
        require(backup.schemaVersion == 1) { "Unsupported backup version." }
        require(backup.templates.size <= BackupLimits.MAX_TEMPLATES) {
            "Backup has too many templates."
        }
        require(backup.observedSources.size <= BackupLimits.MAX_OBSERVED_SOURCES) {
            "Backup has too many observed sources."
        }
        validateSettingsFields(backup.settings)
        val migratedSecrets = backup.containsSecrets(json)
        val skipped = mutableListOf<String>()

        // A restored backup belongs to an existing user: never enable a
        // PO token provider from a file, and never replay onboarding.
        // Secret and network-routing options are stripped on import,
        // matching export redaction, so a file cannot silently activate
        // an attacker-controlled proxy, headers, or API endpoints.
        var adjustedSettings = false
        val sanitizedDestination = sanitizedTreeUri(backup.settings.destinationUri)
        val sanitizedVideoDestination =
            sanitizedTreeUri(backup.settings.videoDestinationUri)
        val sanitizedAudioDestination =
            sanitizedTreeUri(backup.settings.audioDestinationUri)
        if (sanitizedDestination != backup.settings.destinationUri ||
            sanitizedVideoDestination != backup.settings.videoDestinationUri ||
            sanitizedAudioDestination != backup.settings.audioDestinationUri
        ) {
            adjustedSettings = true
        }
        val importedSettings = backup.settings.copy(
            searchHistory = emptyList(),
            potProviderEnabled = false,
            potProviderBaseUrl = "",
            automationEnabled = false,
            automationToken = "",
            defaultOptions = backup.settings.defaultOptions.withoutSecrets(),
            destinationUri = sanitizedDestination,
            videoDestinationUri = sanitizedVideoDestination,
            audioDestinationUri = sanitizedAudioDestination,
            onboardingVersion = maxOf(
                backup.settings.onboardingVersion,
                ONBOARDING_CURRENT_VERSION,
            ),
            firstRunComplete = true,
        )
        val boundedSettings = importedSettings.copy(
            maxConcurrentDownloads =
                importedSettings.maxConcurrentDownloads.coerceIn(1, 5),
            maxAutoRetries = importedSettings.maxAutoRetries.coerceIn(0, 10),
            historyLimit = importedSettings.historyLimit
                .coerceIn(0, LoadCaps.MAX_HISTORY_LIMIT),
            logRetentionDays = importedSettings.logRetentionDays
                .coerceIn(0, LoadCaps.MAX_LOG_RETENTION_DAYS),
            storageBudgetGb = importedSettings.storageBudgetGb.coerceIn(0, 100_000),
            retentionDays = importedSettings.retentionDays.coerceIn(0, 3_650),
            heavyThresholdMb = importedSettings.heavyThresholdMb.coerceIn(1, 1_000_000),
            engineLastCheckedMillis =
                importedSettings.engineLastCheckedMillis.coerceAtLeast(0),
            engineLastUpdatedMillis =
                importedSettings.engineLastUpdatedMillis.coerceAtLeast(0),
            // A backup from an older build may carry numeric options
            // outside today's form ranges; clamp them like the other
            // bounded settings instead of refusing the restore.
            defaultOptions =
                importedSettings.defaultOptions.withNumericRangesClamped(),
        )
        if (boundedSettings != importedSettings) adjustedSettings = true
        val restoredSettings = if (
            Arguments.validateOptions(boundedSettings.defaultOptions) == null
        ) {
            boundedSettings
        } else {
            adjustedSettings = true
            boundedSettings.copy(
                defaultOptions = boundedSettings.defaultOptions.copy(
                    customArguments = "",
                    customCommand = "",
                    extractorArguments = "",
                    poToken = "",
                    proxy = "",
                    httpHeaders = "",
                    referer = "",
                    sponsorBlockApi = "",
                    sourceAddress = "",
                    jsRuntime = "quickjs",
                    filenameTemplate = DownloadOptions().filenameTemplate,
                ),
            )
        }
        require(
            json.encodeToString(restoredSettings).length <=
                BackupLimits.MAX_SETTINGS_JSON_LENGTH,
        ) { "Backup settings are too large." }

        val preparedTemplates = backup.templates.mapNotNull { template ->
            val prepared = prepareTemplate(template)
            if (prepared == null) {
                skipped += template.name.take(BackupLimits.MAX_NAME_LENGTH)
                    .ifBlank { defaultTemplateName }
            }
            prepared
        }.distinctBy { it.id }
        val preparedSources = backup.observedSources.mapNotNull { source ->
            val prepared = prepareObservedSource(source)
            if (prepared == null) {
                skipped += source.label.take(BackupLimits.MAX_NAME_LENGTH)
                    .ifBlank { defaultObservedSourceName }
            }
            prepared
        }.distinctBy { it.id }

        val existingTemplates = templates.getAll()
        val existingSources = observedSources.getAll()
        val previousSettings = settings.current()
        // Rollback journal: items this import is about to write,
        // recorded before each write so a write that fails after
        // landing is still undone. Only newly added items are written
        // (existing items are never overwritten), so rollback is a
        // delete, applied only while the stored item still matches
        // what this import wrote.
        val appliedTemplates = mutableListOf<PreparedTemplate>()
        val appliedSources = mutableListOf<PreparedObservedSource>()
        var settingsReplaceAttempted = false
        try {
            currentCoroutineContext().ensureActive()
            preparedTemplates.forEach { template ->
                currentCoroutineContext().ensureActive()
                val alreadyPresent = existingTemplates.any { existing ->
                    existing.name == template.name &&
                        existing.arguments == template.arguments &&
                        existing.options == template.options
                }
                if (alreadyPresent) return@forEach
                if (existingTemplates.any { it.id == template.id }) {
                    skipped += template.name
                        .take(BackupLimits.MAX_NAME_LENGTH)
                        .ifBlank { defaultTemplateName }
                    return@forEach
                }
                appliedTemplates += template
                templates.save(
                    id = template.id,
                    name = template.name,
                    arguments = template.arguments,
                    options = template.options,
                )
            }
            preparedSources.forEach { source ->
                currentCoroutineContext().ensureActive()
                val alreadyPresent = existingSources.any { existing ->
                    existing.label == source.label &&
                        existing.url == source.url &&
                        existing.options == source.options &&
                        existing.destinationUri == source.destinationUri &&
                        existing.intervalMinutes == source.intervalMinutes &&
                        existing.wifiOnly == source.wifiOnly &&
                        existing.chargingOnly == source.chargingOnly &&
                        existing.enabled == source.enabled
                }
                if (alreadyPresent) return@forEach
                if (existingSources.any { it.id == source.id }) {
                    skipped += source.label
                        .take(BackupLimits.MAX_NAME_LENGTH)
                        .ifBlank { defaultObservedSourceName }
                    return@forEach
                }
                appliedSources += source
                observedSources.save(
                    id = source.id,
                    label = source.label,
                    url = source.url,
                    options = source.options,
                    destinationUri = source.destinationUri,
                    intervalMinutes = source.intervalMinutes,
                    wifiOnly = source.wifiOnly,
                    chargingOnly = source.chargingOnly,
                    enabled = source.enabled,
                )
            }
            currentCoroutineContext().ensureActive()
            settingsReplaceAttempted = true
            settings.replace(restoredSettings)
        } catch (error: Exception) {
            // Roll back even when the import was cancelled
            // (CancellationException included); the original error is
            // always the one reported.
            withContext(NonCancellable) {
                if (settingsReplaceAttempted) {
                    // Restore only when the imported settings actually
                    // landed, checked and written atomically so a
                    // newer concurrent change is never overwritten.
                    rollbackStep(error) {
                        settings.restoreIfCurrent(
                            expected = restoredSettings,
                            restored = previousSettings,
                        )
                    }
                }
                // Delete only items still identical to what this
                // import wrote; an item edited since is the user's
                // now and stays.
                if (appliedSources.isNotEmpty()) {
                    rollbackStep(error) {
                        val current = observedSources.getAll()
                        appliedSources.asReversed().forEach { applied ->
                            val stored = current.firstOrNull { it.id == applied.id }
                            if (stored != null &&
                                stored.label == applied.label &&
                                stored.url == applied.url &&
                                stored.options == applied.options &&
                                stored.destinationUri == applied.destinationUri &&
                                stored.intervalMinutes == applied.intervalMinutes &&
                                stored.wifiOnly == applied.wifiOnly &&
                                stored.chargingOnly == applied.chargingOnly &&
                                stored.enabled == applied.enabled
                            ) {
                                observedSources.delete(applied.id)
                            }
                        }
                    }
                }
                if (appliedTemplates.isNotEmpty()) {
                    rollbackStep(error) {
                        val current = templates.getAll()
                        appliedTemplates.asReversed().forEach { applied ->
                            val stored = current.firstOrNull { it.id == applied.id }
                            if (stored != null &&
                                stored.name == applied.name &&
                                stored.arguments == applied.arguments &&
                                stored.options == applied.options
                            ) {
                                templates.delete(applied.id)
                            }
                        }
                    }
                }
            }
            throw error
        }
        return BackupImportResult(skipped, adjustedSettings, migratedSecrets)
    }

    /** Runs one rollback step, keeping its failure as suppressed. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun rollbackStep(error: Exception, step: suspend () -> Unit) {
        try {
            step()
        } catch (rollbackError: Exception) {
            error.addSuppressed(rollbackError)
        }
    }

    private fun validateSettingsFields(settings: AppSettings) {
        val uris = listOf(
            settings.destinationUri,
            settings.videoDestinationUri,
            settings.audioDestinationUri,
        )
        val labels = listOf(
            settings.destinationLabel,
            settings.videoDestinationLabel,
            settings.audioDestinationLabel,
        )
        val shortFields = listOf(
            settings.engineVersion,
            settings.quickDownloadPreset,
            settings.lastSearchSource,
        )
        require(uris.all { it.length <= BackupLimits.MAX_URI_LENGTH }) {
            "Backup settings are too large."
        }
        require(labels.all { it.length <= BackupLimits.MAX_LABEL_LENGTH }) {
            "Backup settings are too large."
        }
        require(shortFields.all { it.length <= BackupLimits.MAX_SHORT_FIELD_LENGTH }) {
            "Backup settings are too large."
        }
    }

    private data class PreparedTemplate(
        val id: String,
        val name: String,
        val arguments: String,
        val options: DownloadOptions?,
    )

    private fun prepareTemplate(template: BackupTemplate): PreparedTemplate? {
        if (template.name.length > BackupLimits.MAX_NAME_LENGTH ||
            template.arguments.length > BackupLimits.MAX_ARGUMENTS_LENGTH ||
            template.optionsJson.length > BackupLimits.MAX_OPTIONS_JSON_LENGTH
        ) {
            return null
        }
        val options = template.optionsJson
            .takeIf { it.isNotBlank() }
            ?.let {
                runCatching { json.decodeFromString<DownloadOptions>(it) }.getOrNull()
            }
        // Template arguments and secret options are stripped on
        // import, matching export redaction.
        val strippedOptions = options?.withoutSecrets()
        val valid = Arguments.validateCustomArgumentText(template.arguments) == null &&
            (template.optionsJson.isBlank() || options != null) &&
            (strippedOptions == null || Arguments.validateOptions(strippedOptions) == null)
        if (!valid) return null
        return PreparedTemplate(
            id = contentId(
                "template",
                template.name,
                "",
                strippedOptions?.let { json.encodeToString(it) }.orEmpty(),
            ),
            name = template.name,
            arguments = "",
            options = strippedOptions,
        )
    }

    private data class PreparedObservedSource(
        val id: String,
        val label: String,
        val url: String,
        val options: DownloadOptions,
        val destinationUri: String,
        val intervalMinutes: Long,
        val wifiOnly: Boolean,
        val chargingOnly: Boolean,
        val enabled: Boolean,
    )

    private fun prepareObservedSource(
        source: BackupObservedSource,
    ): PreparedObservedSource? {
        if (source.label.length > BackupLimits.MAX_NAME_LENGTH ||
            source.url.isBlank() ||
            source.url.length > BackupLimits.MAX_URL_LENGTH ||
            source.optionsJson.length > BackupLimits.MAX_OPTIONS_JSON_LENGTH ||
            source.destinationUri.length > BackupLimits.MAX_URI_LENGTH
        ) {
            return null
        }
        // The URL reaches yt-dlp as a bare argv token during periodic
        // probes; only a strict http(s) web address may pass.
        if (!Urls.isSafeWebUrl(source.url)) return null
        val options = runCatching {
            json.decodeFromString<DownloadOptions>(source.optionsJson)
        }.getOrNull()?.withoutSecrets() ?: return null
        if (Arguments.validateOptions(options) != null) return null
        val sanitizedDestination = sanitizedTreeUri(source.destinationUri)
        val intervalMinutes = source.intervalMinutes.coerceIn(
            BackupLimits.MIN_INTERVAL_MINUTES,
            BackupLimits.MAX_INTERVAL_MINUTES,
        )
        return PreparedObservedSource(
            id = contentId(
                "observed-source",
                source.label,
                source.url,
                json.encodeToString(options),
                sanitizedDestination,
                intervalMinutes.toString(),
                source.wifiOnly.toString(),
                source.chargingOnly.toString(),
                source.enabled.toString(),
            ),
            label = source.label,
            url = source.url,
            options = options,
            destinationUri = sanitizedDestination,
            intervalMinutes = intervalMinutes,
            wifiOnly = source.wifiOnly,
            chargingOnly = source.chargingOnly,
            enabled = source.enabled,
        )
    }

    /** Stable ID for imported content, so a retry upserts instead of duplicating. */
    private fun contentId(kind: String, vararg fields: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(kind.toByteArray(Charsets.UTF_8))
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(bytes.size.toString().toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(bytes)
        }
        val hash = digest.digest()
        hash[6] = (hash[6].toInt() and 0x0f or 0x50).toByte()
        hash[8] = (hash[8].toInt() and 0x3f or 0x80).toByte()
        var mostSignificant = 0L
        var leastSignificant = 0L
        for (index in 0 until 8) {
            mostSignificant = mostSignificant shl 8 or (hash[index].toLong() and 0xff)
            leastSignificant = leastSignificant shl 8 or (hash[index + 8].toLong() and 0xff)
        }
        return UUID(mostSignificant, leastSignificant).toString()
    }
}
