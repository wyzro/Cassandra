package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.home.SearchHistoryEntry
import com.wyzro.cassandra.feature.home.SearchSubmitOutcome
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.HealthCookieSummary
import com.wyzro.cassandra.feature.settings.HealthDiagnosticsRequest
import com.wyzro.cassandra.feature.settings.HealthPlatformSnapshot
import com.wyzro.cassandra.feature.settings.HealthState
import com.wyzro.cassandra.feature.settings.UpdateBannerState
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SettingsRouteState {
    val settings: StateFlow<AppSettings>
    val settingsState: StateFlow<SettingsState>
    fun updateSettings(transform: (AppSettings) -> AppSettings)
    fun showMessage(message: String)
}

interface HomeRoute : SettingsRouteState {
    val updateBannerState: StateFlow<UpdateBannerState?>
    val appUpdateState: StateFlow<AppUpdateState>
    fun refreshUpdateBanner(currentVersion: String)
    fun dismissUpdateBanner()
    fun downloadAppUpdate(
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    )
    fun markAppUpdateInstallFailed()
    fun canInstallPackages(): Boolean
    fun openPackageInstaller(apkPath: String): Boolean
    fun openInstallPermissionSettings(): Boolean
    val probeState: StateFlow<ProbeState>
    val searchState: StateFlow<SearchState>
    val queuedEvent: Flow<QueuedEvent>
    val activeQueueTasks: StateFlow<List<TaskSummary>>
    val recentTasks: StateFlow<List<TaskSummary>>
    val cookieProfiles: StateFlow<List<CookieProfileUi>>
    val templates: StateFlow<List<TemplateUi>>
    suspend fun currentSettings(): AppSettings
    fun analyze(rawInput: String, options: DownloadOptions? = null, previewEntry: PlaylistEntry? = null)
    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions? = null)
    fun clearSearchResults()
    fun clearProbe()
    fun cancelProbe()
    fun cancelSearch()
    fun cancelQueued(taskIds: List<String>)
    suspend fun importLinks(uri: String): com.wyzro.cassandra.core.util.LinkImportOutcome
    fun communityVideoId(url: String, extractor: String, mediaId: String): String?
    suspend fun communitySegments(
        videoId: String,
        categories: String,
        apiBase: String,
    ): List<com.wyzro.cassandra.core.model.SponsorSegment>
    suspend fun communityBranding(
        videoId: String,
        apiBase: String,
    ): com.wyzro.cassandra.core.model.DeArrowBranding?
    fun initializeEngine()
    fun enqueueUrls(
        rawInput: String,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
        orderedUrls: List<String>? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
        destinationUriOverride: String = "",
    )
    fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
        destinationUriOverride: String = "",
        onQueued: (QueuedEvent?) -> Unit = {},
    )
}

interface SearchRoute : HomeRoute {
    fun submitSearch(source: SearchSource, rawQuery: String, options: DownloadOptions): SearchSubmitOutcome
    fun selectSearchSource(source: SearchSource, currentQuery: String): Boolean
    fun clearSearchHistory()
    fun removeSearchHistory(entry: SearchHistoryEntry)
}

interface DownloadsRoute {
    fun queueTasksForTab(
        queueSelected: Boolean,
    ): Flow<List<TaskSummary>>
    val taskListCounts: StateFlow<TaskListCounts>
    fun historyTasksForTab(
        historySelected: Boolean,
    ): Flow<List<TaskSummary>>
    fun queueTasksSnapshot(): List<TaskSummary>
    fun historyTasksSnapshot(): List<TaskSummary>
    fun historyDerivedForTab(
        historySelected: Boolean,
    ): Flow<com.wyzro.cassandra.feature.downloads.DownloadsDerived>
    fun visibleTasks(
        queue: Boolean,
        search: String,
        filter: com.wyzro.cassandra.feature.downloads.DownloadsFilterState,
    ): Flow<List<TaskSummary>>
    val settings: StateFlow<AppSettings>
    fun pause(taskId: String)
    fun resume(taskId: String)
    fun cancel(taskId: String)
    fun retry(taskId: String)
    fun reorder(taskId: String, direction: Int)
    fun pauseAll()
    fun resumeAll()
    fun cancelAll()
    fun clearHistory()
    fun remove(taskId: String, deleteFile: Boolean)
}

