package com.wyzro.cassandra.core.data

import android.content.Context
import android.net.ConnectivityManager
import androidx.core.net.toUri
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.engine.CommandBuilder
import com.wyzro.cassandra.core.engine.CommunityMetadata
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.LocalThumbnailStore
import com.wyzro.cassandra.core.engine.PotProviderPing
import com.wyzro.cassandra.core.engine.PotProviderUrl
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.update.AppUpdater
import com.wyzro.cassandra.core.util.DocumentTooLargeException
import com.wyzro.cassandra.core.util.LinkImportError
import com.wyzro.cassandra.core.util.LinkImportOutcome
import com.wyzro.cassandra.core.util.LinkImportParser
import com.wyzro.cassandra.core.util.sha256Hex
import com.wyzro.cassandra.worker.WorkScheduler
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsRepositoryAdapter(
    private val store: SettingsStore,
) : SettingsRepository {
    override val settings: Flow<AppSettings> = store.settings
    override val recoveryState = store.recoveryState
    override suspend fun current(): AppSettings = store.current()
    override suspend fun update(transform: (AppSettings) -> AppSettings) =
        store.update(transform)
    override suspend fun replace(settings: AppSettings) = store.replace(settings)
    override suspend fun restoreIfCurrent(
        expected: AppSettings,
        restored: AppSettings,
    ): Boolean = store.restoreIfCurrent(expected, restored)
    override suspend fun restoreCorruptSettings(): Boolean =
        store.restoreCorruptPayload()
    override suspend fun discardCorruptSettings() = store.discardCorruptPayload()
}

