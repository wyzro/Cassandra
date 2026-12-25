package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.engine.EngineCanceledException
import com.wyzro.cassandra.core.engine.CommandBuilder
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class SearchSubmitOutcome {
    BLANK,
    BULK,
    ANALYZE,
    SEARCH,
}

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

    private data class ProbeKey(val url: String, val fingerprint: String)

    private data class CachedProbe(
        val metadata: MediaMetadata,
        val storedAtMillis: Long,
    )

    private class ProbeRun(
        val key: ProbeKey,
        val processIds: List<String>,
        val retainResult: Boolean,
    ) {
        var job: Job? = null
    }

    private val probeRuns = linkedMapOf<ProbeKey, ProbeRun>()
    private val probeCache = linkedMapOf<ProbeKey, CachedProbe>()
    private var visibleProbeKey: ProbeKey? = null
    private var probeSequence = 0L
    private val probeSlots = Semaphore(2)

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
        hideProbe()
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

    /**
     * Routes one submitted input: bulk links stay in the bulk section, a
     * single link or search-prefix input is analyzed, and plain text is
     * searched with history recorded unless incognito is on.
     */
    fun submitSearch(
        source: SearchSource,
        rawQuery: String,
        options: DownloadOptions,
    ): SearchSubmitOutcome {
        val clean = rawQuery.trim()
        if (clean.isBlank()) return SearchSubmitOutcome.BLANK
        val urls = Urls.extract(clean)
        return when {
            urls.size > 1 -> SearchSubmitOutcome.BULK
            urls.size == 1 || SearchSource.isSearchInput(clean) -> {
                clearSearchResults()
                analyze(urls.firstOrNull() ?: clean, options, null)
                SearchSubmitOutcome.ANALYZE
            }
            else -> {
                settingsController.updateSettings { current ->
                    current.copy(
                        lastSearchSource = source.name,
                        searchHistory = if (current.incognito) {
                            current.searchHistory
                        } else {
                            SearchHistory.add(current.searchHistory, source, clean)
                        },
                    )
                }
                search(source, clean, options)
                SearchSubmitOutcome.SEARCH
            }
        }
    }

    /** Persists the provider; true when visible results should resubmit. */
    fun selectSearchSource(source: SearchSource, currentQuery: String): Boolean {
        settingsController.updateSettings {
            it.copy(lastSearchSource = source.name)
        }
        return _searchState.value is SearchState.Results &&
            currentQuery.isNotBlank() &&
            Urls.extract(currentQuery).isEmpty()
    }

    fun clearSearchHistory() {
        settingsController.updateSettings { it.copy(searchHistory = emptyList()) }
    }

    fun removeSearchHistory(entry: SearchHistoryEntry) {
        settingsController.updateSettings { current ->
            current.copy(
                searchHistory = SearchHistory.remove(current.searchHistory, entry),
            )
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
            visibleProbeKey = null
            _probeState.value = ProbeState.Failed(
                url,
                platform.string(R.string.msg_enter_valid_link),
                previewEntry = previewEntry,
            )
            return
        }
        val settings = settingsController.settings.value
        val effectiveOptions = options ?: settings.defaultOptions
        val key = ProbeKey(
            url = url,
            fingerprint = probeFingerprint(effectiveOptions, settings),
        )
        visibleProbeKey = key
        if (!settings.incognito) {
            cachedProbe(key)?.let { metadata ->
                _probeState.value = ProbeState.Ready(url, metadata)
                return
            }
        }
        if (probeRuns.containsKey(key)) {
            _probeState.value = ProbeState.Analyzing(url, previewEntry)
            return
        }

        probeSequence += 1
        val run = ProbeRun(
            key = key,
            processIds = (0 until 3).map { stage ->
                "probe-$probeSequence-$stage-${java.util.UUID.randomUUID()}"
            },
            retainResult = !settings.incognito,
        )
        probeRuns[key] = run
        _probeState.value = ProbeState.Analyzing(url, previewEntry)
        run.job = scope.launch {
            var cookieFile: File? = null
            var cookieProfileId: String? = null
            try {
                settingsController.ensureEngineFresh()
                val currentSettings = settingsRepository.current()
                val metadata = probeSlots.withPermit {
                    val runOptions = options ?: currentSettings.defaultOptions
                    val potProvider = engine.potProviderInjection(
                        settings = currentSettings,
                        url = url,
                        extractor = "",
                        options = runOptions,
                        incognito = currentSettings.incognito,
                    )
                    cookieProfileId = cookies.resolveProfileId(
                        runOptions.cookieProfileId,
                        url,
                    )
                    if (cookieProfileId != null) {
                        cookieFile = cookies.materialize(
                            cookieProfileId,
                            run.processIds[0],
                        )
                    }
                    probeMedia(
                        url = url,
                        previewEntry = previewEntry,
                        options = runOptions,
                        cookieFile = cookieFile,
                        processIds = run.processIds,
                        potProvider = potProvider,
                    )
                }
                if (run.retainResult && !currentSettings.incognito) {
                    storeProbe(key, metadata)
                }
                if (visibleProbeKey == key) {
                    _probeState.value = ProbeState.Ready(url, metadata)
                }
            } catch (_: EngineCanceledException) {
                if (visibleProbeKey == key) {
                    visibleProbeKey = null
                    _probeState.value = ProbeState.Idle
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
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
                if (visibleProbeKey == key) {
                    _probeState.value = ProbeState.Failed(
                        url = url,
                        message = classified.message,
                        technicalDetail = classified.technicalDetail,
                        previewEntry = previewEntry,
                    )
                }
            } finally {
                if (probeRuns[key] === run) {
                    probeRuns.remove(key)
                }
                if (cookieProfileId != null && cookieFile != null) {
                    cookies.readBackAndDelete(cookieProfileId, cookieFile)
                } else {
                    cookieFile?.delete()
                }
            }
        }
    }

    private suspend fun probeMedia(
        url: String,
        previewEntry: PlaylistEntry?,
        options: DownloadOptions,
        cookieFile: File?,
        processIds: List<String>,
        potProvider: com.wyzro.cassandra.core.engine.PotProviderInjection?,
    ): MediaMetadata {
        if (previewEntry != null || isSingleMediaUrl(url)) {
            return engine.probe(
                url = url,
                flatPlaylist = false,
                options = options,
                cookieFile = cookieFile,
                processId = processIds[0],
                potProvider = potProvider,
            )
        }
        val flat = engine.probe(
            url = url,
            flatPlaylist = true,
            options = options,
            cookieFile = cookieFile,
            processId = processIds[0],
            potProvider = potProvider,
        )
        return when {
            flat.playlistEntries.size == 1 && flat.formats.isEmpty() -> {
                val entry = flat.playlistEntries.first()
                runCatching {
                    engine.probe(
                        url = entry.url.ifBlank { url },
                        flatPlaylist = false,
                        options = options,
                        cookieFile = cookieFile,
                        processId = processIds[1],
                        potProvider = potProvider,
                    )
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    flat
                }
            }
            flat.playlistEntries.isEmpty() && flat.formats.isEmpty() -> {
                runCatching {
                    engine.probe(
                        url = url,
                        flatPlaylist = false,
                        options = options,
                        cookieFile = cookieFile,
                        processId = processIds[2],
                        potProvider = potProvider,
                    )
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    flat
                }
            }
            else -> flat
        }
    }

    private fun probeFingerprint(
        options: DownloadOptions,
        settings: com.wyzro.cassandra.core.settings.AppSettings,
    ): String {
        val arguments = runCatching {
            CommandBuilder.probeArguments(
                flatPlaylist = true,
                options = options,
            ).joinToString("\u0000")
        }.getOrElse { options.hashCode().toString() }
        val material = listOf(
            arguments,
            options.cookieProfileId.orEmpty(),
            settings.potProviderEnabled.toString(),
            settings.potProviderBaseUrl,
        ).joinToString("\u0000")
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun cachedProbe(key: ProbeKey): MediaMetadata? {
        val cached = probeCache[key] ?: return null
        if (System.currentTimeMillis() - cached.storedAtMillis > PROBE_CACHE_TTL_MILLIS) {
            probeCache.remove(key)
            return null
        }
        probeCache.remove(key)
        probeCache[key] = cached
        return cached.metadata
    }

    private fun storeProbe(key: ProbeKey, metadata: MediaMetadata) {
        probeCache.remove(key)
        probeCache[key] = CachedProbe(metadata, System.currentTimeMillis())
        while (probeCache.size > PROBE_CACHE_MAX_ENTRIES) {
            probeCache.remove(probeCache.keys.first())
        }
    }

    private fun isSingleMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("list=" in lower) return false
        return Regex(
            """^https?://(?:www\.|m\.|music\.)?youtube\.com/(?:watch\?|shorts/|live/)""" +
                """|^https?://youtu\.be/""",
        ).containsMatchIn(lower)
    }

    fun cancelProbe() {
        val key = visibleProbeKey
        visibleProbeKey = null
        _probeState.value = ProbeState.Idle
        val run = key?.let { probeRuns.remove(it) } ?: return
        run.processIds.forEach(engine::cancel)
        run.job?.cancel()
    }

    private fun hideProbe() {
        visibleProbeKey = null
        _probeState.value = ProbeState.Idle
    }

    fun clearProbe() {
        hideProbe()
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
        hideProbe()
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

    private companion object {
        const val PROBE_CACHE_TTL_MILLIS = 15 * 60 * 1000L
        const val PROBE_CACHE_MAX_ENTRIES = 16
    }
}