interface TaskDetailRoute {
    val cookieProfiles: StateFlow<List<CookieProfileUi>>
    val settings: StateFlow<AppSettings>
    fun task(taskId: String): Flow<TaskDetailUi?>
    fun logs(taskId: String): Flow<List<TaskLogUi>>
    fun pause(taskId: String)
    fun resume(taskId: String)
    fun cancel(taskId: String)
    fun retry(taskId: String)
    fun downloadAgain(taskId: String)
    fun remove(taskId: String, deleteFile: Boolean)
    fun showMessage(message: String)
    suspend fun provenanceJson(taskId: String): String
    suspend fun exportLog(uri: String, text: String): Boolean
}

interface SettingsRoute : SettingsRouteState {
    fun restoreCorruptSettings()
    fun discardCorruptSettings()
    val settingsRecovery: StateFlow<SettingsRecoveryState>
    val cookieProfiles: StateFlow<List<CookieProfileUi>>
    val templates: StateFlow<List<TemplateUi>>
    val observedSources: StateFlow<List<ObservedSourceUi>>
    val engineState: StateFlow<EngineState>
    val appUpdateState: StateFlow<AppUpdateState>
    val storageInsights: StateFlow<com.wyzro.cassandra.feature.downloads.StorageInsights>
    fun refreshEngineVersion()
    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?)
    fun deleteTemplate(id: String)
    fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    )
    fun deleteObservedSource(id: String)
    fun checkObservedSourcesNow()
    fun remove(taskId: String, deleteFile: Boolean)
    fun clearHistory()
    fun clearLogs()
    fun clearTemporaryFiles()
    fun clearDownloadArchive()
    val healthState: StateFlow<HealthState>
    fun runHealthCheck(snapshot: HealthPlatformSnapshot, cookies: HealthCookieSummary)
    fun repairApp()
    fun verifyDownloads()
    fun prepareDiagnosticsExport(request: HealthDiagnosticsRequest, onReady: () -> Unit)
    fun writePendingDiagnostics(uri: String?)
    fun prepareBackupExport(onReady: () -> Unit)
    fun initializeEngine()
    fun updateEngine()
    fun writePendingBackup(uri: String?)
    fun importBackupFrom(uri: String)
    fun checkForAppUpdate(currentVersion: String)
    fun downloadAppUpdate(
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    )
    fun markAppUpdateInstallFailed()
    fun pingPotProvider(baseUrl: String, onResult: (com.wyzro.cassandra.core.model.PotPingResult) -> Unit)
    fun normalizePotProviderUrl(baseUrl: String): String?
    fun canInstallPackages(): Boolean
    fun openPackageInstaller(apkPath: String): Boolean
    fun openInstallPermissionSettings(): Boolean
}

interface CookiesRoute {
    val cookieProfiles: StateFlow<List<CookieProfileUi>>
    fun showMessage(message: String)
    fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit = {},
    )
    fun importCookies(label: String, text: String, domainFilter: String, isDefaultForSite: Boolean)
    suspend fun exportCookies(profileId: String): String
    fun deleteCookieProfile(profileId: String)
    fun setDefaultCookieProfile(profileId: String, isDefault: Boolean)
    fun testCookieProfile(profileId: String)
    fun clearCookieProfiles()
    fun previewCookieImport(text: String): com.wyzro.cassandra.core.model.CookieImportPreview
    suspend fun readTextDocument(uri: String): String
    suspend fun exportCookiesTo(uri: String, profileId: String): Boolean
    fun clearWebViewData()
}

interface QuickRoute : SettingsRouteState {
    val cookieProfiles: StateFlow<List<CookieProfileUi>>
    val templates: StateFlow<List<TemplateUi>>
    val quickSubmitGate: SubmitGate
    suspend fun currentSettings(): AppSettings
    fun initializeEngine()
    suspend fun enqueueUrlsNow(
        rawInput: String,
        urls: List<String>? = null,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
        titleFallback: (String) -> String = { it },
        rememberQuickPreset: Boolean = false,
        destinationUriOverride: String = "",
    ): QueuedEvent?
}
