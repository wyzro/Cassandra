package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.InMemoryUpdateBannerStore
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.UpdateBannerRecord
import com.wyzro.cassandra.core.domain.UpdateBannerStore
import com.wyzro.cassandra.core.domain.UpdateLogic
import com.wyzro.cassandra.core.domain.UpdateSeverity
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.UpdateErrorKind
import com.wyzro.cassandra.core.model.UpdateException
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.feature.MessageSink
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TemplatesController(
    private val scope: CoroutineScope,
    private val templatesRepository: TemplateRepository,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) {
        val error = Arguments.validateCustomArgumentText(arguments)
            ?: options?.let { Arguments.validateFormOptions(it) }
        if (error != null) {
            messages.show(error)
            return
        }
        scope.launch {
            runCatching {
                templatesRepository.save(
                    id = id,
                    name = name.trim().ifBlank {
                        platform.string(R.string.msg_custom_template)
                    },
                    arguments = arguments.trim(),
                    options = options,
                )
            }.onSuccess {
                messages.showRes(R.string.ui_template_saved)
            }.onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                messages.showRes(R.string.msg_could_not_save_template)
            }
        }
    }

    fun deleteTemplate(id: String) {
        scope.launch { templatesRepository.delete(id) }
    }
}

class ObservedSourcesController(
    private val scope: CoroutineScope,
    private val observedSourcesRepository: ObservedSourceRepository,
    private val settingsRepository: SettingsRepository,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) {
        if (!Urls.isSafeWebUrl(url.trim())) {
            messages.showRes(R.string.msg_could_not_save_observed_source)
            return
        }
        Arguments.validateFormOptions(options)?.let { error ->
            messages.show(error)
            return
        }
        scope.launch {
            runCatching {
                observedSourcesRepository.save(
                    id = id,
                    label = label.trim().ifBlank {
                        Urls.displayHost(url).ifBlank {
                            platform.string(R.string.msg_observed_source_default)
                        }
                    },
                    url = url.trim(),
                    options = options,
                    destinationUri = settingsRepository.current().destinationUri,
                    intervalMinutes = intervalMinutes.coerceAtLeast(15),
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    enabled = enabled,
                )
                platform.schedulePeriodic()
            }.onSuccess {
                messages.showRes(R.string.ui_observed_source_saved)
            }.onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                messages.showRes(R.string.msg_could_not_save_observed_source)
            }
        }
    }

    fun deleteObservedSource(id: String) {
        scope.launch { observedSourcesRepository.delete(id) }
    }

    fun checkObservedSourcesNow() {
        platform.checkObservedSourcesNow()
        messages.showRes(R.string.ui_checking_observed_sources)
    }
}

