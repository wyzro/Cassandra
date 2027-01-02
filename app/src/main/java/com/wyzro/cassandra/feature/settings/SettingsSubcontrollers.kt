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
import com.wyzro.cassandra.core.util.DocumentTooLargeException
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.launchGuarded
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
        scope.launchGuarded(messages) { templatesRepository.delete(id) }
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
        scope.launchGuarded(messages) { observedSourcesRepository.delete(id) }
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
        scope.launchGuarded {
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
        scope.launchGuarded(messages) {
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
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) {
                        throw failure
                    }
                    messages.show(
                        failure.message
                            ?: platform.string(R.string.msg_engine_update_failed),
                    )
                }
        }
    }

    fun initializeEngine() {
        scope.launchGuarded(messages) {
            runCatching { engine.initialize() }
                .onSuccess {
                    settingsRepository.update {
                        it.copy(engineVersion = engine.version())
                    }
                    messages.showRes(R.string.msg_engine_ready, engine.version())
                }
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) {
                        throw failure
                    }
                    messages.show(
                        failure.message
                            ?: platform.string(R.string.msg_engine_init_failed),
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

    /**
     * One export at a time, from preparation until the picker result
     * arrives: a second tap must not export again or launch a second
     * picker over the first.
     */
    private val exportInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    // Any export failure must release the single-flight guard before
    // it propagates to the guarded launch for reporting.
    @Suppress("TooGenericExceptionCaught")
    fun prepareBackupExport(onReady: () -> Unit) {
        if (!exportInFlight.compareAndSet(false, true)) return
        scope.launchGuarded(messages) {
            try {
                pendingBackupText = backupManager.export()
                onReady()
            } catch (error: Exception) {
                pendingBackupText = null
                exportInFlight.set(false)
                throw error
            }
        }
    }

    fun writePendingBackup(uri: String?) {
        // No pending text means no picker result is expected (an export
        // may still be preparing); releasing the guard here would let a
        // second export overlap the first.
        val text = pendingBackupText ?: return
        pendingBackupText = null
        exportInFlight.set(false)
        if (uri == null) return
        scope.launch {
            runCatching { backupFiles.write(uri, text) }
                .onSuccess {
                    messages.showRes(R.string.ui_backup_exported_without_cookie_profiles)
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) {
                        throw error
                    }
                    messages.show(error.message ?: "Backup export failed.")
                }
        }
    }

    fun importBackupFrom(uri: String) {
        scope.launch {
            val text = runCatchingCancellable { backupFiles.read(uri) }
                .getOrElse { error ->
                    messages.showRes(
                        if (error is DocumentTooLargeException) {
                            R.string.ui_backup_file_is_too_large
                        } else {
                            R.string.ui_could_not_read_that_backup_file
                        },
                    )
                    return@launch
                }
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

    /** Refresh requested while one was running, e.g. a channel switch. */
    private val pendingBannerRefresh =
        java.util.concurrent.atomic.AtomicReference<String?>(null)

    private var lastCurrentVersion = ""

    fun checkForAppUpdate(currentVersion: String) {
        if (_appUpdateState.value.busy) return
        lastCurrentVersion = currentVersion
        _appUpdateState.update {
            it.copy(phase = "checking", errorKind = "", progress = -1f)
        }
        scope.launchGuarded(
            onFailure = {
                _appUpdateState.update {
                    it.copy(
                        phase = "error",
                        progress = -1f,
                        errorKind = UpdateErrorKind.NETWORK.name,
                    )
                }
            },
        ) {
            val channel = settingsRepository.current().appUpdateChannel
            runCatching {
                appUpdates.check(currentVersion, channel, forceRefresh = true)
            }
                .onSuccess { info ->
                    recordCheck(channel, info, currentVersion, manual = true)
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) {
                        throw error
                    }
                    _appUpdateState.update {
                        it.copy(
                            phase = "error",
                            progress = -1f,
                            errorKind = (error as? UpdateException)?.kind?.name
                                ?: UpdateErrorKind.NETWORK.name,
                        )
                    }
                    recordCheckFailure(channel)
                }
        }
    }

    /**
     * Shows the Home banner from the last check and, at most once per
     * [UpdateLogic.CHECK_INTERVAL_MILLIS],
     * checks again in the background. Offline or failed checks stay
     * silent and keep any cached banner. Safe to call on every Home
     * entry; the throttle and in-flight guard do the limiting. A call
     * made while a check is running (for example after switching the
     * update channel) is not dropped: it runs once the current check
     * finishes, so the new channel is checked too.
     */
    fun refreshUpdateBanner(currentVersion: String) {
        if (!bannerRefreshInFlight.compareAndSet(false, true)) {
            pendingBannerRefresh.set(currentVersion)
            return
        }
        scope.launchGuarded {
            try {
                var next: String? = currentVersion
                while (next != null) {
                    pendingBannerRefresh.set(null)
                    refreshBanner(next)
                    next = pendingBannerRefresh.get()
                }
            } finally {
                bannerRefreshInFlight.set(false)
            }
        }
    }

    private suspend fun refreshBanner(currentVersion: String) {
        lastCurrentVersion = currentVersion
        val logic = UpdateLogic
        val channel = settingsRepository.current().appUpdateChannel
        val record = bannerStore.load()
        val cached = record.info?.takeIf { info ->
            record.channel == channel &&
                logic.isNewer(info.version, currentVersion)
        }
        if (cached != null) {
            presentInfo(cached, currentVersion, record)
        } else {
            presentPinnedOrNull(currentVersion, record)
        }
        val due = record.channel != channel ||
            logic.isCheckDue(record.lastCheckMillis, clock())
        // A check may run while an update downloads; presentInfo
        // keeps the banner on the APK in flight and the newer
        // release takes over when the download finishes.
        if (!due || _appUpdateState.value.phase == "checking") return
        runCatching { appUpdates.check(currentVersion, channel) }
            .onSuccess { info -> recordCheck(channel, info, currentVersion) }
            .onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) {
                    throw error
                }
                recordCheckFailure(channel)
            }
    }

    /**
     * Persists a failed check against the channel that was attempted,
     * so the retry throttle also holds on the first run and right
     * after a channel switch instead of retrying on every launch
     * while offline. A cached update from another channel is dropped
     * rather than relabelled as this channel's result; a dismissal
     * made during the check survives because the record is reloaded.
     */
    private fun recordCheckFailure(channel: AppUpdateChannel) {
        val record = bannerStore.load()
        val retryAt = clock() - UpdateLogic.CHECK_INTERVAL_MILLIS +
            UpdateLogic.CHECK_RETRY_MILLIS
        bannerStore.save(
            record.copy(
                lastCheckMillis = retryAt,
                channel = channel,
                info = record.info.takeIf { record.channel == channel },
            ),
        )
    }

    /** Persists a check result and updates the banner to match. */
    private fun recordCheck(
        channel: AppUpdateChannel,
        info: UpdateInfo?,
        currentVersion: String,
        manual: Boolean = false,
    ) {
        val record = bannerStore.load().copy(
            lastCheckMillis = clock(),
            channel = channel,
            info = info,
        )
        bannerStore.save(record)
        if (info == null) {
            val pinned = pinnedInfo()
            if (pinned != null) {
                showBannerUnlessSnoozed(pinned, currentVersion, record)
            } else {
                _updateBannerState.value = null
                if (manual) {
                    _appUpdateState.value = AppUpdateState(phase = "latest")
                }
            }
        } else {
            presentInfo(info, currentVersion, record)
        }
    }

    /**
     * The update a download already owns: one in flight or already
     * downloaded. The banner never advertises a different version
     * than the APK that would actually install.
     */
    private fun pinnedInfo(): UpdateInfo? {
        val state = _appUpdateState.value
        return state.info?.takeIf {
            state.phase in ACTIVE_PHASES ||
                state.downloadedApkPath.isNotBlank()
        }
    }

    private fun presentPinnedOrNull(
        currentVersion: String,
        record: UpdateBannerRecord,
    ) {
        val pinned = pinnedInfo()
        if (pinned != null) {
            showBannerUnlessSnoozed(pinned, currentVersion, record)
        } else if (_appUpdateState.value.phase !in ACTIVE_PHASES) {
            _updateBannerState.value = null
        }
    }

    /**
     * Makes [info] the shared update state so the banner and About
     * download the same release. A newer release found while an older
     * one is downloading does not advance the banner past the APK in
     * flight; it takes over when that download finishes. A newer
     * release found after an older APK was downloaded invalidates
     * the downloaded APK instead of advertising the new version
     * while Install would install the old one.
     */
    private fun presentInfo(
        info: UpdateInfo,
        currentVersion: String,
        record: UpdateBannerRecord,
    ) {
        val pinned = pinnedInfo()
        if (pinned != null) {
            val comparison =
                UpdateLogic.compareVersions(info.version, pinned.version)
            when {
                comparison != null && comparison < 0 -> {
                    showBannerUnlessSnoozed(pinned, currentVersion, record)
                    return
                }
                comparison != null && comparison > 0 -> {
                    if (_appUpdateState.value.phase == "downloading") {
                        showBannerUnlessSnoozed(
                            pinned,
                            currentVersion,
                            record,
                        )
                        return
                    }
                    _appUpdateState.value = AppUpdateState(
                        phase = "available",
                        info = info,
                    )
                }
                else -> {
                    if (_appUpdateState.value.phase !in ACTIVE_PHASES &&
                        _appUpdateState.value.downloadedApkPath.isBlank()
                    ) {
                        adoptInfo(info)
                    }
                }
            }
        } else {
            adoptInfo(info)
        }
        showBannerUnlessSnoozed(info, currentVersion, record)
    }

    private fun adoptInfo(info: UpdateInfo) {
        val state = _appUpdateState.value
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
        if (snoozed) {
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
     * a very old one only hides until the next launch. The snooze is
     * respected while a download runs or waits to install; the
     * download itself is unaffected and stays in About.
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
     * [canInstall] is read again when the download finishes, so the
     * permission route is taken whenever installing is not allowed
     * at that moment instead of leaving a downloaded update with no
     * next step. [onInstallReady] and [onInstallPermissionNeeded]
     * are UI intents.
     */
    fun downloadAppUpdate(
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) {
        val state = _appUpdateState.value
        if (state.busy) return
        var info = state.info ?: return
        // A newer release recorded since this APK was downloaded
        // replaces it; never install the older file.
        val recorded = bannerStore.load().info
        if (recorded != null &&
            UpdateLogic.isNewer(recorded.version, info.version)
        ) {
            info = recorded
            _appUpdateState.value = AppUpdateState(
                phase = "available",
                info = recorded,
            )
        }
        val existing = _appUpdateState.value.downloadedApkPath
            .takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { it.isFile }
        if (existing != null) {
            if (canInstall()) {
                onInstallReady(existing)
            } else {
                onInstallPermissionNeeded()
            }
            return
        }
        val downloadingInfo = info
        _appUpdateState.update {
            it.copy(
                phase = "downloading",
                info = downloadingInfo,
                errorKind = "",
                progress = 0f,
                downloadedApkPath = "",
            )
        }
        scope.launchGuarded(
            onFailure = {
                if (_appUpdateState.value.phase == "downloading") {
                    _appUpdateState.update {
                        it.copy(
                            phase = "error",
                            progress = -1f,
                            errorKind = UpdateErrorKind.NETWORK.name,
                        )
                    }
                }
            },
        ) {
            runCatchingCancellable {
                appUpdates.download(downloadingInfo) { progress ->
                    _appUpdateState.update { it.copy(progress = progress) }
                }
            }.onSuccess { apk ->
                // A newer release recorded during the download takes
                // over now; the older APK is not offered for install.
                val newer = bannerStore.load().info?.takeIf {
                    UpdateLogic.isNewer(it.version, downloadingInfo.version)
                }
                if (newer != null) {
                    _appUpdateState.value = AppUpdateState(
                        phase = "available",
                        info = newer,
                    )
                    if (lastCurrentVersion.isNotBlank()) {
                        showBannerUnlessSnoozed(
                            newer,
                            lastCurrentVersion,
                            bannerStore.load(),
                        )
                    }
                    return@onSuccess
                }
                _appUpdateState.update {
                    it.copy(
                        phase = "ready",
                        progress = -1f,
                        downloadedApkPath = apk.absolutePath,
                    )
                }
                if (canInstall()) {
                    onInstallReady(apk)
                } else {
                    onInstallPermissionNeeded()
                }
            }.onFailure { error ->
                val newer = bannerStore.load().info?.takeIf {
                    UpdateLogic.isNewer(it.version, downloadingInfo.version)
                }
                if (newer != null) {
                    _appUpdateState.value = AppUpdateState(
                        phase = "available",
                        info = newer,
                    )
                    if (lastCurrentVersion.isNotBlank()) {
                        showBannerUnlessSnoozed(
                            newer,
                            lastCurrentVersion,
                            bannerStore.load(),
                        )
                    }
                } else {
                    _appUpdateState.update {
                        it.copy(
                            phase = "error",
                            progress = -1f,
                            errorKind = (error as? UpdateException)
                                ?.kind?.name
                                ?: UpdateErrorKind.NETWORK.name,
                        )
                    }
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
