package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.engine.EngineFreshnessResult
import com.wyzro.cassandra.core.engine.EngineState
import com.wyzro.cassandra.core.engine.PotProviderInjection
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.update.UpdateInfo
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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
        get() = MutableStateFlow(SettingsRecoveryState.None)

    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
    suspend fun replace(settings: AppSettings)
    suspend fun restoreCorruptSettings(): Boolean = false
    suspend fun discardCorruptSettings() = Unit
}

interface TaskRepository {
    fun queueSummaries(): Flow<List<TaskSummary>>
    fun historySummaries(): Flow<List<TaskSummary>>
    fun recentSummaries(): Flow<List<TaskSummary>>
    fun storageSummaries(): Flow<List<TaskSummary>>
    fun activeCount(): Flow<Int>
    fun observeTask(taskId: String): Flow<TaskDetailUi?>
    fun observeLogs(taskId: String): Flow<List<TaskLogUi>>
    suspend fun protectedTaskIds(): Set<String>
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
}

interface EngineGateway {
    val state: StateFlow<EngineState>
    fun version(): String
    fun isStale(version: String): Boolean
    suspend fun initialize()
    suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File? = null,
        processId: String,
        potProvider: PotProviderInjection? = null,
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
    fun cancel(processId: String): Boolean
    suspend fun update(channel: UpdateChannel): String
    suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult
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
}

/** Platform operations feature state needs, without an Application cast. */
interface PlatformActions {
    fun string(resId: Int, vararg args: Any): String
    fun isMeteredNetwork(): Boolean
    fun scheduleDownload(scheduledAtMillis: Long, wifiOnly: Boolean, chargingOnly: Boolean)
    fun cancelScheduledDownload() = Unit
    fun schedulePeriodic()
    fun checkObservedSourcesNow()
}

/** Deletes cache/temp files while protecting active task directories. */
interface TemporaryFileCleaner {
    suspend fun clear(protectedTaskIds: Set<String>)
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
    ): UpdateInfo?
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File
}