class TaskRepositoryAdapter(
    context: Context,
    private val database: CassandraDatabase,
    private val storagePublisher: StoragePublisher,
    private val json: Json,
    // Runs after the history snapshot, before rows are deleted.
    private val onHistorySnapshot: suspend () -> Unit = {},
) : TaskRepository {
    private val appContext = context.applicationContext

    override fun queueSummaries() = database.downloadTasks().observeQueueSummaries()
    override fun activeQueueSummaries() =
        database.downloadTasks().observeActiveQueueSummaries()
    override fun historySummaries() = database.downloadTasks().observeHistorySummaries()
    override fun recentSummaries() = database.downloadTasks().observeRecentSummaries()
    override fun taskListCounts() = database.downloadTasks().observeTaskListCounts()

    // Progress writes invalidate the whole task table, so every
    // query below reruns on each tick. Totals legitimately change
    // with progress, but the completed/failed subsets usually do
    // not: distinctUntilChanged keeps their previous list instances
    // alive, and downstream caches key on that identity instead of
    // rescanning unchanged rows.
    override fun storageProjection(): Flow<StorageProjection> = combine(
        database.downloadTasks().observeStorageTotals(),
        database.downloadTasks().observeDuplicateCandidates()
            .distinctUntilChanged(),
        database.downloadTasks().observeFailedTaskIds()
            .distinctUntilChanged(),
        database.downloadTasks().observeCompletedStorageRows()
            .distinctUntilChanged(),
        database.downloadTasks().observeMissingTaskIds()
            .distinctUntilChanged(),
    ) { totals, duplicateCandidates, failedIds, completedRows, missingIds ->
        StorageProjection(
            totals,
            duplicateCandidates,
            failedIds,
            completedRows,
            missingIds,
        )
    }.combine(
        database.downloadTasks().observeVisibleFailedTaskIds()
            .distinctUntilChanged(),
    ) { projection, visibleFailedIds ->
        projection.copy(visibleFailedIds = visibleFailedIds)
    }

    override suspend fun verifyStoredOutputs() =
        verifyStoredOutputs(database.downloadTasks(), storagePublisher)
    override fun activeCount() = database.downloadTasks().observeActiveCount()

    override fun observeTask(taskId: String): Flow<TaskDetailUi?> {
        // Progress emissions reuse the decoded spec; it is only
        // re-decoded when the stored JSON actually changes.
        var lastSpecJson: String? = null
        var lastSpec: DownloadSpec? = null
        return database.downloadTasks().observeById(taskId).map { task ->
            if (task == null) {
                lastSpecJson = null
                lastSpec = null
                null
            } else {
                if (task.specJson != lastSpecJson) {
                    lastSpecJson = task.specJson
                    lastSpec = runCatching {
                        json.decodeFromString<DownloadSpec>(task.specJson)
                    }.getOrNull()
                }
                task.toDetailUi(lastSpec)
            }
        }
    }

    override fun observeLogs(taskId: String): Flow<List<TaskLogUi>> =
        database.taskLogs().observeForTask(taskId).map { logs ->
            logs.map { TaskLogUi(it.id, it.taskId, it.level, it.message, it.createdAtMillis) }
        }

    override suspend fun protectedTaskIds(): Set<String> =
        database.downloadTasks().getProtectedTaskIds().toSet()

    override suspend fun provenanceJson(taskId: String): String {
        val task = database.downloadTasks().getById(taskId)
            ?: return "{\"error\": \"task not found\"}"
        val spec = runCatching {
            json.decodeFromString<DownloadSpec>(task.specJson)
        }.getOrNull()
        val checksum = withContext(Dispatchers.IO) {
            if (task.outputUri.isBlank()) {
                null
            } else {
                provenanceChecksum {
                    appContext.contentResolver
                        .openInputStream(task.outputUri.toUri())
                }
            }
        }
        val incognito = task.incognito
        return encodeProvenanceExport(
            ProvenanceExport(
                title = if (incognito) "" else task.title,
                sourceUrl = if (incognito) "" else task.url,
                extractor = if (incognito) "" else task.extractor,
                mediaId = if (incognito) "" else task.mediaId,
                uploader = if (incognito) "" else spec?.uploader.orEmpty(),
                durationSeconds = if (incognito) 0 else spec?.durationSeconds ?: 0,
                thumbnailUrl = if (incognito) "" else task.thumbnailUrl,
                mode = spec?.options?.mode?.name.orEmpty(),
                preset = spec?.options?.preset?.name.orEmpty(),
                captions = spec?.options?.writeSubtitles == true ||
                    spec?.options?.embedSubtitles == true,
                outputName = if (incognito) "" else task.outputName,
                outputMimeType = task.outputMimeType,
                outputSizeBytes = task.outputSizeBytes,
                sha256 = checksum,
                completedAtMillis = task.completedAtMillis,
            ),
        )
    }

    override suspend fun clearHistory() {
        val ids = database.downloadTasks().getHistoryIds()
        onHistorySnapshot()
        database.downloadTasks().clearHistory()
        // A history item retried between the snapshot and the delete
        // survives as a queued row; only remove files for rows that
        // are actually gone, never for a live task.
        val remaining = database.downloadTasks().getAllTaskIds().toSet()
        val thumbnails = LocalThumbnailStore(appContext)
        ids.filter { it !in remaining }.forEach {
            storagePublisher.deleteTaskFiles(it)
            thumbnails.delete(it)
        }
    }
    override suspend fun clearLogs() = database.taskLogs().clearAll()
    override suspend fun clearTaskLogs(taskId: String) =
        database.taskLogs().deleteForTask(taskId)

    override suspend fun clearDownloadArchive() {
        database.downloadArchive().clearAll()
        withContext(Dispatchers.IO) { storagePublisher.legacyArchiveFile().delete() }
    }
}

fun DownloadTaskEntity.toDetailUi(decodedSpec: DownloadSpec?): TaskDetailUi = TaskDetailUi(
    id = id,
    parentId = parentId,
    url = url,
    title = title,
    thumbnailUrl = thumbnailUrl,
    localThumbnailPath = localThumbnailPath,
    extractor = extractor,
    mediaId = mediaId,
    spec = decodedSpec,
    status = com.wyzro.cassandra.core.model.TaskStatuses.parse(status)
        ?: com.wyzro.cassandra.core.model.TaskStatus.INTERRUPTED,
    phase = com.wyzro.cassandra.core.model.TaskStatuses.parsePhase(phase),
    progressPercent = progressPercent,
    downloadedBytes = downloadedBytes,
    totalBytes = totalBytes,
    speedBytesPerSecond = speedBytesPerSecond,
    etaSeconds = etaSeconds,
    attemptCount = attemptCount,
    outputUri = outputUri,
    outputName = outputName,
    outputMimeType = outputMimeType,
    outputSizeBytes = outputSizeBytes,
    errorKind = com.wyzro.cassandra.core.model.TaskStatuses.parseErrorKind(errorKind),
    errorMessage = errorMessage,
    scheduledAtMillis = scheduledAtMillis,
    wifiOnly = wifiOnly,
    chargingOnly = chargingOnly,
    incognito = incognito,
    sortOrder = sortOrder,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    startedAtMillis = startedAtMillis,
    completedAtMillis = completedAtMillis,
)

