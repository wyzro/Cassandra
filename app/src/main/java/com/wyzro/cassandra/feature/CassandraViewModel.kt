package com.wyzro.cassandra.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EmptyStabilityGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.InMemoryUpdateBannerStore
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.StabilityGateway
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.domain.UpdateBannerStore
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.cookies.CookiesController
import com.wyzro.cassandra.feature.downloads.DownloadsController
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.home.SearchHistoryEntry
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.HealthCookieSummary
import com.wyzro.cassandra.feature.settings.HealthDiagnosticsRequest
import com.wyzro.cassandra.feature.settings.HealthPlatformSnapshot
import com.wyzro.cassandra.feature.settings.HealthState
import com.wyzro.cassandra.feature.settings.SettingsController
import java.io.File
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin route facade over the feature controllers. Dependencies arrive
 * through [Dependencies] from the composition root; there is no
 * Application cast and every controller is unit-testable with fakes.
 * Screens keep one stable entry point while state and operations live
 * in [HomeController], [DownloadsController], [CookiesController], and
 * [SettingsController].
 */
class CassandraViewModel(
    dependencies: Dependencies,
) : ViewModel(), SearchRoute, DownloadsRoute, TaskDetailRoute,
    SettingsRoute, CookiesRoute, QuickRoute {

    data class Dependencies(
        val settings: SettingsRepository,
        val tasks: TaskRepository,
        val cookies: CookieRepository,
        val templates: TemplateRepository,
        val observedSources: ObservedSourceRepository,
        val engine: EngineGateway,
        val downloads: DownloadGateway,
        val backupManager: BackupManager,
        val backupFiles: BackupFileStore,
        val temporaryFiles: TemporaryFileCleaner,
        val appUpdates: AppUpdateGateway,
        val platform: PlatformActions,
        val stability: StabilityGateway = EmptyStabilityGateway,
        val updateBannerStore: UpdateBannerStore = InMemoryUpdateBannerStore(),
    )

    private val platform = dependencies.platform
    private val messageEvents = OneShotEvents<UiMessage>()
    val messages = messageEvents.flow

    private val messageSink = object : MessageSink {
        override fun show(message: String) {
            messageEvents.emit(UiMessage.Text(message))
        }

        override fun showRes(resId: Int, vararg args: Any) {
            messageEvents.emit(UiMessage.Resource(resId, args.toList()))
        }

        override fun showPlural(resId: Int, quantity: Int, vararg args: Any) {
            messageEvents.emit(UiMessage.Plural(resId, quantity, args.toList()))
        }
    }

    val settingsController = SettingsController(
        scope = viewModelScope,
        settingsRepository = dependencies.settings,
        templatesRepository = dependencies.templates,
        observedSourcesRepository = dependencies.observedSources,
        tasks = dependencies.tasks,
        engine = dependencies.engine,
        downloads = dependencies.downloads,
        backupManager = dependencies.backupManager,
        backupFiles = dependencies.backupFiles,
        temporaryFiles = dependencies.temporaryFiles,
        appUpdates = dependencies.appUpdates,
        platform = dependencies.platform,
        messages = messageSink,
        stability = dependencies.stability,
        updateBannerStore = dependencies.updateBannerStore,
    )

    val homeController = HomeController(
        scope = viewModelScope,
        settingsRepository = dependencies.settings,
        settingsController = settingsController,
        engine = dependencies.engine,
        cookies = dependencies.cookies,
        downloads = dependencies.downloads,
        platform = dependencies.platform,
        messages = messageSink,
    )

    val downloadsController = DownloadsController(
        scope = viewModelScope,
        tasks = dependencies.tasks,
        downloads = dependencies.downloads,
        messages = messageSink,
        retentionDays = settingsController.retentionDays,
    )

    val cookiesController = CookiesController(
        scope = viewModelScope,
        cookies = dependencies.cookies,
        settingsRepository = dependencies.settings,
        platform = dependencies.platform,
        messages = messageSink,
        analyzeUrl = { url, options -> homeController.analyze(url, options) },
    )

    /** Survives Quick Download recreation so one share enqueues once. */
    override val quickSubmitGate = SubmitGate()

    // Settings
    override val settingsState get() = settingsController.settingsState
    override val settingsRecovery get() = settingsController.settingsRecovery
    override fun restoreCorruptSettings() = settingsController.restoreCorruptSettings()
    override fun discardCorruptSettings() = settingsController.discardCorruptSettings()
    override val settings get() = settingsController.settings
    val secureScreen get() = settingsController.secureScreen
    val reduceMotion get() = settingsController.reduceMotion
    val notificationsEnabled get() = settingsController.notificationsEnabled
    override val templates get() = settingsController.templates
    override val observedSources get() = settingsController.observedSources
    override val engineState get() = settingsController.engineState
    override val appUpdateState: StateFlow<AppUpdateState> get() = settingsController.appUpdateState
    override val updateBannerState get() = settingsController.updateBannerState
    override fun refreshUpdateBanner(currentVersion: String) =
        settingsController.refreshUpdateBanner(currentVersion)
    override fun dismissUpdateBanner() = settingsController.dismissUpdateBanner()
    override suspend fun currentSettings(): AppSettings = settingsController.currentSettings()
    override fun updateSettings(transform: (AppSettings) -> AppSettings) =
        settingsController.updateSettings(transform)
    override fun refreshEngineVersion() = settingsController.refreshEngineVersion()
    override fun updateEngine() = settingsController.updateEngine()
    override fun initializeEngine() = settingsController.initializeEngine()
    override fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) =
        settingsController.saveTemplate(id, name, arguments, options)
    override fun deleteTemplate(id: String) = settingsController.deleteTemplate(id)
    override fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) = settingsController.saveObservedSource(
        id, label, url, options, intervalMinutes, wifiOnly, chargingOnly, enabled,
    )
    override fun deleteObservedSource(id: String) = settingsController.deleteObservedSource(id)
    override fun checkObservedSourcesNow() = settingsController.checkObservedSourcesNow()
    override val healthState: StateFlow<HealthState> get() = settingsController.healthState
    override fun runHealthCheck(
        snapshot: HealthPlatformSnapshot,
        cookies: HealthCookieSummary,
    ) = settingsController.runHealthCheck(snapshot, cookies)
    override fun repairApp() = settingsController.repairApp()
    override fun verifyDownloads() = settingsController.verifyDownloads()
    override fun prepareDiagnosticsExport(
        request: HealthDiagnosticsRequest,
        onReady: () -> Unit,
    ) = settingsController.prepareDiagnosticsExport(request, onReady)
    override fun writePendingDiagnostics(uri: String?) =
        settingsController.writePendingDiagnostics(uri)
    override fun clearTemporaryFiles() = settingsController.clearTemporaryFiles()
    override fun clearDownloadArchive() = settingsController.clearDownloadArchive()
    suspend fun exportBackup(): String = settingsController.exportBackup()
    override fun prepareBackupExport(onReady: () -> Unit) =
        settingsController.prepareBackupExport(onReady)
    override fun writePendingBackup(uri: String?) = settingsController.writePendingBackup(uri)
    override fun importBackupFrom(uri: String) = settingsController.importBackupFrom(uri)
    fun importBackup(text: String) = settingsController.importBackup(text)
    override fun checkForAppUpdate(currentVersion: String) =
        settingsController.checkForAppUpdate(currentVersion)
    override fun downloadAppUpdate(
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) = settingsController.downloadAppUpdate(
        canInstall, onInstallReady, onInstallPermissionNeeded,
    )
    override fun markAppUpdateInstallFailed() = settingsController.markAppUpdateInstallFailed()

    // Home / Quick
    override val probeState get() = homeController.probeState
    override val searchState get() = homeController.searchState
    override val queuedEvent get() = homeController.queuedEvent
    val downloadStarted get() = homeController.downloadStarted
    fun showProbePreview(state: ProbeState) = homeController.showProbePreview(state)
    fun showSearchPreview(state: SearchState) = homeController.showSearchPreview(state)
    override fun search(source: SearchSource, rawQuery: String, options: DownloadOptions?) =
        homeController.search(source, rawQuery, options)
    override fun submitSearch(
        source: SearchSource,
        rawQuery: String,
        options: DownloadOptions,
    ) = homeController.submitSearch(source, rawQuery, options)
    override fun selectSearchSource(source: SearchSource, currentQuery: String) =
        homeController.selectSearchSource(source, currentQuery)
    override fun clearSearchHistory() = homeController.clearSearchHistory()
    override fun removeSearchHistory(entry: SearchHistoryEntry) =
        homeController.removeSearchHistory(entry)
    override fun clearSearchResults() = homeController.clearSearchResults()
    override fun cancelSearch() = homeController.cancelSearch()
    override fun analyze(
        rawInput: String,
        options: DownloadOptions?,
        previewEntry: PlaylistEntry?,
    ) = homeController.analyze(rawInput, options, previewEntry)
    override fun cancelProbe() = homeController.cancelProbe()
    override fun clearProbe() = homeController.clearProbe()
    fun rememberLastChoices(options: DownloadOptions) =
        homeController.rememberLastChoices(options)
    override fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
        perItemOptions: Map<String, DownloadOptions>,
        destinationUriOverride: String,
        onQueued: (QueuedEvent?) -> Unit,
    ) = homeController.enqueueMetadata(
        url, metadata, selectedEntries, options, scheduledAtMillis, wifiOnly,
        chargingOnly, perItemOptions, destinationUriOverride, onQueued,
    )
    suspend fun enqueueMetadataNow(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ): QueuedEvent? = homeController.enqueueMetadataNow(
        url, metadata, selectedEntries, options,
        scheduledAtMillis, wifiOnly, chargingOnly, notify, perItemOptions,
    )
    override fun enqueueUrls(
        rawInput: String,
        options: DownloadOptions?,
        scheduledAtMillis: Long,
        rememberChoices: Boolean,
        notify: Boolean,
        orderedUrls: List<String>?,
        perItemOptions: Map<String, DownloadOptions>,
        destinationUriOverride: String,
    ) = homeController.enqueueUrls(
        rawInput, options, scheduledAtMillis, rememberChoices, notify,
        orderedUrls, perItemOptions, destinationUriOverride,
    )
    override suspend fun enqueueUrlsNow(
        rawInput: String,
        urls: List<String>?,
        options: DownloadOptions?,
        scheduledAtMillis: Long,
        rememberChoices: Boolean,
        notify: Boolean,
        titleFallback: (String) -> String,
        rememberQuickPreset: Boolean,
        destinationUriOverride: String,
    ): QueuedEvent? = homeController.enqueueUrlsNow(
        rawInput, urls, options, scheduledAtMillis,
        rememberChoices, notify, titleFallback, rememberQuickPreset,
        destinationUriOverride = destinationUriOverride,
    )
    fun enqueueSpecs(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ) = homeController.enqueueSpecs(
        specs, scheduledAtMillis, wifiOnly, chargingOnly, notify, changeUrl, restoreInput,
    )
    suspend fun enqueueSpecsNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ): QueuedEvent? = homeController.enqueueSpecsNow(
        specs, scheduledAtMillis, wifiOnly, chargingOnly, notify, changeUrl, restoreInput,
    )
    fun isMeteredNetwork(): Boolean = homeController.isMeteredNetwork()

    // Downloads
    override val taskListCounts get() = downloadsController.taskListCounts
    override val activeQueueTasks get() = downloadsController.activeQueueTasks
    override fun queueTasksForTab(queueSelected: Boolean) =
        downloadsController.queueTasksForTab(queueSelected)
    override fun historyTasksForTab(historySelected: Boolean) =
        downloadsController.historyTasksForTab(historySelected)
    override fun queueTasksSnapshot() =
        downloadsController.queueTasksSnapshot()
    override fun historyTasksSnapshot() =
        downloadsController.historyTasksSnapshot()
    override fun historyDerivedForTab(historySelected: Boolean) =
        downloadsController.historyDerivedForTab(historySelected)
    override fun visibleTasks(
        queue: Boolean,
        search: String,
        filter: com.wyzro.cassandra.feature.downloads.DownloadsFilterState,
    ) =
        downloadsController.visibleTasks(queue, search, filter)
    override val recentTasks get() = downloadsController.recentTasks
    override val storageInsights get() = downloadsController.storageInsights
    val activeCount get() = downloadsController.activeCount
    override fun task(taskId: String) = downloadsController.task(taskId)
    override fun logs(taskId: String) = downloadsController.logs(taskId)
    override suspend fun provenanceJson(taskId: String): String =
        downloadsController.provenanceJson(taskId)
    override fun pause(taskId: String) = downloadsController.pause(taskId)
    override fun resume(taskId: String) = downloadsController.resume(taskId)
    override fun cancel(taskId: String) = downloadsController.cancel(taskId)
    override fun retry(taskId: String) = downloadsController.retry(taskId)
    override fun downloadAgain(taskId: String) =
        downloadsController.downloadAgain(taskId)
    override fun remove(taskId: String, deleteFile: Boolean) =
        downloadsController.remove(taskId, deleteFile)
    override fun reorder(taskId: String, direction: Int) =
        downloadsController.reorder(taskId, direction)
    override fun pauseAll() = downloadsController.pauseAll()
    override fun resumeAll() = downloadsController.resumeAll()
    override fun cancelAll() = downloadsController.cancelAll()
    override fun cancelQueued(taskIds: List<String>) = downloadsController.cancelQueued(taskIds)
    override fun clearHistory() = downloadsController.clearHistory()
    override fun clearLogs() = downloadsController.clearLogs()
    fun clearTaskLogs(taskId: String) = downloadsController.clearTaskLogs(taskId)

    // Cookies
    override val cookieProfiles get() = cookiesController.cookieProfiles
    override fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit,
    ) = cookiesController.saveCookieProfile(
        existingId, label, siteKey, records, captureMode, isDefaultForSite, onComplete,
    )
    override fun importCookies(
        label: String,
        text: String,
        domainFilter: String,
        isDefaultForSite: Boolean,
    ) = cookiesController.importCookies(label, text, domainFilter, isDefaultForSite)
    override suspend fun exportCookies(profileId: String): String =
        cookiesController.exportCookies(profileId)
    override fun deleteCookieProfile(profileId: String) =
        cookiesController.deleteCookieProfile(profileId)
    override fun setDefaultCookieProfile(profileId: String, isDefault: Boolean) =
        cookiesController.setDefaultCookieProfile(profileId, isDefault)
    override fun testCookieProfile(profileId: String) =
        cookiesController.testCookieProfile(profileId)
    override fun clearCookieProfiles() = cookiesController.clearCookieProfiles()

    override suspend fun importLinks(uri: String) = homeController.importLinks(uri)
    override fun communityVideoId(url: String, extractor: String, mediaId: String) =
        homeController.communityVideoId(url, extractor, mediaId)
    override suspend fun communitySegments(videoId: String, categories: String, apiBase: String) =
        homeController.communitySegments(videoId, categories, apiBase)
    override suspend fun communityBranding(videoId: String, apiBase: String) =
        homeController.communityBranding(videoId, apiBase)
    override fun pingPotProvider(
        baseUrl: String,
        onResult: (com.wyzro.cassandra.core.model.PotPingResult) -> Unit,
    ) = settingsController.pingPotProvider(baseUrl, onResult)
    override fun normalizePotProviderUrl(baseUrl: String): String? =
        settingsController.normalizePotProviderUrl(baseUrl)
    override fun canInstallPackages(): Boolean = settingsController.canInstallPackages()
    override fun openPackageInstaller(apkPath: String): Boolean =
        settingsController.openPackageInstaller(apkPath)
    override fun openInstallPermissionSettings(): Boolean =
        settingsController.openInstallPermissionSettings()
    override suspend fun exportLog(uri: String, text: String): Boolean =
        platform.writeTextDocument(uri, text)
    override fun previewCookieImport(text: String) = cookiesController.previewImport(text)
    override suspend fun readTextDocument(uri: String): String = platform.readTextDocument(uri)
    override fun clearWebViewData() = platform.clearWebViewData()
    override suspend fun exportCookiesTo(uri: String, profileId: String): Boolean =
        platform.writeTextDocument(uri, cookiesController.exportCookies(profileId))

    override fun showMessage(message: String) = messageSink.show(message)

    companion object {
        fun factory(dependencies: Dependencies): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(CassandraViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return CassandraViewModel(dependencies) as T
                }
            }
    }
}