class EngineMaintenanceController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val engine: EngineGateway,
    private val downloads: DownloadGateway,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    fun refreshEngineVersion() {
        scope.launch {
            val actual = engine.version()
            if (settingsRepository.current().engineVersion != actual) {
                settingsRepository.update { it.copy(engineVersion = actual) }
            }
        }
    }

    suspend fun ensureEngineFresh() {
        val current = settingsRepository.current()
        if (!engine.isStale(engine.version())) return
        if (!current.autoCheckEngineUpdates && !current.autoUpdateEngine) return
        val freshness = try {
            engine.ensureFresh(current.updateChannel)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.isProgrammingError()) throw error
            return
        }
        settingsRepository.update {
            it.copy(
                engineVersion = freshness.versionAfter,
                engineLastCheckedMillis = System.currentTimeMillis(),
                engineLastUpdatedMillis = if (
                    freshness.status == EngineFreshnessStatus.UPDATED
                ) {
                    System.currentTimeMillis()
                } else {
                    it.engineLastUpdatedMillis
                },
            )
        }
        if (freshness.status != EngineFreshnessStatus.CURRENT) {
            messages.show(freshness.message)
        }
    }

    fun updateEngine() {
        scope.launch {
            runCatching {
                if (downloads.runningCount() > 0) {
                    throw IllegalStateException(
                        platform.string(R.string.msg_pause_before_engine_update),
                    )
                }
                val result = engine.update(
                    settingsRepository.current().updateChannel,
                )
                settingsRepository.update {
                    it.copy(
                        engineVersion = engine.version(),
                        engineLastCheckedMillis = System.currentTimeMillis(),
                        engineLastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
                result
            }.onSuccess(messages::show)
                .onFailure {
                    messages.show(
                        it.message ?: platform.string(R.string.msg_engine_update_failed),
                    )
                }
        }
    }

    fun initializeEngine() {
        scope.launch {
            runCatching { engine.initialize() }
                .onSuccess {
                    settingsRepository.update {
                        it.copy(engineVersion = engine.version())
                    }
                    messages.showRes(R.string.msg_engine_ready, engine.version())
                }
                .onFailure {
                    messages.show(
                        it.message ?: platform.string(R.string.msg_engine_init_failed),
                    )
                }
        }
    }
}

class BackupController(
    private val scope: CoroutineScope,
    private val backupManager: BackupManager,
    private val backupFiles: BackupFileStore,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    suspend fun exportBackup(): String = backupManager.export()

    /** Export text held across the document-picker round trip. */
    private var pendingBackupText: String? = null

    fun prepareBackupExport(onReady: () -> Unit) {
        scope.launch {
            pendingBackupText = backupManager.export()
            onReady()
        }
    }

    fun writePendingBackup(uri: String?) {
        val text = pendingBackupText
        pendingBackupText = null
        if (uri == null || text == null) return
        scope.launch {
            runCatching { backupFiles.write(uri, text) }
                .onSuccess {
                    messages.showRes(R.string.ui_backup_exported_without_cookie_profiles)
                }
                .onFailure { error ->
                    messages.show(error.message ?: "Backup export failed.")
                }
        }
    }

    fun importBackupFrom(uri: String) {
        scope.launch {
            val text = runCatching { backupFiles.read(uri) }.getOrDefault("")
            if (text.isBlank()) {
                messages.showRes(R.string.ui_the_selected_backup_file_is_empty)
            } else {
                importBackup(text)
            }
        }
    }

    fun importBackup(text: String) {
        scope.launch {
            runCatching {
                backupManager.import(
                    text = text,
                    defaultTemplateName = platform.string(R.string.msg_custom_template),
                    defaultObservedSourceName =
                        platform.string(R.string.msg_observed_source_default),
                )
            }.onSuccess { result ->
                val restored =
                    platform.string(R.string.ui_backup_restored_cookie_profiles_were_not_include)
                val notes = buildList {
                    if (result.migratedSecrets) {
                        add(platform.string(R.string.msg_backup_secrets_moved))
                    }
                    if (result.adjustedSettings) {
                        add(platform.string(R.string.msg_backup_defaults_cleared))
                    }
                    if (result.skipped.isNotEmpty()) {
                        val joined = result.skipped.take(3).joinToString(", ")
                        val names = if (result.skipped.size > 3) {
                            platform.quantityString(
                                R.plurals.msg_backup_skipped_more,
                                result.skipped.size - 3,
                                joined,
                                result.skipped.size - 3,
                            )
                        } else {
                            joined
                        }
                        add(
                            platform.quantityString(
                                R.plurals.msg_backup_skipped_items,
                                result.skipped.size,
                                result.skipped.size,
                                names,
                            ),
                        )
                    }
                }
                messages.show((listOf(restored) + notes).joinToString(" "))
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                messages.show(
                    Redaction.redact(
                        error.message ?: platform.string(R.string.msg_could_not_restore_backup),
                    ),
                )
            }
        }
    }
}

class AppUpdateController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val appUpdates: AppUpdateGateway,
    private val bannerStore: UpdateBannerStore =
        InMemoryUpdateBannerStore(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _appUpdateState = MutableStateFlow(AppUpdateState())
    val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

    private val _updateBannerState = MutableStateFlow<UpdateBannerState?>(null)
    val updateBannerState: StateFlow<UpdateBannerState?> =
        _updateBannerState.asStateFlow()

    /** Very-old prompts dismissed for this session only. */
    private var sessionSnoozedVersion = ""
    private val bannerRefreshInFlight =
        java.util.concurrent.atomic.AtomicBoolean(false)

    fun checkForAppUpdate(currentVersion: String) {
        if (_appUpdateState.value.busy) return
        _appUpdateState.update { it.copy(phase = "checking", errorKind = "") }
        scope.launch {
            val channel = settingsRepository.current().appUpdateChannel
            runCatching {
                appUpdates.check(currentVersion, channel)
            }
                .onSuccess { info ->
                    _appUpdateState.value = if (info == null) {
                        AppUpdateState(phase = "latest")
                    } else {
                        AppUpdateState(phase = "available", info = info)
                    }
                    recordCheck(channel, info, currentVersion)
                }
                .onFailure { error ->
                    _appUpdateState.value = AppUpdateState(
                        phase = "error",
                        errorKind = (error as? UpdateException)?.kind?.name
                            ?: UpdateErrorKind.NETWORK.name,
                    )
                }
        }
    }

    /**
     * Shows the Home banner from the last check and, at most once per
     * [UpdateLogic.CHECK_INTERVAL_MILLIS],
     * checks again in the background. Offline or failed checks stay
     * silent and keep any cached banner. Safe to call on every Home
     * entry; the throttle and in-flight guard do the limiting.
     */
    fun refreshUpdateBanner(currentVersion: String) {
        if (!bannerRefreshInFlight.compareAndSet(false, true)) return
        scope.launch {
            try {
                refreshBanner(currentVersion)
            } finally {
                bannerRefreshInFlight.set(false)
            }
        }
    }

    private suspend fun refreshBanner(currentVersion: String) {
        val logic = UpdateLogic
        val channel = settingsRepository.current().appUpdateChannel
        val record = bannerStore.load()
        val cached = record.info?.takeIf { info ->
            record.channel == channel &&
                logic.isNewer(info.version, currentVersion)
        }
        if (cached != null) {
            adoptInfo(cached)
            showBannerUnlessSnoozed(cached, currentVersion, record)
        } else if (_appUpdateState.value.phase !in ACTIVE_PHASES) {
            _updateBannerState.value = null
        }
        val due = record.channel != channel ||
            logic.isCheckDue(record.lastCheckMillis, clock())
        if (!due || _appUpdateState.value.busy) return
        runCatching { appUpdates.check(currentVersion, channel) }
            .onSuccess { info -> recordCheck(channel, info, currentVersion) }
            .onFailure {
                // Fail soft: keep the cached banner, retry in an hour
                // instead of on every launch while offline.
                val retryAt = clock() - logic.CHECK_INTERVAL_MILLIS +
                    logic.CHECK_RETRY_MILLIS
                // Reload so a dismissal made during the check survives.
                bannerStore.save(
                    bannerStore.load().copy(lastCheckMillis = retryAt),
                )
            }
    }

    /** Persists a check result and updates the banner to match. */
    private fun recordCheck(
        channel: AppUpdateChannel,
        info: UpdateInfo?,
        currentVersion: String,
    ) {
        val record = bannerStore.load().copy(
            lastCheckMillis = clock(),
            channel = channel,
            info = info,
        )
        bannerStore.save(record)
        if (info == null) {
            if (_appUpdateState.value.phase !in ACTIVE_PHASES) {
                _updateBannerState.value = null
            }
        } else {
            adoptInfo(info)
            showBannerUnlessSnoozed(info, currentVersion, record)
        }
    }

    /**
     * Makes [info] the shared update state so the banner and About
     * download the same release, without clobbering a download that
     * already finished.
     */
    private fun adoptInfo(info: UpdateInfo) {
        val state = _appUpdateState.value
        if (state.phase in ACTIVE_PHASES ||
            state.downloadedApkPath.isNotBlank()
        ) {
            return
        }
        if (state.info?.version != info.version || state.phase != "available") {
            _appUpdateState.value = AppUpdateState(
                phase = "available",
                info = info,
            )
        }
    }

    private fun showBannerUnlessSnoozed(
        info: UpdateInfo,
        currentVersion: String,
        record: UpdateBannerRecord,
    ) {
        val logic = UpdateLogic
        val snoozed = logic.isSnoozed(
            record.snoozedVersion,
            record.snoozedUntilMillis,
            info.version,
            clock(),
        ) || logic.compareVersions(sessionSnoozedVersion, info.version) == 0
        if (snoozed && _appUpdateState.value.phase !in ACTIVE_PHASES) {
            _updateBannerState.value = null
            return
        }
        _updateBannerState.value = UpdateBannerState(
            version = info.version,
            currentVersion = currentVersion,
            severity = logic.severity(
                currentVersion,
                info.version,
                info.installedPublishedAtMillis,
                clock(),
            ),
        )
    }

    /**
     * "Later": a normal update snoozes that version for
     * [UpdateLogic.SNOOZE_MILLIS];
     * a very old one only hides until the next launch.
     */
    fun dismissUpdateBanner() {
        val banner = _updateBannerState.value ?: return
        if (banner.severity ==
            UpdateSeverity.VERY_OLD
        ) {
            sessionSnoozedVersion = banner.version
        } else {
            val record = bannerStore.load()
            bannerStore.save(
                record.copy(
                    snoozedVersion = banner.version,
                    snoozedUntilMillis = clock() +
                        UpdateLogic
                            .SNOOZE_MILLIS,
                ),
            )
        }
        _updateBannerState.value = null
    }

    private companion object {
        /** Phases where a download owns the update UI. */
        val ACTIVE_PHASES = setOf("downloading", "ready")
    }

/**
     * Downloads the update APK, or reuses an already-downloaded one.
     * [onInstallReady] and [onInstallPermissionNeeded] are UI intents.
     */
    fun downloadAppUpdate(
        canInstall: Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) {
        val state = _appUpdateState.value
        if (state.busy) return
        val info = state.info ?: return
        val existing = state.downloadedApkPath
            .takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { it.isFile }
        if (existing != null) {
            if (canInstall) onInstallReady(existing) else onInstallPermissionNeeded()
            return
        }
        _appUpdateState.update {
            it.copy(phase = "downloading", errorKind = "", progress = 0f)
        }
        scope.launch {
            runCatchingCancellable {
                appUpdates.download(info) { progress ->
                    _appUpdateState.update { it.copy(progress = progress) }
                }
            }.onSuccess { apk ->
                _appUpdateState.update {
                    it.copy(
                        phase = "ready",
                        progress = -1f,
                        downloadedApkPath = apk.absolutePath,
                    )
                }
                onInstallReady(apk)
            }.onFailure { error ->
                _appUpdateState.update {
                    it.copy(
                        phase = "error",
                        progress = -1f,
                        errorKind = (error as? UpdateException)?.kind?.name
                            ?: UpdateErrorKind.NETWORK.name,
                    )
                }
            }
        }
    }

    fun markAppUpdateInstallFailed() {
        _appUpdateState.update {
            it.copy(phase = "error", errorKind = UpdateErrorKind.PACKAGE.name)
        }
    }
}