class CookieRepositoryAdapter(
    private val vault: CookieVault,
) : CookieRepository {
    override fun observeProfiles(): Flow<List<CookieProfileUi>> =
        vault.observeProfiles().map { profiles -> profiles.map { it.toUi() } }

    override suspend fun profile(profileId: String): CookieProfileUi? =
        vault.profile(profileId)?.toUi()

    override suspend fun saveProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
    ) {
        vault.saveProfile(existingId, label, siteKey, records, captureMode, isDefaultForSite)
    }

    override suspend fun resolveProfileId(explicitProfileId: String?, url: String) =
        vault.resolveProfileId(explicitProfileId, url)

    override suspend fun materialize(profileId: String, jobId: String) =
        vault.materialize(profileId, jobId)

    override suspend fun readBackAndDelete(profileId: String, file: File) =
        vault.readBackAndDelete(profileId, file)

    override suspend fun exportText(profileId: String) = vault.exportText(profileId)
    override fun previewImport(text: String) = NetscapeCookies.preview(text)
    override suspend fun markStatus(profileId: String, status: String) =
        vault.markStatus(profileId, status)
    override suspend fun setDefault(profileId: String, isDefault: Boolean) =
        vault.setDefault(profileId, isDefault)
    override suspend fun delete(profileId: String) = vault.delete(profileId)
    override suspend fun clearAll() = vault.clearAll()
}

fun CookieProfileEntity.toUi(): CookieProfileUi = CookieProfileUi(
    id = id,
    label = label,
    siteKey = siteKey,
    cookieCount = cookieCount,
    earliestExpiryMillis = earliestExpiryMillis,
    status = status,
    captureMode = captureMode,
    isDefaultForSite = isDefaultForSite,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    lastValidatedAtMillis = lastValidatedAtMillis,
)

class TemplateRepositoryAdapter(
    private val database: CassandraDatabase,
    private val json: Json,
    private val secretVault: SecretVault,
) : TemplateRepository {
    override fun observeAll(): Flow<List<TemplateUi>> =
        database.commandTemplates().observeAll().map { templates ->
            templates.map { it.toUi(json, secretVault) }
        }

    override suspend fun getAll(): List<TemplateUi> =
        database.commandTemplates().getAll().map { it.toUi(json, secretVault) }

    override suspend fun save(
        id: String?,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ) {
        val now = System.currentTimeMillis()
        val existing = id?.let { database.commandTemplates().getById(it) }
        database.commandTemplates().insert(
            CommandTemplateEntity(
                id = id ?: UUID.randomUUID().toString(),
                name = name,
                arguments = secretVault.protect(
                    SecretVault.TEMPLATE_ARGUMENTS_FIELD,
                    arguments,
                ),
                optionsJson = options?.let { json.encodeToString(it) }.orEmpty(),
                createdAtMillis = existing?.createdAtMillis ?: now,
                updatedAtMillis = now,
            ),
        )
    }

    override suspend fun delete(id: String) =
        database.commandTemplates().deleteById(id)

    override suspend fun deleteIfMatches(
        id: String,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ): Boolean {
        val stored = database.commandTemplates().getById(id) ?: return false
        if (stored.name != name ||
            stored.decryptedArguments(secretVault) != arguments ||
            stored.toUi(json, secretVault).options != options
        ) {
            return false
        }
        // The stored ciphertext is part of the condition, so an edit
        // landing after the read above cannot be deleted either.
        return database.commandTemplates().deleteIfUnchanged(
            id = id,
            name = stored.name,
            arguments = stored.arguments,
            optionsJson = stored.optionsJson,
        ) > 0
    }
}

fun CommandTemplateEntity.decryptedArguments(secretVault: SecretVault): String {
    return runCatching {
        secretVault.reveal(SecretVault.TEMPLATE_ARGUMENTS_FIELD, arguments)
    }.getOrDefault("")
}

