package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.CookieImportPreview
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DeArrowBranding
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.PotProviderInjection
import com.wyzro.cassandra.core.model.SponsorSegment
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.util.LinkImportOutcome
import com.wyzro.cassandra.core.util.SearchSource
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val defaultRecoveryState: StateFlow<SettingsRecoveryState> =
    MutableStateFlow(SettingsRecoveryState.None)

/**
 * Seams between feature state and storage/engine/platform. Feature code
 * depends on these interfaces and on UI models only; Room entities, DAOs,
 * the yt-dlp engine, and Android services stay behind the adapters in
 * `core/data` and the composition root. Fakes implement the same
 * interfaces in unit tests.
 */
interface SettingsRepository {
    val settings: Flow<AppSettings>

    /** Corrupt-settings recovery state for the Settings banner. */
    val recoveryState: StateFlow<SettingsRecoveryState>
        get() = defaultRecoveryState

    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
    suspend fun replace(settings: AppSettings)

    /**
     * Atomically restores [restored] only when the stored settings
     * still equal [expected], so rolling back a failed write never
     * overwrites a newer concurrent change. Returns true when the
     * restore was applied.
     */
    suspend fun restoreIfCurrent(
        expected: AppSettings,
        restored: AppSettings,
    ): Boolean {
        if (current() != expected) return false
        replace(restored)
        return true
    }
    suspend fun restoreCorruptSettings(): Boolean = false
    suspend fun discardCorruptSettings() = Unit
}

interface TaskRepository {
    fun queueSummaries(): Flow<List<TaskSummary>>
    fun activeQueueSummaries(): Flow<List<TaskSummary>>
    fun historySummaries(): Flow<List<TaskSummary>>
    fun recentSummaries(): Flow<List<TaskSummary>>
    fun taskListCounts(): Flow<TaskListCounts>
    fun storageProjection(): Flow<StorageProjection>
    fun activeCount(): Flow<Int>
    fun observeTask(taskId: String): Flow<TaskDetailUi?>
    fun observeLogs(taskId: String): Flow<List<TaskLogUi>>
    suspend fun protectedTaskIds(): Set<String>

    /** Bounded disk reconciliation for storage accounting. */
    suspend fun verifyStoredOutputs()
    suspend fun provenanceJson(taskId: String): String
    suspend fun clearHistory()
    suspend fun clearLogs()
    suspend fun clearTaskLogs(taskId: String)
    suspend fun clearDownloadArchive()
}

interface CookieRepository {
    fun observeProfiles(): Flow<List<CookieProfileUi>>
    suspend fun profile(profileId: String): CookieProfileUi?
    suspend fun saveProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
    )
    suspend fun resolveProfileId(explicitProfileId: String?, url: String): String?
    suspend fun materialize(profileId: String, jobId: String): File
    suspend fun readBackAndDelete(profileId: String, file: File)
    suspend fun exportText(profileId: String): String
    fun previewImport(text: String): CookieImportPreview =
        CookieImportPreview(emptyList(), emptyList(), 0)
    suspend fun markStatus(profileId: String, status: String)
    suspend fun setDefault(profileId: String, isDefault: Boolean)
    suspend fun delete(profileId: String)
    suspend fun clearAll()
}

interface TemplateRepository {
    fun observeAll(): Flow<List<TemplateUi>>
    suspend fun getAll(): List<TemplateUi>
    suspend fun save(
        id: String?,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    )
    suspend fun delete(id: String)

    /**
     * Deletes the template only while it still matches the given
     * content, checked and deleted atomically where the store
     * allows, so rolling back a failed import cannot delete a
     * version the user edited in the meantime.
     */
    suspend fun deleteIfMatches(
        id: String,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ): Boolean
}

interface ObservedSourceRepository {
    fun observeAll(): Flow<List<ObservedSourceUi>>
    suspend fun getAll(): List<ObservedSourceUi>
    suspend fun save(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    )
    suspend fun delete(id: String)

    /** Source counterpart of [TemplateRepository.deleteIfMatches]. */
    suspend fun deleteIfMatches(
        id: String,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ): Boolean
}

interface EngineGateway {
    val state: StateFlow<EngineState>
    fun version(): String
    fun isStale(version: String): Boolean
    suspend fun initialize()

