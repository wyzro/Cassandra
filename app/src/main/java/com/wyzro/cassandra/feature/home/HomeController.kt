package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.engine.EngineCanceledException
import com.wyzro.cassandra.core.engine.EngineExecutionException
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.EnqueueDownloads
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.OneShotEvents
import com.wyzro.cassandra.feature.ProcessRegistry
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.QueuedEvent
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.settings.SettingsController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Search, probe, and enqueue state for Home and Quick Download. All
 * dependencies are seams; unit tests drive it with fakes.
 */
class HomeController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val settingsController: SettingsController,
    private val engine: EngineGateway,
    private val cookies: CookieRepository,
    private val downloads: DownloadGateway,
    private val platform: PlatformActions,
    private val messages: MessageSink,
) {
    private val _probeState = MutableStateFlow<ProbeState>(ProbeState.Idle)
    val probeState: StateFlow<ProbeState> = _probeState.asStateFlow()

    private val _searchState = MutableStateFlow<SearchState>(SearchState.Idle)
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    private val queuedEvents = OneShotEvents<QueuedEvent>()
    val queuedEvent = queuedEvents.flow

    private val downloadStartedEvents = OneShotEvents<Unit>()
    val downloadStarted = downloadStartedEvents.flow

    private var searchJob: Job? = null
    private val searchRegistry = ProcessRegistry("search")
    private var probeJob: Job? = null
    private val probeRegistry = ProcessRegistry("probe")

    /** Preview/screenshot seam: set probe state without reflection. */
    fun showProbePreview(state: ProbeState) {
        _probeState.value = state
    }

    /** Preview/screenshot seam: set search state without reflection. */
    fun showSearchPreview(state: SearchState) {
        _searchState.value = state
    }

    fun isMeteredNetwork(): Boolean = platform.isMeteredNetwork()

    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions? = null) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        settingsController.updateSettings { it.copy(lastSearchSource = source.name) }
        cancelProbe()
        searchJob?.cancel()
        searchRegistry.cancelAll(engine::cancel)
        val run = searchRegistry.begin(stageCount = 1)
        searchJob = scope.launch {
            _searchState.value = SearchState.Searching(source, query)
            try {
                settingsController.ensureEngineFresh()
                val settings = settingsRepository.current()
                val effectiveOptions = options ?: settings.defaultOptions
                val metadata = engine.probe(
                    url = source.query(query),
                    flatPlaylist = true,
                    options = effectiveOptions,
                    processId = run.stage(0),
                    potProvider = engine.potProviderInjection(
                        settings = settings,
                        url = source.query(query),
                        extractor = "",
                        options = effectiveOptions,
                        incognito = settings.incognito,
                    ),
                )
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Results(
                        source,
                        query,
                        metadata.playlistEntries.filter { entry ->
                            entry.title.isNotBlank() && entry.title != "NA" &&
                                !entry.url.contains("/browse/")
                        },
                    )
                }
            } catch (_: EngineCanceledException) {
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Idle
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                if (searchRegistry.isCurrent(run)) {
                    val classified = when (error) {
                        is EngineExecutionException ->
                            ErrorClassifier.classify(error.output, error.exitCode)
                        else -> ErrorClassifier.classifyLocal(error)
                    }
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
        searchRegistry.cancelAll(engine::cancel)
        searchJob?.cancel()
        _searchState.value = SearchState.Idle
    }

    fun analyze(
        rawInput: String,
        options: DownloadOptions? = null,
        previewEntry: PlaylistEntry? = null,
    ) {
        val url = Urls.first(rawInput) ?: rawInput.trim()
        if (!Urls.isSupportedInput(url)) {
            _probeState.value = ProbeState.Failed(
                url,
                platform.string(R.string.msg_enter_valid_link),
                previewEntry = previewEntry,
            )
            return
        }
        probeJob?.cancel()
        probeRegistry.cancelAll(engine::cancel)
        val run = probeRegistry.begin(stageCount = 3)
        probeJob = scope.launch {
            _probeState.value = ProbeState.Analyzing(url, previewEntry)
            var cookieFile: File? = null
            var cookieProfileId: String? = null
            try {
                settingsController.ensureEngineFresh()
                val settings = settingsRepository.current()
                val effectiveOptions = options ?: settings.defaultOptions
                val potProvider = engine.potProviderInjection(
                    settings = settings,
                    url = url,
                    extractor = "",
                    options = effectiveOptions,
                    incognito = settings.incognito,
                )
                cookieProfileId = cookies.resolveProfileId(
                    effectiveOptions.cookieProfileId,
                    url,
                )
                if (cookieProfileId != null) {
                    cookieFile = cookies.materialize(
                        cookieProfileId,
                        run.stage(0),
                    )
                }
                val flat = engine.probe(
                    url = url,
                    flatPlaylist = true,
                    options = effectiveOptions,
                    cookieFile = cookieFile,
                    processId = run.stage(0),
                    potProvider = potProvider,
                )
                val metadata = if (flat.playlistEntries.size == 1 && flat.formats.isEmpty()) {
                    val entry = flat.playlistEntries.first()
                    runCatching {
                        engine.probe(
                            url = entry.url.ifBlank { url },
                            flatPlaylist = false,
                            options = effectiveOptions,
                            cookieFile = cookieFile,
                            processId = run.stage(1),
                            potProvider = potProvider,
                        )
                    }.getOrElse { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        flat
                    }
                } else if (flat.playlistEntries.isEmpty() && flat.formats.isEmpty()) {
                    runCatching {
                        engine.probe(
                            url = url,
                            flatPlaylist = false,
                            options = effectiveOptions,
                            cookieFile = cookieFile,
                            processId = run.stage(2),
                            potProvider = potProvider,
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
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                if (probeRegistry.isCurrent(run)) {
                    val classified = when (error) {
                        is EngineExecutionException ->
                            ErrorClassifier.classify(error.output, error.exitCode)
                        else -> ErrorClassifier.classifyLocal(error)
                    }
                    if (classified.kind == com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID &&
                        cookieProfileId != null
                    ) {
                        cookies.markStatus(cookieProfileId, "needs-login")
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
                    cookies.readBackAndDelete(cookieProfileId, cookieFile)
                } else {
                    cookieFile?.delete()
                }
            }
        }
    }

    fun cancelProbe() {
        probeRegistry.cancelAll(engine::cancel)
        probeJob?.cancel()
        _probeState.value = ProbeState.Idle
    }

    fun clearProbe() {
        cancelProbe()
    }

    fun rememberLastChoices(options: DownloadOptions) {
        settingsController.updateSettings { settings ->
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

    fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ) {
        scope.launch {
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
                    perItemOptions = perItemOptions,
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
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ): QueuedEvent? {
        val settings = settingsRepository.current()
        val plan = EnqueueDownloads.planMetadata(
            settings = settings,
            url = url,
            metadata = metadata,
            selectedEntries = selectedEntries,
            options = options,
            wifiOnlyOverride = wifiOnly,
            perItemOptions = perItemOptions,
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
        orderedUrls: List<String>? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ) {
        scope.launch {
            runCatching {
                enqueueUrlsNow(
                    rawInput = rawInput,
                    urls = orderedUrls,
                    options = options,
                    scheduledAtMillis = scheduledAtMillis,
                    rememberChoices = rememberChoices,
                    notify = notify,
                    perItemOptions = perItemOptions,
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
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    ): QueuedEvent? {
        val resolvedUrls = urls ?: Urls.extract(rawInput)
            .ifEmpty { listOf(rawInput.trim()) }
            .filter { Urls.isSupportedInput(it) }
        if (resolvedUrls.isEmpty()) {
            messages.showRes(R.string.ui_no_supported_links_were_found)
            return null
        }
        val settings = settingsRepository.current()
        val effectiveInputOptions = options ?: settings.defaultOptions
        val plan = EnqueueDownloads.planUrls(
            settings = settings,
            urls = resolvedUrls,
            options = effectiveInputOptions,
            meteredNetwork = isMeteredNetwork(),
            titleFallback = titleFallback,
            perItemOptions = perItemOptions,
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
            settingsController.updateSettings {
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
        scope.launch {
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
            messages.showRes(R.string.ui_select_at_least_one_item_to_download)
            return null
        }
        val settings = settingsRepository.current()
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
            messages.showRes(R.string.ui_select_at_least_one_item_to_download)
            return null
        }
        val settings = settingsRepository.current()
        val taskIds = downloads.enqueueNow(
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
            platform.scheduleDownload(
                scheduledAtMillis = scheduledAtMillis,
                wifiOnly = plan.wifiOnly ?: settings.wifiOnly,
                chargingOnly = chargingOnly ?: settings.chargingOnly,
            )
            messages.showRes(R.string.ui_download_scheduled)
        } else {
            downloads.startService()
            downloadStartedEvents.emit(Unit)
            if (notify) {
                if (plan.specs.size == 1) {
                    messages.showRes(R.string.msg_added_to_queue)
                } else {
                    messages.showRes(R.string.msg_added_items_to_queue, plan.specs.size)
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
                messages.show(error.message ?: platform.string(R.string.msg_options_not_supported))
            else -> messages.showRes(R.string.msg_could_not_queue)
        }
    }
}