fun CommandTemplateEntity.toUi(json: Json, secretVault: SecretVault): TemplateUi = TemplateUi(
    id = id,
    name = name,
    arguments = decryptedArguments(secretVault),
    options = optionsJson.takeIf { it.isNotBlank() }?.let {
        runCatching { json.decodeFromString<DownloadOptions>(it) }.getOrNull()
    },
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

class ObservedSourceRepositoryAdapter(
    private val database: CassandraDatabase,
    private val json: Json,
) : ObservedSourceRepository {
    override fun observeAll(): Flow<List<ObservedSourceUi>> =
        database.observedSources().observeAll().map { sources ->
            sources.map { it.toUi(json) }
        }

    override suspend fun getAll(): List<ObservedSourceUi> =
        database.observedSources().getAll().map { it.toUi(json) }

    override suspend fun save(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val existing = id?.let { database.observedSources().getById(it) }
        database.observedSources().insert(
            ObservedSourceEntity(
                id = id ?: UUID.randomUUID().toString(),
                label = label,
                url = url,
                optionsJson = json.encodeToString(options),
                destinationUri = destinationUri,
                enabled = enabled,
                intervalMinutes = intervalMinutes,
                wifiOnly = wifiOnly,
                chargingOnly = chargingOnly,
                lastCheckedAtMillis = existing?.lastCheckedAtMillis ?: 0,
                nextCheckAtMillis = existing?.nextCheckAtMillis ?: now,
                lastError = existing?.lastError.orEmpty(),
                createdAtMillis = existing?.createdAtMillis ?: now,
                updatedAtMillis = now,
                claimOwner = existing?.claimOwner.orEmpty(),
                claimExpiresAtMillis = existing?.claimExpiresAtMillis ?: 0,
            ),
        )
    }

    override suspend fun delete(id: String) =
        database.observedSources().deleteById(id)

    override suspend fun deleteIfMatches(
        id: String,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ): Boolean {
        val stored = database.observedSources().getById(id) ?: return false
        val ui = stored.toUi(json)
        if (ui.label != label || ui.url != url || ui.options != options ||
            ui.destinationUri != destinationUri ||
            ui.intervalMinutes != intervalMinutes ||
            ui.wifiOnly != wifiOnly || ui.chargingOnly != chargingOnly ||
            ui.enabled != enabled
        ) {
            return false
        }
        return database.observedSources().deleteIfUnchanged(
            id = id,
            label = stored.label,
            url = stored.url,
            optionsJson = stored.optionsJson,
            destinationUri = stored.destinationUri,
            enabled = stored.enabled,
            intervalMinutes = stored.intervalMinutes,
            wifiOnly = stored.wifiOnly,
            chargingOnly = stored.chargingOnly,
        ) > 0
    }
}

fun ObservedSourceEntity.toUi(json: Json): ObservedSourceUi = ObservedSourceUi(
    id = id,
    label = label,
    url = url,
    options = runCatching { json.decodeFromString<DownloadOptions>(optionsJson) }.getOrNull(),
    destinationUri = destinationUri,
    enabled = enabled,
    intervalMinutes = intervalMinutes,
    wifiOnly = wifiOnly,
    chargingOnly = chargingOnly,
    lastCheckedAtMillis = lastCheckedAtMillis,
    nextCheckAtMillis = nextCheckAtMillis,
    lastError = lastError,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

class EngineGatewayAdapter(
    private val engine: YtDlpEngine,
) : EngineGateway {
    override val state = engine.state
    override fun version(): String = engine.version()
    override fun isStale(version: String): Boolean = YtDlpEngine.isStale(version)
    override suspend fun initialize() = engine.initialize()
    override suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File?,
        processId: String,
        potProvider: com.wyzro.cassandra.core.model.PotProviderInjection?,
        onLog: ((String) -> Unit)?,
        timeoutMillis: Long?,
    ) = engine.probe(
        url = url,
        flatPlaylist = flatPlaylist,
        options = options,
        cookieFile = cookieFile,
        processId = processId,
        potProvider = potProvider,
        onLog = onLog,
        timeoutMillis = timeoutMillis,
    )
    override fun potProviderInjection(
        settings: AppSettings,
        url: String,
        extractor: String,
        options: DownloadOptions,
        incognito: Boolean,
    ) = engine.potProviderInjection(settings, url, extractor, options, incognito)
    override fun probeFingerprint(
        options: DownloadOptions,
        cookieProfileId: String?,
        potProviderEnabled: Boolean,
        potProviderBaseUrl: String,
    ): String {
        val arguments = runCatching {
            CommandBuilder.probeArguments(flatPlaylist = true, options = options)
                .joinToString("\u0000")
        }.getOrElse { options.hashCode().toString() }
        val material = listOf(
            arguments,
            cookieProfileId.orEmpty(),
            potProviderEnabled.toString(),
            potProviderBaseUrl,
        ).joinToString("\u0000")
        return sha256Hex(material)
    }
    override fun classifyError(output: String, exitCode: Int) =
        ErrorClassifier.classify(output, exitCode)
    override fun classifyLocalError(error: Throwable) =
        ErrorClassifier.classifyLocal(error)
    override suspend fun pingPotProvider(baseUrl: String) =
        withContext(Dispatchers.IO) { PotProviderPing.ping(baseUrl) }
    override fun normalizePotProviderUrl(baseUrl: String): String? =
        PotProviderUrl.normalize(baseUrl)
    override suspend fun communitySegments(videoId: String, categories: String, apiBase: String) =
        withContext(Dispatchers.IO) { CommunityMetadata.fetchSegments(videoId, categories, apiBase) }
    override suspend fun communityBranding(videoId: String, apiBase: String) =
        withContext(Dispatchers.IO) { CommunityMetadata.fetchBranding(videoId, apiBase) }
    override fun communityVideoId(url: String, extractor: String, mediaId: String) =
        CommunityMetadata.youtubeVideoId(url, extractor, mediaId)
    override suspend fun enrichSearchResults(
        source: com.wyzro.cassandra.core.util.SearchSource,
        entries: List<com.wyzro.cassandra.core.model.PlaylistEntry>,
    ) = com.wyzro.cassandra.core.engine.SearchMetadataEnricher.enrich(source, entries)
    override fun cancel(processId: String): Boolean = engine.cancel(processId)
    override suspend fun update(channel: com.wyzro.cassandra.core.model.UpdateChannel) =
        engine.update(channel)
    override suspend fun ensureFresh(channel: com.wyzro.cassandra.core.model.UpdateChannel) =
        engine.ensureFresh(channel)
    override suspend fun resetToBundled(): String = engine.resetToBundled()
    override suspend fun repairEngine(): String =
        "Download engine reset to bundled version ${engine.resetToBundled()}."
    override suspend fun toolAvailability(): Map<String, Boolean> =
        engine.toolAvailability()
}

class DownloadGatewayAdapter(
    private val manager: DownloadManager,
) : DownloadGateway {
    override suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
    ): List<String> = manager.enqueueNow(specs, scheduledAtMillis, wifiOnly, chargingOnly)
    override fun startService() = manager.startService()
    override fun pause(taskId: String) = manager.pause(taskId)
    override fun resume(taskId: String) = manager.resume(taskId)
    override fun cancel(taskId: String) = manager.cancel(taskId)
    override fun retry(taskId: String) = manager.retry(taskId)
    override fun remove(taskId: String, deleteFile: Boolean) =
        manager.remove(taskId, deleteFile)
    override fun reorder(taskId: String, direction: Int) = manager.reorder(taskId, direction)
    override fun pauseAll() = manager.pauseAll()
    override fun resumeAll() = manager.resumeAll()
    override fun cancelAll() = manager.cancelAll()
    override suspend fun runningCount(): Int = manager.runningCount()
    override suspend fun recoverQueue(): Int = manager.repairQueue()
    override suspend fun liveRunningCount(): Int = manager.liveRunningCount()
}

