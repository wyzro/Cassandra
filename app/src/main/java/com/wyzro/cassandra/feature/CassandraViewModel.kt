package com.wyzro.cassandra.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.wyzro.cassandra.core.domain.BackupManager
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
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.cookies.CookiesController
import com.wyzro.cassandra.feature.downloads.DownloadsController
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.home.SearchHistoryEntry
import com.wyzro.cassandra.feature.settings.AppUpdateState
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
) : ViewModel() {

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
    )

    private val messageEvents = OneShotEvents<UiMessage>()
    val messages = messageEvents.flow

    private val messageSink = object : MessageSink {
        override fun show(message: String) {
            messageEvents.emit(UiMessage.Text(message))
        }

        override fun showRes(resId: Int, vararg args: Any) {
            messageEvents.emit(UiMessage.Resource(resId, args.toList()))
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
    val quickSubmitGate = SubmitGate()

    // Settings
    val settingsState get() = settingsController.settingsState
    val settingsRecovery get() = settingsController.settingsRecovery
    fun restoreCorruptSettings() = settingsController.restoreCorruptSettings()
    fun discardCorruptSettings() = settingsController.discardCorruptSettings()
    val settings get() = settingsController.settings
    val templates get() = settingsController.templates
    val observedSources get() = settingsController.observedSources
    val engineState get() = settingsController.engineState
    val appUpdateState: StateFlow<AppUpdateState> get() = settingsController.appUpdateState
    suspend fun currentSettings(): AppSettings = settingsController.currentSettings()
    fun updateSettings(transform: (AppSettings) -> AppSettings) =
        settingsController.updateSettings(transform)
    fun refreshEngineVersion() = settingsController.refreshEngineVersion()
    fun updateEngine() = settingsController.updateEngine()
    fun initializeEngine() = settingsController.initializeEngine()
    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) =
        settingsController.saveTemplate(id, name, arguments, options)
    fun deleteTemplate(id: String) = settingsController.deleteTemplate(id)
    fun saveObservedSource(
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
    fun deleteObservedSource(id: String) = settingsController.deleteObservedSource(id)
    fun checkObservedSourcesNow() = settingsController.checkObservedSourcesNow()
    fun clearTemporaryFiles() = settingsController.clearTemporaryFiles()
    fun clearDownloadArchive() = settingsController.clearDownloadArchive()
    suspend fun exportBackup(): String = settingsController.exportBackup()
    fun prepareBackupExport(onReady: () -> Unit) =
        settingsController.prepareBackupExport(onReady)
    fun writePendingBackup(uri: String?) = settingsController.writePendingBackup(uri)
    fun importBackupFrom(uri: String) = settingsController.importBackupFrom(uri)
    fun importBackup(text: String) = settingsController.importBackup(text)
    fun checkForAppUpdate(currentVersion: String) =
        settingsController.checkForAppUpdate(currentVersion)
    fun downloadAppUpdate(
        canInstall: Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) = settingsController.downloadAppUpdate(
        canInstall, onInstallReady, onInstallPermissionNeeded,
    )
    fun markAppUpdateInstallFailed() = settingsController.markAppUpdateInstallFailed()

    // Home / Quick
    val probeState get() = homeController.probeState
    val searchState get() = homeController.searchState
    val queuedEvent get() = homeController.queuedEvent
    val downloadStarted get() = homeController.downloadStarted
    fun showProbePreview(state: ProbeState) = homeController.showProbePreview(state)
    fun showSearchPreview(state: SearchState) = homeController.showSearchPreview(state)
    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions? = null) =
        homeController.search(source, rawQuery, options)
    fun submitSearch(
        source: SearchSource,
        rawQuery: String,
        options: DownloadOptions,
    ) = homeController.submitSearch(source, rawQuery, options)
    fun selectSearchSource(source: SearchSource, currentQuery: String) =
        homeController.selectSearchSource(source, currentQuery)
    fun clearSearchHistory() = homeController.clearSearchHistory()
    fun removeSearchHistory(entry: SearchHistoryEntry) =
        homeController.removeSearchHistory(entry)
    fun clearSearchResults() = homeController.clearSearchResults()
    fun cancelSearch() = homeController.cancelSearch()
    fun analyze(
        rawInput: String,
        options: DownloadOptions? = null,
        previewEntry: PlaylistEntry? = null,
    ) = homeController.analyze(rawInput, options, previewEntry)
    fun cancelProbe() = homeController.cancelProbe()
    fun clearProbe() = homeController.clearProbe()
    fun rememberLastChoices(options: DownloadOptions) =
        homeController.rememberLastChoices(options)
    fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ) = homeController.enqueueMetadata(
        url, metadata, selectedEntries, options, scheduledAtMillis, wifiOnly,
        chargingOnly, perItemOptions,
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
    fun enqueueUrls(
        rawInput: String,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
        orderedUrls: List<String>? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ) = homeController.enqueueUrls(
        rawInput, options, scheduledAtMillis, rememberChoices, notify,
        orderedUrls, perItemOptions,
    )
    suspend fun enqueueUrlsNow(
        rawInput: String,
        urls: List<String>? = null,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
        titleFallback: (String) -> String = { it },
        rememberQuickPreset: Boolean = false,
    ): QueuedEvent? = homeController.enqueueUrlsNow(
        rawInput, urls, options, scheduledAtMillis,
        rememberChoices, notify, titleFallback, rememberQuickPreset,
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
    val queueTasks get() = downloadsController.queueTasks
    val historyTasks get() = downloadsController.historyTasks
    val recentTasks get() = downloadsController.recentTasks
    val storageTasks get() = downloadsController.storageTasks
    val activeCount get() = downloadsController.activeCount
    fun task(taskId: String) = downloadsController.task(taskId)
    fun logs(taskId: String) = downloadsController.logs(taskId)
    suspend fun provenanceJson(taskId: String): String =
        downloadsController.provenanceJson(taskId)
    fun pause(taskId: String) = downloadsController.pause(taskId)
    fun resume(taskId: String) = downloadsController.resume(taskId)
    fun cancel(taskId: String) = downloadsController.cancel(taskId)
    fun retry(taskId: String) = downloadsController.retry(taskId)
    fun remove(taskId: String, deleteFile: Boolean) =
        downloadsController.remove(taskId, deleteFile)
    fun reorder(taskId: String, direction: Int) =
        downloadsController.reorder(taskId, direction)
    fun pauseAll() = downloadsController.pauseAll()
    fun resumeAll() = downloadsController.resumeAll()
    fun cancelAll() = downloadsController.cancelAll()
    fun cancelQueued(taskIds: List<String>) = downloadsController.cancelQueued(taskIds)
    fun clearHistory() = downloadsController.clearHistory()
    fun clearLogs() = downloadsController.clearLogs()
    fun clearTaskLogs(taskId: String) = downloadsController.clearTaskLogs(taskId)

    // Cookies
    val cookieProfiles get() = cookiesController.cookieProfiles
    fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit = {},
    ) = cookiesController.saveCookieProfile(
        existingId, label, siteKey, records, captureMode, isDefaultForSite, onComplete,
    )
    fun importCookies(
        label: String,
        text: String,
        domainFilter: String,
        isDefaultForSite: Boolean,
    ) = cookiesController.importCookies(label, text, domainFilter, isDefaultForSite)
    suspend fun exportCookies(profileId: String): String =
        cookiesController.exportCookies(profileId)
    fun deleteCookieProfile(profileId: String) =
        cookiesController.deleteCookieProfile(profileId)
    fun setDefaultCookieProfile(profileId: String, isDefault: Boolean) =
        cookiesController.setDefaultCookieProfile(profileId, isDefault)
    fun testCookieProfile(profileId: String) =
        cookiesController.testCookieProfile(profileId)
    fun clearCookieProfiles() = cookiesController.clearCookieProfiles()

    fun showMessage(message: String) = messageSink.show(message)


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
