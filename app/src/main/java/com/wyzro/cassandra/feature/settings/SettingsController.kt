package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EmptyStabilityGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.InMemoryUpdateBannerStore
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.SettingsUpdater
import com.wyzro.cassandra.core.domain.StabilityGateway
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.domain.UpdateBannerStore
import com.wyzro.cassandra.core.domain.UpdateSeverity
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.launchGuarded
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** App self-update state; held here so scrolling or leaving the About
 * category never cancels a check or download. */
data class AppUpdateState(
    val phase: String = "idle",
    val info: UpdateInfo? = null,
    val progress: Float = -1f,
    val downloadedApkPath: String = "",
    val errorKind: String = "",
) {
    val busy: Boolean get() = phase == "checking" || phase == "downloading"
}

/** Home update banner; null state means no banner is shown. */
data class UpdateBannerState(
    val version: String,
    val currentVersion: String,
    val severity: UpdateSeverity,
)

/**
 * Settings state and coordination. Templates, observed sources, engine
 * maintenance, backup, and app updates live in focused controllers.
 */
class SettingsController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    templatesRepository: TemplateRepository,
    observedSourcesRepository: ObservedSourceRepository,
    private val tasks: TaskRepository,
    private val engine: EngineGateway,
    private val downloads: DownloadGateway,
    backupManager: BackupManager,
    private val backupFiles: BackupFileStore,
    private val temporaryFiles: TemporaryFileCleaner,
    appUpdates: AppUpdateGateway,
    private val platform: PlatformActions,
    private val messages: MessageSink,
    stability: StabilityGateway = EmptyStabilityGateway,
    updateBannerStore: UpdateBannerStore =
        InMemoryUpdateBannerStore(),
    updateClock: () -> Long = System::currentTimeMillis,
) : SettingsUpdater {
    private val templatesController = TemplatesController(
        scope, templatesRepository, platform, messages,
    )
    private val observedSourcesController = ObservedSourcesController(
        scope, observedSourcesRepository, settingsRepository, platform, messages,
    )
    private val engineMaintenance = EngineMaintenanceController(
        scope, settingsRepository, engine, downloads, platform, messages,
    )
    private val backupController = BackupController(
        scope, backupManager, backupFiles, platform, messages,
    )
    private val appUpdateController = AppUpdateController(
        scope, settingsRepository, appUpdates, updateBannerStore, updateClock,
    )
    private val healthController = SettingsHealthController(
        scope = scope,
        settingsRepository = settingsRepository,
        tasks = tasks,
        engine = engine,
        downloads = downloads,
        temporaryFiles = temporaryFiles,
        backupFiles = backupFiles,
        platform = platform,
        messages = messages,
        stability = stability,
    )

    val settingsState: StateFlow<SettingsState> = settingsRepository.settings
        .map<AppSettings, SettingsState> { SettingsState.Loaded(it) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), SettingsState.Loading)

    override val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val templates: StateFlow<List<TemplateUi>> = templatesRepository.observeAll()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val observedSources: StateFlow<List<ObservedSourceUi>> =
        observedSourcesRepository.observeAll()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val secureScreen: StateFlow<Boolean> = settings.map { it.secureScreen }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)
    val reduceMotion: StateFlow<Boolean> = settings.map { it.reduceMotion }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)
    val notificationsEnabled: StateFlow<Boolean> =
        settings.map { it.notificationsEnabled }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), true)
    val retentionDays: StateFlow<Int> = settings.map { it.privacy.retentionDays }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    val engineState = engine.state
    val healthState: StateFlow<HealthState> = healthController.state
    val settingsRecovery = settingsRepository.recoveryState
    val appUpdateState: StateFlow<AppUpdateState> = appUpdateController.appUpdateState
    val updateBannerState: StateFlow<UpdateBannerState?> =
        appUpdateController.updateBannerState

    fun restoreCorruptSettings() {
        scope.launchGuarded(messages) {
            val restored = settingsRepository.restoreCorruptSettings()
            messages.showRes(
                if (restored) {
                    R.string.settings_recovery_restored
                } else {
                    R.string.settings_recovery_restore_failed
                },
            )
        }
    }

    fun discardCorruptSettings() {
        scope.launchGuarded(messages) { settingsRepository.discardCorruptSettings() }
    }

    suspend fun currentSettings(): AppSettings = settingsRepository.current()

    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launchGuarded(messages) {
            val current = settingsRepository.current()
            val preview = transform(current)
            val error = Arguments.validateOptions(preview.defaultOptions)
            if (error != null &&
                argumentFieldsChanged(current.defaultOptions, preview.defaultOptions)
            ) {
                messages.show(error)
                return@launchGuarded
            }
            runCatching { settingsRepository.update(transform) }
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    messages.showRes(R.string.msg_could_not_save_settings)
                }
        }
    }

    private fun argumentFieldsChanged(before: DownloadOptions, after: DownloadOptions): Boolean {
        return before.customArguments != after.customArguments ||
            before.customCommand != after.customCommand ||
            before.extractorArguments != after.extractorArguments ||
            before.jsRuntime != after.jsRuntime ||
            before.filenameTemplate != after.filenameTemplate ||
            before.poToken != after.poToken
    }

    override suspend fun ensureEngineFresh() = engineMaintenance.ensureEngineFresh()
    fun refreshEngineVersion() = engineMaintenance.refreshEngineVersion()
    fun updateEngine() = engineMaintenance.updateEngine()
    fun initializeEngine() = engineMaintenance.initializeEngine()

    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) =
        templatesController.saveTemplate(id, name, arguments, options)
    fun deleteTemplate(id: String) = templatesController.deleteTemplate(id)

    fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) = observedSourcesController.saveObservedSource(
        id, label, url, options, intervalMinutes, wifiOnly, chargingOnly, enabled,
    )
    fun deleteObservedSource(id: String) = observedSourcesController.deleteObservedSource(id)
    fun checkObservedSourcesNow() = observedSourcesController.checkObservedSourcesNow()

    fun clearTemporaryFiles() {
        scope.launchGuarded(messages) {
            temporaryFiles.clear { tasks.protectedTaskIds() }
            messages.showRes(R.string.ui_cache_and_finished_temporary_files_cleared)
        }
    }

    fun clearDownloadArchive() {
        scope.launchGuarded(messages) {
            tasks.clearDownloadArchive()
            messages.showRes(R.string.ui_download_archive_cleared)
        }
    }

    suspend fun exportBackup(): String = backupController.exportBackup()
    fun prepareBackupExport(onReady: () -> Unit) = backupController.prepareBackupExport(onReady)
    fun writePendingBackup(uri: String?) = backupController.writePendingBackup(uri)
    fun importBackupFrom(uri: String) = backupController.importBackupFrom(uri)
    fun importBackup(text: String) = backupController.importBackup(text)

    fun checkForAppUpdate(currentVersion: String) =
        appUpdateController.checkForAppUpdate(currentVersion)
    fun downloadAppUpdate(
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) = appUpdateController.downloadAppUpdate(
        canInstall, onInstallReady, onInstallPermissionNeeded,
    )
    fun markAppUpdateInstallFailed() = appUpdateController.markAppUpdateInstallFailed()
    fun refreshUpdateBanner(currentVersion: String) =
        appUpdateController.refreshUpdateBanner(currentVersion)
    fun dismissUpdateBanner() = appUpdateController.dismissUpdateBanner()

    fun runHealthCheck(snapshot: HealthPlatformSnapshot, cookies: HealthCookieSummary) =
        healthController.runHealthCheck(snapshot, cookies)
    fun repairApp() = healthController.repair()
    fun verifyDownloads() = healthController.verifyDownloads()
    fun prepareDiagnosticsExport(request: HealthDiagnosticsRequest, onReady: () -> Unit) =
        healthController.prepareDiagnosticsExport(request, onReady)
    fun writePendingDiagnostics(uri: String?) =
        healthController.writePendingDiagnostics(uri)

    // Only the newest provider test may report: editing the address
    // re-enables the test button while an earlier ping is still in
    // flight, and that stale result must not overwrite the new one.
    private val potPingGeneration =
        java.util.concurrent.atomic.AtomicLong(0)

    fun pingPotProvider(baseUrl: String, onResult: (PotPingResult) -> Unit) {
        // The result callback fires at most once, even when the ping
        // itself fails instead of returning a result, and not at all
        // once a newer test has superseded this one.
        val generation = potPingGeneration.incrementAndGet()
        val delivered = java.util.concurrent.atomic.AtomicBoolean(false)
        fun deliver(result: PotPingResult) {
            if (potPingGeneration.get() == generation &&
                delivered.compareAndSet(false, true)
            ) {
                onResult(result)
            }
        }
        scope.launchGuarded(
            onFailure = { deliver(PotPingResult.UNREACHABLE) },
        ) { deliver(engine.pingPotProvider(baseUrl)) }
    }

    fun normalizePotProviderUrl(baseUrl: String): String? =
        engine.normalizePotProviderUrl(baseUrl)

    fun canInstallPackages(): Boolean = platform.canInstallPackages()
    fun openPackageInstaller(apkPath: String): Boolean = platform.openPackageInstaller(apkPath)
    fun openInstallPermissionSettings(): Boolean = platform.openInstallPermissionSettings()
}