    /**
     * Probes one link or listing. [onLog] receives raw process output
     * lines as they stream in (and any remainder at exit); callers
     * must treat them as untrusted and secret-bearing, and only ever
     * display parsed, sanitized stages derived from them.
     */
    suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File? = null,
        processId: String,
        potProvider: PotProviderInjection? = null,
        onLog: ((String) -> Unit)? = null,
        timeoutMillis: Long? = null,
    ): MediaMetadata

    /**
     * External PO token provider injection resolved from a settings
     * snapshot for one probe or download; null when it must not run.
     */
    fun potProviderInjection(
        settings: AppSettings,
        url: String,
        extractor: String,
        options: DownloadOptions,
        incognito: Boolean,
    ): PotProviderInjection? = null
    fun probeFingerprint(
        options: DownloadOptions,
        cookieProfileId: String?,
        potProviderEnabled: Boolean,
        potProviderBaseUrl: String,
    ): String = listOf(
        options.hashCode().toString(),
        cookieProfileId.orEmpty(),
        potProviderEnabled.toString(),
        potProviderBaseUrl,
    ).joinToString("\u0000")
    fun classifyError(output: String, exitCode: Int): ClassifiedError =
        ClassifiedError(ErrorKind.UNKNOWN, "Download failed.", output.takeLast(500))
    fun classifyLocalError(error: Throwable): ClassifiedError =
        ClassifiedError(ErrorKind.UNKNOWN, error.message ?: "Download failed.")
    suspend fun pingPotProvider(baseUrl: String): PotPingResult = PotPingResult.UNREACHABLE
    suspend fun enrichSearchResults(
        source: SearchSource,
        entries: List<PlaylistEntry>,
    ): List<PlaylistEntry> = entries
    fun normalizePotProviderUrl(baseUrl: String): String? = baseUrl.trim().ifBlank { null }
    suspend fun communitySegments(
        videoId: String,
        categories: String,
        apiBase: String,
    ): List<SponsorSegment> = emptyList()
    suspend fun communityBranding(
        videoId: String,
        apiBase: String,
    ): DeArrowBranding? = null
    fun communityVideoId(url: String, extractor: String, mediaId: String): String? = null
    fun cancel(processId: String): Boolean
    suspend fun update(channel: UpdateChannel): String
    suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult

    /**
     * Reset the bundled engine to a clean state. Returns a short
     * user-facing summary, or blank when there is nothing to report.
     * Settings, history, and cookie profiles are not touched.
     */
    suspend fun repairEngine(): String = ""

    /**
     * Resets the engine to the version bundled with the app and returns
     * the active version afterwards. A specific older updated version
     * cannot be reinstalled.
     */
    suspend fun resetToBundled(): String = version()

    /**
     * Bundled helper availability by tool name (for example `ffmpeg`
     * and `aria2c`). A missing entry means the state is unknown.
     */
    suspend fun toolAvailability(): Map<String, Boolean> = emptyMap()
}

interface DownloadGateway {
    suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
    ): List<String>
    fun startService()
    fun pause(taskId: String)
    fun resume(taskId: String)
    fun cancel(taskId: String)
    fun retry(taskId: String)
    fun remove(taskId: String, deleteFile: Boolean)
    fun reorder(taskId: String, direction: Int)
    fun pauseAll()
    fun resumeAll()
    fun cancelAll()
    suspend fun runningCount(): Int

    /**
     * Settle queue items that no live job owns so they can resume or
     * be retried. Returns how many items were recovered.
     */
    suspend fun recoverQueue(): Int = 0
    suspend fun liveRunningCount(): Int = runningCount()
}

/** Platform operations feature state needs, without an Application cast. */
interface PlatformActions {
    fun string(resId: Int, vararg args: Any): String
    fun quantityString(resId: Int, quantity: Int, vararg args: Any): String =
        string(resId, *args)
    fun isMeteredNetwork(): Boolean
    fun cancelScheduledDownload() = Unit
    fun schedulePeriodic()
    fun checkObservedSourcesNow()
    suspend fun readLinkImport(uri: String): LinkImportOutcome =
        LinkImportOutcome.Failure(com.wyzro.cassandra.core.util.LinkImportError.UNREADABLE)
    suspend fun writeTextDocument(uri: String, text: String): Boolean = false

    /**
     * Reads a picked text document for cookie import. Oversized
     * documents fail with DocumentTooLargeException instead of being
     * loaded into memory in full; unreadable documents fail too.
     */
    suspend fun readTextDocument(uri: String): String = ""
    fun canInstallPackages(): Boolean = false
    fun openPackageInstaller(apkPath: String): Boolean = false
    fun openInstallPermissionSettings(): Boolean = false
    fun clearWebViewData() = Unit
}

/** Narrow settings surface for feature controllers that only update settings. */
interface SettingsUpdater {
    val settings: StateFlow<AppSettings>
    fun updateSettings(transform: (AppSettings) -> AppSettings)
    suspend fun ensureEngineFresh()
}

/** Deletes cache/temp files while protecting active task directories. */
interface TemporaryFileCleaner {
    /**
     * Clears cache and finished temporary files. [protectedTaskIds]
     * is re-queried immediately before each task directory is
     * deleted, so work that became active after clearing started
     * keeps its files.
     */
    suspend fun clear(protectedTaskIds: suspend () -> Set<String>)
}

/** Backup document IO through the system file picker URIs. */
interface BackupFileStore {
    suspend fun write(uri: String, text: String)
    suspend fun read(uri: String): String
}

/** App self-update check/download; install intents stay in the UI. */
interface AppUpdateGateway {
    suspend fun check(
        currentVersion: String,
        channel: com.wyzro.cassandra.core.model.AppUpdateChannel,
        forceRefresh: Boolean = false,
    ): UpdateInfo?
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File
}