class AndroidPlatformActions(context: Context) : PlatformActions {
    private val appContext = context.applicationContext

    override fun string(resId: Int, vararg args: Any): String =
        appContext.getString(resId, *args)

    override fun quantityString(resId: Int, quantity: Int, vararg args: Any): String =
        appContext.resources.getQuantityString(resId, quantity, *args)

    override fun isMeteredNetwork(): Boolean {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        return connectivity?.isActiveNetworkMetered == true
    }

    override fun cancelScheduledDownload() =
        WorkScheduler.cancelScheduledDownload(appContext)

    override fun schedulePeriodic() = WorkScheduler.schedulePeriodic(appContext)
    override fun checkObservedSourcesNow() = WorkScheduler.checkObservedSourcesNow(appContext)

    override suspend fun readLinkImport(uri: String): LinkImportOutcome =
        withContext(Dispatchers.IO) {
            runCatching {
                val stream = appContext.contentResolver.openInputStream(uri.toUri())
                    ?: return@runCatching LinkImportOutcome.Failure(LinkImportError.UNREADABLE)
                stream.use {
                    val bytes = LinkImportParser.readCapped(it)
                        ?: return@use LinkImportOutcome.Failure(LinkImportError.TOO_LARGE)
                    LinkImportParser.parse(bytes)
                }
            }.getOrElse { LinkImportOutcome.Failure(LinkImportError.UNREADABLE) }
        }

