package com.wyzro.cassandra.feature
import com.wyzro.cassandra.R

import android.app.Application
import android.net.ConnectivityManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.CookieProfileEntity
import com.wyzro.cassandra.core.data.TaskSummary
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.engine.EngineCanceledException
import com.wyzro.cassandra.core.engine.EngineExecutionException
import com.wyzro.cassandra.core.engine.EngineFreshnessStatus
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.security.hasSecrets
import com.wyzro.cassandra.core.security.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.worker.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

sealed interface SearchState {
    data object Idle : SearchState
    data class Searching(val source: SearchSource, val query: String) : SearchState
    data class Results(
        val source: SearchSource,
        val query: String,
        val entries: List<PlaylistEntry>,
    ) : SearchState
    data class Failed(val source: SearchSource, val query: String, val message: String) : SearchState
}

data class QueuedEvent(
    val taskIds: List<String>,
    val count: Int,
    val changeUrl: String?,
    val restoreInput: String,
)

sealed interface ProbeState {
    data object Idle : ProbeState
    data class Analyzing(val url: String, val previewEntry: PlaylistEntry? = null) : ProbeState
    data class Ready(val url: String, val metadata: MediaMetadata) : ProbeState
    data class Failed(
        val url: String,
        val message: String,
        val technicalDetail: String = "",
        val previewEntry: PlaylistEntry? = null,
    ) : ProbeState
}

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
 * Backups never carry secret option values: proxy credentials, tokens,
 * headers, custom arguments, and similar fields are blanked, and template
 * arguments are omitted entirely. They must be entered again after a
 * restore. Options that cannot be decoded are dropped rather than exported
 * raw.
 */
internal fun CassandraBackup.redactedForExport(json: Json): CassandraBackup {
    fun redactedOptionsJson(optionsJson: String): String {
        if (optionsJson.isBlank()) return ""
        val options = runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson)
        }.getOrNull() ?: return ""
        return json.encodeToString(options.withoutSecrets())
    }
    return copy(
        settings = settings.copy(defaultOptions = settings.defaultOptions.withoutSecrets()),
        templates = templates.map { template ->
            template.copy(arguments = "", optionsJson = redactedOptionsJson(template.optionsJson))
        },
        observedSources = observedSources.map { source ->
            source.copy(optionsJson = redactedOptionsJson(source.optionsJson))
        },
    )
}

internal fun CassandraBackup.containsSecrets(json: Json): Boolean {
    fun optionsHaveSecrets(optionsJson: String): Boolean {
        if (optionsJson.isBlank()) return false
        return runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson).hasSecrets()
        }.getOrDefault(false)
    }
    return settings.defaultOptions.hasSecrets() ||
        templates.any { it.arguments.isNotBlank() || optionsHaveSecrets(it.optionsJson) } ||
        observedSources.any { optionsHaveSecrets(it.optionsJson) }
}

sealed interface SettingsState {
    data object Loading : SettingsState
    data class Loaded(val settings: AppSettings) : SettingsState
}

class CassandraViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as CassandraApplication).container

    /** Survives Quick Download recreation so one share enqueues once. */
    val quickSubmitGate = SubmitGate()

    /**
     * UI settings state. [SettingsState.Loading] until DataStore first
     * emits; domain operations never read this flow, they load
     * [currentSettings] or query the DAO directly.
     */
    val settingsState: StateFlow<SettingsState> = container.settingsStore.settings
        .map<AppSettings, SettingsState> { SettingsState.Loaded(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState.Loading)

    val settings: StateFlow<AppSettings> = container.settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    /** Projection flows: no specJson ever reaches list UI. */
    val queueTasks: StateFlow<List<TaskSummary>> =
        container.database.downloadTasks().observeQueueSummaries()
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyTasks: StateFlow<List<TaskSummary>> =
        container.database.downloadTasks().observeHistorySummaries()
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentTasks: StateFlow<List<TaskSummary>> =
        container.database.downloadTasks().observeRecentSummaries()
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val storageTasks: StateFlow<List<TaskSummary>> =
        container.database.downloadTasks().observeStorageSummaries()
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeCount: StateFlow<Int> =
        container.database.downloadTasks().observeActiveCount()
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val cookieProfiles: StateFlow<List<CookieProfileEntity>> = container.cookieVault.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val templates: StateFlow<List<CommandTemplateEntity>> = container.database.commandTemplates().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val observedSources: StateFlow<List<ObservedSourceEntity>> = container.database.observedSources().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val engineState = container.engine.state

    suspend fun currentSettings(): AppSettings = container.settingsStore.current()

    private val _probeState = MutableStateFlow<ProbeState>(ProbeState.Idle)
    val probeState: StateFlow<ProbeState> = _probeState.asStateFlow()

    private val messageEvents = OneShotEvents<UiMessage>()
    val messages = messageEvents.flow

    private val queuedEvents = OneShotEvents<QueuedEvent>()
    val queuedEvent = queuedEvents.flow

    private val _searchState = MutableStateFlow<SearchState>(SearchState.Idle)
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    private var searchJob: Job? = null

    fun refreshEngineVersion() {
        viewModelScope.launch {
            val actual = container.engine.version()
            if (container.settingsStore.current().engineVersion != actual) {
                container.settingsStore.update { it.copy(engineVersion = actual) }
            }
        }
    }

    private suspend fun ensureEngineFresh() {
        val current = container.settingsStore.current()
        if (!YtDlpEngine.isStale(container.engine.version())) return
        if (!current.autoCheckEngineUpdates && !current.autoUpdateEngine) return
        val freshness = try {
            container.engine.ensureFresh(current.updateChannel)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Throwable) {
            return
        }
        container.settingsStore.update {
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
            showMessage(freshness.message)
        }
    }

    private val searchRegistry = ProcessRegistry("search")

    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions? = null) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        updateSettings { it.copy(lastSearchSource = source.name) }
        cancelProbe()
        searchJob?.cancel()
        searchRegistry.cancelAll(container.engine::cancel)
        val run = searchRegistry.begin(stageCount = 1)
        searchJob = viewModelScope.launch {
            _searchState.value = SearchState.Searching(source, query)
            try {
                ensureEngineFresh()
                val effectiveOptions = options ?: container.settingsStore.current().defaultOptions
                val metadata = container.engine.probe(
                    url = source.query(query),
                    flatPlaylist = true,
                    options = effectiveOptions,
                    processId = run.stage(0),
                )
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Results(source, query, metadata.playlistEntries)
                }
            } catch (_: EngineCanceledException) {
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Idle
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (searchRegistry.isCurrent(run)) {
                    val output = (error as? EngineExecutionException)?.output
                        ?: error.message.orEmpty()
                    val classified = ErrorClassifier.classify(output, 1)
                    _searchState.value = SearchState.Failed(source, query, classified.message)
                }
            } finally {
                searchRegistry.finish(run)
            }
        }
    }

    fun clearSearchResults() {
        if (_searchState.value !is SearchState.Searching) {
            _searchState.value = SearchState.Idle
        }
    }

    fun cancelSearch() {
        searchRegistry.cancelAll(container.engine::cancel)
        searchJob?.cancel()
        _searchState.value = SearchState.Idle
    }

    private var probeJob: Job? = null
    private val probeRegistry = ProcessRegistry("probe")

    fun analyze(
        rawInput: String,
        options: DownloadOptions? = null,
        previewEntry: PlaylistEntry? = null,
    ) {
        val url = Urls.first(rawInput) ?: rawInput.trim()
        if (!Urls.isSupportedInput(url)) {
            _probeState.value = ProbeState.Failed(
                url,
                getApplication<Application>().getString(R.string.msg_enter_valid_link),
                previewEntry = previewEntry,
            )
            return
        }
        probeJob?.cancel()
        probeRegistry.cancelAll(container.engine::cancel)
        val run = probeRegistry.begin(stageCount = 3)
        probeJob = viewModelScope.launch {
            _probeState.value = ProbeState.Analyzing(url, previewEntry)
            var cookieFile: File? = null
            var cookieProfileId: String? = null
            try {
                ensureEngineFresh()
                val effectiveOptions = options
                    ?: container.settingsStore.current().defaultOptions
                cookieProfileId = container.cookieVault.resolveProfileId(
                    effectiveOptions.cookieProfileId,
                    url,
                )
                if (cookieProfileId != null) {
                    cookieFile = container.cookieVault.materialize(
                        cookieProfileId,
                        run.stage(0),
                    )
                }
                val flat = container.engine.probe(
                    url = url,
                    flatPlaylist = true,
                    options = effectiveOptions,
                    cookieFile = cookieFile,
                    processId = run.stage(0),
                )
                val metadata = if (flat.playlistEntries.size == 1 && flat.formats.isEmpty()) {
                    val entry = flat.playlistEntries.first()
                    runCatching {
                        container.engine.probe(
                            url = entry.url.ifBlank { url },
                            flatPlaylist = false,
                            options = effectiveOptions,
                            cookieFile = cookieFile,
                            processId = run.stage(1),
                        )
                    }.getOrElse { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        flat
                    }
                } else if (flat.playlistEntries.isEmpty() && flat.formats.isEmpty()) {
                    runCatching {
                        container.engine.probe(
                            url = url,
                            flatPlaylist = false,
                            options = effectiveOptions,
                            cookieFile = cookieFile,
                            processId = run.stage(2),
                        )
                    }.getOrElse { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        flat
                    }
                } else {
                    flat
                }
                if (probeRegistry.isCurrent(run)) {
                    _probeState.value = ProbeState.Ready(url, metadata)
                }
            } catch (_: EngineCanceledException) {
                if (probeRegistry.isCurrent(run)) {
                    _probeState.value = ProbeState.Idle
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (probeRegistry.isCurrent(run)) {
                    val output = (error as? EngineExecutionException)?.output
                        ?: error.message.orEmpty()
                    val classified = ErrorClassifier.classify(output, 1)
                    if (classified.kind.name == "COOKIE_INVALID" && cookieProfileId != null) {
                        container.cookieVault.markStatus(cookieProfileId, "needs-login")
                    }
                    _probeState.value = ProbeState.Failed(
                        url = url,
                        message = classified.message,
                        technicalDetail = classified.technicalDetail,
                        previewEntry = previewEntry,
                    )
                }
            } finally {
                probeRegistry.finish(run)
                if (cookieProfileId != null && cookieFile != null) {
                    container.cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
                } else {
                    cookieFile?.delete()
                }
            }
        }
    }

    fun cancelProbe() {
        probeRegistry.cancelAll(container.engine::cancel)
        probeJob?.cancel()
        _probeState.value = ProbeState.Idle
    }

    fun clearProbe() {
        cancelProbe()
    }

    fun rememberLastChoices(options: DownloadOptions) {
        updateSettings { settings ->
            settings.copy(
                defaultOptions = settings.defaultOptions.copy(
                    mode = options.mode,
                    preset = if (options.preset == QualityPreset.CUSTOM_FORMAT) {
                        settings.defaultOptions.preset
                    } else {
                        options.preset
                    },
                    audioFormat = options.audioFormat,
                    audioQuality = options.audioQuality,
                    writeSubtitles = options.writeSubtitles,
                    writeAutoSubtitles = options.writeAutoSubtitles,
                    subtitleLanguages = options.subtitleLanguages,
                ),
            )
        }
    }

    fun cancelQueued(taskIds: List<String>) {
        taskIds.forEach { remove(it, deleteFile = false) }
    }

    fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
    ) {
        viewModelScope.launch {
            runCatching {
                enqueueMetadataNow(
                    url = url,
                    metadata = metadata,
                    selectedEntries = selectedEntries,
                    options = options,
                    scheduledAtMillis = scheduledAtMillis,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    notify = true,
                )
            }.onFailure { error -> reportEnqueueError(error) }
        }
    }

    suspend fun enqueueMetadataNow(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
    ): QueuedEvent? {
        val settings = container.settingsStore.current()
        val plan = EnqueueDownloads.planMetadata(
            settings = settings,
            url = url,
            metadata = metadata,
            selectedEntries = selectedEntries,
            options = options,
            wifiOnlyOverride = wifiOnly,
        )
        rememberLastChoices(options)
        return enqueuePlanNow(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            chargingOnly = chargingOnly,
            notify = notify,
        )
    }

    fun enqueueUrls(
        rawInput: String,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
    ) {
        viewModelScope.launch {
            runCatching {
                enqueueUrlsNow(
                    rawInput = rawInput,
                    options = options,
                    scheduledAtMillis = scheduledAtMillis,
                    rememberChoices = rememberChoices,
                    notify = notify,
                )
            }.onFailure { error -> reportEnqueueError(error) }
        }
    }

    /**
     * The shared Home/Quick enqueue path. Settings are loaded fresh, the
     * plan comes from [EnqueueDownloads], and failures propagate to the
     * caller instead of escaping an uncaught launch.
     */
    suspend fun enqueueUrlsNow(
        rawInput: String,
        urls: List<String>? = null,
        options: DownloadOptions? = null,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
        titleFallback: (String) -> String = { it },
        rememberQuickPreset: Boolean = false,
    ): QueuedEvent? {
        val resolvedUrls = urls ?: Urls.extract(rawInput)
            .ifEmpty { listOf(rawInput.trim()) }
            .filter { Urls.isSupportedInput(it) }
        if (resolvedUrls.isEmpty()) {
            showMessageRes(R.string.ui_no_supported_links_were_found)
            return null
        }
        val settings = container.settingsStore.current()
        val effectiveInputOptions = options ?: settings.defaultOptions
        val plan = EnqueueDownloads.planUrls(
            settings = settings,
            urls = resolvedUrls,
            options = effectiveInputOptions,
            meteredNetwork = isMeteredNetwork(),
            titleFallback = titleFallback,
        )
        if (rememberChoices) rememberLastChoices(effectiveInputOptions)
        val event = enqueuePlanNow(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            notify = notify,
            changeUrl = resolvedUrls.singleOrNull(),
            restoreInput = rawInput,
        )
        if (rememberQuickPreset &&
            effectiveInputOptions.preset != QualityPreset.CUSTOM_FORMAT
        ) {
            updateSettings {
                it.copy(quickDownloadPreset = effectiveInputOptions.preset.name)
            }
        }
        return event
    }

    fun enqueueSpecs(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ) {
        viewModelScope.launch {
            runCatching {
                enqueueSpecsNow(
                    specs = specs,
                    scheduledAtMillis = scheduledAtMillis,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    notify = notify,
                    changeUrl = changeUrl,
                    restoreInput = restoreInput,
                )
            }.onFailure { error -> reportEnqueueError(error) }
        }
    }

    suspend fun enqueueSpecsNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ): QueuedEvent? {
        if (specs.isEmpty()) {
            showMessageRes(R.string.ui_select_at_least_one_item_to_download)
            return null
        }
        val settings = container.settingsStore.current()
        val plan = EnqueueDownloads.Plan(
            specs = specs.map { spec ->
                spec.copy(
                    options = EnqueueDownloads.effectiveOptions(settings, spec.options),
                    destinationUri = spec.destinationUri.ifBlank {
                        settings.destinationFor(spec.options.mode)
                    },
                    incognito = spec.incognito || settings.incognito,
                )
            },
            wifiOnly = wifiOnly,
            effectiveOptions = specs.first().options,
        )
        return enqueuePlanNow(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            chargingOnly = chargingOnly,
            notify = notify,
            changeUrl = changeUrl,
            restoreInput = restoreInput,
        )
    }

    private suspend fun enqueuePlanNow(
        plan: EnqueueDownloads.Plan,
        scheduledAtMillis: Long = 0,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ): QueuedEvent? {
        if (plan.specs.isEmpty()) {
            showMessageRes(R.string.ui_select_at_least_one_item_to_download)
            return null
        }
        val settings = container.settingsStore.current()
        val taskIds = container.downloadManager.enqueueNow(
            specs = plan.specs,
            scheduledAtMillis = scheduledAtMillis,
            wifiOnly = plan.wifiOnly,
            chargingOnly = chargingOnly,
        )
        val event = QueuedEvent(
            taskIds = taskIds,
            count = plan.specs.size,
            changeUrl = changeUrl,
            restoreInput = restoreInput,
        )
        if (scheduledAtMillis > System.currentTimeMillis()) {
            WorkScheduler.scheduleDownload(
                context = getApplication(),
                scheduledAtMillis = scheduledAtMillis,
                wifiOnly = plan.wifiOnly ?: settings.wifiOnly,
                chargingOnly = chargingOnly ?: settings.chargingOnly,
            )
            showMessageRes(R.string.ui_download_scheduled)
        } else {
            container.downloadManager.startService()
            if (notify) {
                if (plan.specs.size == 1) {
                    showMessageRes(R.string.msg_added_to_queue)
                } else {
                    showMessageRes(R.string.msg_added_items_to_queue, plan.specs.size)
                }
            } else {
                queuedEvents.emit(event)
            }
        }
        _probeState.value = ProbeState.Idle
        return event
    }

    private fun reportEnqueueError(error: Throwable) {
        when (error) {
            is kotlinx.coroutines.CancellationException -> throw error
            is IllegalArgumentException ->
                showMessage(error.message ?: getApplication<Application>()
                    .getString(R.string.msg_options_not_supported))
            else -> showMessageRes(R.string.msg_could_not_queue)
        }
    }

    fun isMeteredNetwork(): Boolean {
        val connectivity = getApplication<Application>()
            .getSystemService(ConnectivityManager::class.java)
        return connectivity?.isActiveNetworkMetered == true
    }

    suspend fun provenanceJson(taskId: String): String {
        val task = container.database.downloadTasks().getById(taskId)
            ?: return "{\"error\": \"task not found\"}"
        val spec = runCatching {
            container.json.decodeFromString<DownloadSpec>(task.specJson)
        }.getOrNull()
        val checksum = withContext(Dispatchers.IO) {
            if (task.outputUri.isBlank()) {
                ""
            } else {
                runCatching {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    getApplication<Application>().contentResolver
                        .openInputStream(Uri.parse(task.outputUri))
                        ?.use { stream ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                digest.update(buffer, 0, read)
                            }
                        }
                    digest.digest().joinToString("") { byte ->
                        "%02x".format(byte.toInt() and 0xff)
                    }
                }.getOrDefault("")
            }
        }
        fun esc(value: String): String = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
        val incognito = task.incognito
        return buildString {
            appendLine("{")
            appendLine("  \"schema\": \"cassandra-provenance/1\",")
            appendLine("  \"title\": \"${esc(if (incognito) "" else task.title)}\",")
            appendLine("  \"sourceUrl\": \"${esc(if (incognito) "" else task.url)}\",")
            appendLine("  \"extractor\": \"${esc(if (incognito) "" else task.extractor)}\",")
            appendLine("  \"mediaId\": \"${esc(if (incognito) "" else task.mediaId)}\",")
            appendLine(
                "  \"uploader\": \"${esc(if (incognito) "" else spec?.uploader.orEmpty())}\",",
            )
            appendLine("  \"durationSeconds\": ${if (incognito) 0 else spec?.durationSeconds ?: 0},")
            appendLine(
                "  \"thumbnailUrl\": \"${esc(if (incognito) "" else task.thumbnailUrl)}\",",
            )
            appendLine("  \"mode\": \"${spec?.options?.mode?.name.orEmpty()}\",")
            appendLine("  \"preset\": \"${spec?.options?.preset?.name.orEmpty()}\",")
            appendLine("  \"captions\": ${spec?.options?.writeSubtitles == true || spec?.options?.embedSubtitles == true},")
            appendLine("  \"outputName\": \"${esc(if (incognito) "" else task.outputName)}\",")
            appendLine("  \"outputMimeType\": \"${esc(task.outputMimeType)}\",")
            appendLine("  \"outputSizeBytes\": ${task.outputSizeBytes},")
            appendLine("  \"sha256\": \"$checksum\",")
            appendLine("  \"completedAtMillis\": ${task.completedAtMillis}")
            append("}")
        }
    }

    fun task(taskId: String) = container.database.downloadTasks().observeById(taskId)

    fun logs(taskId: String) = container.database.taskLogs().observeForTask(taskId)

    fun pause(taskId: String) = container.downloadManager.pause(taskId)
    fun resume(taskId: String) = container.downloadManager.resume(taskId)
    fun cancel(taskId: String) = container.downloadManager.cancel(taskId)
    fun retry(taskId: String) = container.downloadManager.retry(taskId)
    fun remove(taskId: String, deleteFile: Boolean) = container.downloadManager.remove(taskId, deleteFile)
    fun reorder(taskId: String, direction: Int) = container.downloadManager.reorder(taskId, direction)
    fun pauseAll() = container.downloadManager.pauseAll()
    fun resumeAll() = container.downloadManager.resumeAll()
    fun cancelAll() = container.downloadManager.cancelAll()

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            val current = container.settingsStore.current()
            val preview = transform(current)
            val error = Arguments.validateOptions(preview.defaultOptions)
            if (error != null &&
                argumentFieldsChanged(current.defaultOptions, preview.defaultOptions)
            ) {
                showMessage(error)
                return@launch
            }
            runCatching { container.settingsStore.update(transform) }
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    showMessageRes(R.string.msg_could_not_save_settings)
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

    fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            runCatching {
                container.cookieVault.saveProfile(
                    existingId = existingId,
                    label = label,
                    siteKey = siteKey,
                    records = records,
                    captureMode = captureMode,
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                showMessageRes(R.string.ui_cookie_profile_saved)
                onComplete(true)
            }.onFailure { error ->
                showMessage(error.message ?: getApplication<Application>().getString(R.string.msg_could_not_save_cookie_profile))
                onComplete(false)
            }
        }
    }

    fun importCookies(
        label: String,
        text: String,
        domainFilter: String,
        isDefaultForSite: Boolean,
    ) {
        viewModelScope.launch {
            runCatching {
                val preview = NetscapeCookies.preview(text)
                val records = if (domainFilter.isBlank()) {
                    preview.records
                } else {
                    preview.records.filter {
                        it.domain.removePrefix(".").endsWith(domainFilter.removePrefix("."), ignoreCase = true)
                    }
                }
                require(records.isNotEmpty()) {
                    getApplication<Application>().getString(R.string.msg_no_cookies_matched)
                }
                val siteKey = Urls.registrableDomain(
                    "https://${records.first().domain.removePrefix(".")}",
                )
                container.cookieVault.saveProfile(
                    existingId = null,
                    label = label.ifBlank { siteKey },
                    siteKey = siteKey,
                    records = records,
                    captureMode = "imported",
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                showMessageRes(R.string.ui_cookie_profile_imported)
            }.onFailure { error ->
                showMessage(error.message ?: getApplication<Application>().getString(R.string.msg_could_not_import_cookies))
            }
        }
    }

    suspend fun exportCookies(profileId: String): String = container.cookieVault.exportText(profileId)

    fun deleteCookieProfile(profileId: String) {
        viewModelScope.launch {
            container.cookieVault.delete(profileId)
            showMessageRes(R.string.ui_cookie_profile_deleted)
        }
    }

    fun setDefaultCookieProfile(profileId: String, isDefault: Boolean) {
        viewModelScope.launch { container.cookieVault.setDefault(profileId, isDefault) }
    }

    fun testCookieProfile(profileId: String) {
        viewModelScope.launch {
            val profile = container.cookieVault.profile(profileId) ?: return@launch
            val url = "https://${profile.siteKey}"
            val options = container.settingsStore.current().defaultOptions
                .copy(cookieProfileId = profileId)
            analyze(url, options)
            showMessageRes(R.string.msg_testing_cookie_profile, profile.label, profile.siteKey)
        }
    }

    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) {
        val error = Arguments.validateCustomArgumentText(arguments)
            ?: options?.let { Arguments.validateOptions(it) }
        if (error != null) {
            showMessage(error)
            return
        }
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val existing = id?.let { container.database.commandTemplates().getById(it) }
                container.database.commandTemplates().insert(
                    CommandTemplateEntity(
                        id = id ?: UUID.randomUUID().toString(),
                        name = name.trim().ifBlank {
                            getApplication<Application>().getString(R.string.msg_custom_template)
                        },
                        arguments = SecretVault.protect(
                            SecretVault.TEMPLATE_ARGUMENTS_FIELD,
                            arguments.trim(),
                        ),
                        optionsJson = options?.let {
                            container.json.encodeToString(it)
                        }.orEmpty(),
                        createdAtMillis = existing?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                    ),
                )
            }.onSuccess {
                showMessageRes(R.string.ui_template_saved)
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessageRes(R.string.msg_could_not_save_template)
            }
        }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { container.database.commandTemplates().deleteById(id) }
    }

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
        Arguments.validateOptions(options)?.let { error ->
            showMessage(error)
            return
        }
        viewModelScope.launch {
            runCatching {
            val now = System.currentTimeMillis()
            val existing = id?.let { container.database.observedSources().getById(it) }
            container.database.observedSources().insert(
                ObservedSourceEntity(
                    id = id ?: UUID.randomUUID().toString(),
                    label = label.trim().ifBlank {
                    Urls.displayHost(url).ifBlank {
                        getApplication<Application>()
                            .getString(R.string.msg_observed_source_default)
                    }
                },
                    url = url.trim(),
                    optionsJson = container.json.encodeToString(options),
                    destinationUri = container.settingsStore.current().destinationUri,
                    enabled = enabled,
                    intervalMinutes = intervalMinutes.coerceAtLeast(15),
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    lastCheckedAtMillis = existing?.lastCheckedAtMillis ?: 0,
                    nextCheckAtMillis = existing?.nextCheckAtMillis ?: now,
                    lastError = existing?.lastError.orEmpty(),
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now,
                ),
            )
            WorkScheduler.schedulePeriodic(getApplication())
            }.onSuccess {
showMessageRes(R.string.ui_observed_source_saved)
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessageRes(R.string.msg_could_not_save_observed_source)
            }
        }
    }

    fun deleteObservedSource(id: String) {
        viewModelScope.launch { container.database.observedSources().deleteById(id) }
    }

    fun checkObservedSourcesNow() {
        WorkScheduler.checkObservedSourcesNow(getApplication())
        showMessageRes(R.string.ui_checking_observed_sources)
    }

    fun updateEngine() {
        viewModelScope.launch {
            runCatching {
                if (container.downloadManager.runningCount() > 0) {
                    throw IllegalStateException(
                        getApplication<Application>()
                            .getString(R.string.msg_pause_before_engine_update),
                    )
                }
                val result = container.engine.update(
                    container.settingsStore.current().updateChannel,
                )
                container.settingsStore.update {
                    it.copy(
                        engineVersion = container.engine.version(),
                        engineLastCheckedMillis = System.currentTimeMillis(),
                        engineLastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
                result
            }.onSuccess(::showMessage)
                .onFailure {
                    showMessage(
                        it.message ?: getApplication<Application>()
                            .getString(R.string.msg_engine_update_failed),
                    )
                }
        }
    }

    fun initializeEngine() {
        viewModelScope.launch {
            runCatching { container.engine.initialize() }
                .onSuccess {
                    container.settingsStore.update {
                        it.copy(engineVersion = container.engine.version())
                    }
                    showMessageRes(R.string.msg_engine_ready, container.engine.version())
                }
                .onFailure {
                    showMessage(
                        it.message ?: getApplication<Application>()
                            .getString(R.string.msg_engine_init_failed),
                    )
                }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.database.downloadTasks().clearHistory()
            showMessageRes(R.string.ui_download_history_cleared)
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            container.database.taskLogs().clearAll()
            showMessageRes(R.string.ui_logs_cleared)
        }
    }

    fun clearTaskLogs(taskId: String) {
        viewModelScope.launch {
            container.database.taskLogs().deleteForTask(taskId)
            showMessageRes(R.string.ui_task_log_cleared)
        }
    }

    fun clearTemporaryFiles() {
        viewModelScope.launch {
            // Protected ids come from the DAO before any deletion, never
            // from a possibly-unloaded UI flow.
            val protectedTaskIds = container.database.downloadTasks()
                .getProtectedTaskIds()
                .toSet()
            withContext(Dispatchers.IO) {
                val application = getApplication<Application>()
                application.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                application.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                val downloadsRoot = File(
                    application.getExternalFilesDir(null) ?: application.filesDir,
                    "downloads",
                )
                downloadsRoot.listFiles()
                    ?.filter { it.name !in protectedTaskIds }
                    ?.forEach { it.deleteRecursively() }
                if (protectedTaskIds.isEmpty()) {
                    File(application.noBackupFilesDir, "cookie-jobs")
                        .listFiles()
                        ?.forEach { it.delete() }
                }
            }
            showMessageRes(R.string.ui_cache_and_finished_temporary_files_cleared)
        }
    }

    fun clearCookieProfiles() {
        viewModelScope.launch {
            container.cookieVault.clearAll()
            showMessageRes(R.string.ui_all_cookie_profiles_deleted)
        }
    }

    fun clearDownloadArchive() {
        viewModelScope.launch {
            container.database.downloadArchive().clearAll()
            container.storagePublisher.archiveFile().writeText("")
            showMessageRes(R.string.ui_download_archive_cleared)
        }
    }

    suspend fun exportBackup(): String {
        val backup = CassandraBackup(
            exportedAtMillis = System.currentTimeMillis(),
            settings = container.settingsStore.current(),
            templates = container.database.commandTemplates().getAll().map {
                BackupTemplate(it.name, it.arguments, it.optionsJson)
            },
            observedSources = container.database.observedSources().getAll().map {
                BackupObservedSource(
                    label = it.label,
                    url = it.url,
                    optionsJson = it.optionsJson,
                    destinationUri = it.destinationUri,
                    enabled = it.enabled,
                    intervalMinutes = it.intervalMinutes,
                    wifiOnly = it.wifiOnly,
                    chargingOnly = it.chargingOnly,
                )
            },
        )
        return container.json.encodeToString(backup.redactedForExport(container.json))
    }

    fun importBackup(text: String) {
        viewModelScope.launch {
            runCatching {
                val backup = container.json.decodeFromString<CassandraBackup>(text)
                require(backup.schemaVersion == 1) { "Unsupported backup version." }
                val skipped = mutableListOf<String>()
                var adjustedSettings = false
                val migratedSecrets = backup.containsSecrets(container.json)
                val settings = if (
                    Arguments.validateOptions(backup.settings.defaultOptions) == null
                ) {
                    backup.settings
                } else {
                    adjustedSettings = true
                    backup.settings.copy(
                        defaultOptions = backup.settings.defaultOptions.copy(
                            customArguments = "",
                            customCommand = "",
                            extractorArguments = "",
                            poToken = "",
                            jsRuntime = "quickjs",
                            filenameTemplate = DownloadOptions().filenameTemplate,
                        ),
                    )
                }
                container.settingsStore.replace(settings)
                val now = System.currentTimeMillis()
                backup.templates.forEach { template ->
                    val templateOptions = template.optionsJson
                        .takeIf { it.isNotBlank() }
                        ?.let {
                            runCatching {
                                container.json.decodeFromString<DownloadOptions>(it)
                            }.getOrNull()
                        }
                    val valid = Arguments.validateCustomArgumentText(template.arguments) == null &&
                        (template.optionsJson.isBlank() || templateOptions != null) &&
                        (templateOptions == null ||
                            Arguments.validateOptions(templateOptions) == null)
                    if (!valid) {
                        skipped += template.name.ifBlank {
                            getApplication<Application>().getString(R.string.msg_custom_template)
                        }
                        return@forEach
                    }
                    container.database.commandTemplates().insert(
                        CommandTemplateEntity(
                            id = UUID.randomUUID().toString(),
                            name = template.name,
                            arguments = SecretVault.protect(
                                SecretVault.TEMPLATE_ARGUMENTS_FIELD,
                                template.arguments,
                            ),
                            optionsJson = templateOptions?.let {
                                container.json.encodeToString(it)
                            }.orEmpty(),
                            createdAtMillis = now,
                            updatedAtMillis = now,
                        ),
                    )
                }
                backup.observedSources.forEach { source ->
                    val sourceOptions = runCatching {
                        container.json.decodeFromString<DownloadOptions>(source.optionsJson)
                    }.getOrNull()
                    if (sourceOptions == null ||
                        Arguments.validateOptions(sourceOptions) != null
                    ) {
                        skipped += source.label.ifBlank {
                            getApplication<Application>()
                                .getString(R.string.msg_observed_source_default)
                        }
                        return@forEach
                    }
                    container.database.observedSources().insert(
                        ObservedSourceEntity(
                            id = UUID.randomUUID().toString(),
                            label = source.label,
                            url = source.url,
                            optionsJson = container.json.encodeToString(sourceOptions),
                            destinationUri = source.destinationUri,
                            enabled = source.enabled,
                            intervalMinutes = source.intervalMinutes,
                            wifiOnly = source.wifiOnly,
                            chargingOnly = source.chargingOnly,
                            nextCheckAtMillis = now,
                            createdAtMillis = now,
                            updatedAtMillis = now,
                        ),
                    )
                }
                Triple(skipped, adjustedSettings, migratedSecrets)
            }.onSuccess { (skipped, adjustedSettings, migratedSecrets) ->
                val restored = getApplication<Application>()
                    .getString(R.string.ui_backup_restored_cookie_profiles_were_not_include)
                val notes = buildList {
                    val app = getApplication<Application>()
                    if (migratedSecrets) {
                        add(app.getString(R.string.msg_backup_secrets_moved))
                    }
                    if (adjustedSettings) {
                        add(app.getString(R.string.msg_backup_defaults_cleared))
                    }
                    if (skipped.isNotEmpty()) {
                        val joined = skipped.take(3).joinToString(", ")
                        val names = if (skipped.size > 3) {
                            app.getString(
                                R.string.msg_backup_skipped_more,
                                joined,
                                skipped.size - 3,
                            )
                        } else {
                            joined
                        }
                        add(
                            app.getString(
                                R.string.msg_backup_skipped_items,
                                skipped.size,
                                names,
                            ),
                        )
                    }
                }
                showMessage((listOf(restored) + notes).joinToString(" "))
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessage(
                    Redaction.redact(
                        error.message ?: getApplication<Application>()
                            .getString(R.string.msg_could_not_restore_backup),
                    ),
                )
            }
        }
    }

    fun showMessage(message: String) {
        messageEvents.emit(UiMessage.Text(message))
    }

    fun showMessageRes(@androidx.annotation.StringRes resId: Int, vararg args: Any) {
        messageEvents.emit(UiMessage.Resource(resId, args.toList()))
    }
}