    override suspend fun writeTextDocument(uri: String, text: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri.toUri(), "w")
                    ?.bufferedWriter()?.use { it.write(text) } != null
            }.getOrDefault(false)
        }

    override suspend fun readTextDocument(uri: String): String =
        withContext(Dispatchers.IO) {
            val stream = appContext.contentResolver.openInputStream(uri.toUri())
                ?: throw java.io.IOException("Could not open the document.")
            stream.bufferedReader().use { NetscapeCookies.readCapped(it) }
        }

    override fun canInstallPackages(): Boolean = AppUpdater.canInstall(appContext)

    override fun openPackageInstaller(apkPath: String): Boolean = runCatching {
        appContext.startActivity(
            AppUpdater.installIntent(appContext, File(apkPath))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    override fun openInstallPermissionSettings(): Boolean = runCatching {
        appContext.startActivity(
            AppUpdater.installPermissionIntent(appContext)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    override fun clearWebViewData() {
        com.wyzro.cassandra.feature.cookies.CookieCapture.clearAllWebViewData(appContext)
    }
}

class AndroidTemporaryFileCleaner(
    context: Context,
    private val clearCookieJobFiles: suspend () -> Unit = {},
) : TemporaryFileCleaner {
    private val appContext = context.applicationContext

    override suspend fun clear(protectedTaskIds: suspend () -> Set<String>) {
        // Materialized cookie files are cleared through the vault so
        // a file leased to a running job is never deleted under it.
        // Best effort: a cookie failure must not block the rest.
        try {
            clearCookieJobFiles()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Retried by the next clear or the stale sweep.
        }
        withContext(Dispatchers.IO) {
            // The in-app updater owns cache/updates; deleting it here
            // could remove an update that is downloading or waiting
            // to install.
            appContext.cacheDir.listFiles()
                ?.filter { it.name != "updates" }
                ?.forEach { it.deleteRecursively() }
            appContext.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
            val downloadsRoot = File(
                appContext.getExternalFilesDir(null) ?: appContext.filesDir,
                "downloads",
            )
            // A snapshot taken before clearing starts goes stale:
            // a finished task can be retried, or a new task queued,
            // while earlier directories are still being deleted.
            // Filter by the snapshot, then claim each candidate by
            // renaming it aside and rechecking protection before
            // anything is deleted. A task that became active in the
            // meantime gets its directory back; a task that starts
            // after the claim recreates its own directory and is
            // never deleted under.
            val snapshot = try {
                protectedTaskIds()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return@withContext
            }
            val candidates = downloadsRoot.listFiles().orEmpty()
                .filter { it.name !in snapshot }
            candidates.forEach { directory ->
                clearCandidate(directory, protectedTaskIds)
            }
        }
    }

    private suspend fun clearCandidate(
        directory: File,
        protectedTaskIds: suspend () -> Set<String>,
    ) {
        suspend fun isProtected(): Boolean? = try {
            directory.name in protectedTaskIds()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (isProtected() != false) return
        val claimed = File(
            directory.parentFile,
            ".clearing-" + UUID.randomUUID(),
        )
        if (!directory.renameTo(claimed)) return
        if (isProtected() == false) {
            claimed.deleteRecursively()
        } else {
            restoreClaimed(claimed, directory)
        }
    }

    /** Puts a claimed directory back without overwriting newer files. */
    private fun restoreClaimed(claimed: File, directory: File) {
        if (!directory.exists() && claimed.renameTo(directory)) return
        claimed.walkTopDown().forEach { file ->
            if (!file.isFile) return@forEach
            val target = File(
                directory,
                file.relativeTo(claimed).path,
            )
            if (!target.exists()) {
                target.parentFile?.mkdirs()
                file.renameTo(target)
            }
        }
        claimed.deleteRecursively()
    }
}

class AndroidBackupFileStore(context: Context) : BackupFileStore {
    private val appContext = context.applicationContext

    override suspend fun write(uri: String, text: String) {
        withContext(Dispatchers.IO) {
            appContext.contentResolver.openOutputStream(uri.toUri(), "w")
                ?.bufferedWriter()
                ?.use { it.write(text) }
                ?: error("Could not open the backup file.")
        }
    }

    override suspend fun read(uri: String): String = withContext(Dispatchers.IO) {
        val stream = appContext.contentResolver.openInputStream(uri.toUri())
            ?: throw java.io.IOException("Could not open the backup file.")
        stream.bufferedReader().use { reader ->
            val text = StringBuilder()
            val buffer = CharArray(8192)
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                text.append(buffer, 0, read)
                if (text.length > MAX_BACKUP_CHARS) {
                    throw DocumentTooLargeException(
                        "The backup file is too large.",
                    )
                }
            }
            text.toString()
        }
    }

    private companion object {
        const val MAX_BACKUP_CHARS = 4 * 1024 * 1024 + 1024
    }
}

class AppUpdateGatewayAdapter(
    context: Context,
    private val backupManager: com.wyzro.cassandra.core.domain.BackupManager? = null,
) : AppUpdateGateway {
    private val appContext = context.applicationContext

    override suspend fun check(
        currentVersion: String,
        channel: com.wyzro.cassandra.core.model.AppUpdateChannel,
        forceRefresh: Boolean,
    ): UpdateInfo? = withContext(Dispatchers.IO) {
        AppUpdater.checkForUpdate(currentVersion, channel, forceRefresh)
    }

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File {
        // Checksum, package, version, and signer are verified inside
        // the download; the snapshot below is taken from that verified
        // state, before the file is handed to the installer.
        val apk = AppUpdater.downloadApkCancellable(appContext, info, onProgress)
        capturePreUpdateSnapshot(info, apk)
        return apk
    }

    /**
     * Saves the redacted settings backup and database metadata in
     * app-private storage before an update is offered to the
     * installer. Best effort: the snapshot is a recovery aid, so a
     * failure to write it (full storage, oversized backup) must not
     * block an otherwise verified update.
     */
    private suspend fun capturePreUpdateSnapshot(info: UpdateInfo, apk: File) {
        val manager = backupManager ?: return
        try {
            val settingsBackup = manager.export()
            withContext(Dispatchers.IO) {
                val sidecar = com.wyzro.cassandra.core.domain.UpdateLogic
                    .checksumSidecar(apk)
                com.wyzro.cassandra.core.update.PreUpdateSnapshots.write(
                    directory = File(appContext.filesDir, "update-snapshots"),
                    snapshot = com.wyzro.cassandra.core.update.PreUpdateSnapshot(
                        capturedAtMillis = System.currentTimeMillis(),
                        fromVersion = runCatching {
                            appContext.packageManager
                                .getPackageInfo(appContext.packageName, 0)
                                .versionName.orEmpty()
                        }.getOrDefault(""),
                        toVersion = info.version,
                        apkName = apk.name,
                        apkSha256 = if (sidecar.isFile) {
                            com.wyzro.cassandra.core.domain.UpdateLogic
                                .parseChecksumSidecar(sidecar.readText())
                        } else {
                            null
                        },
                        settingsBackupJson = settingsBackup,
                        database = com.wyzro.cassandra.core.update
                            .PreUpdateSnapshots.databaseMetadata(
                                appContext.getDatabasePath("cassandra.db"),
                            ),
                    ),
                )
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            // Backup attempt made; proceed with the verified update.
        }
    }
}
