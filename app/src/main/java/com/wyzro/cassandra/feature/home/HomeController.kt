package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.SettingsUpdater
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineTimeoutException
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.PreflightException
import com.wyzro.cassandra.core.model.ProbeKind
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.probeDeadlineMillis
import com.wyzro.cassandra.core.model.sanitizedForSafeMode
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.feature.CookieFailureAction
import com.wyzro.cassandra.feature.EnqueueDownloads
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.OneShotEvents
import com.wyzro.cassandra.feature.ProbeActivity
import com.wyzro.cassandra.feature.ProbeActivityKind
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.ProcessRegistry
import com.wyzro.cassandra.feature.QueuedEvent
import com.wyzro.cassandra.feature.SearchState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit

/** One planned enqueue with its scheduling and notification choices. */
internal data class EnqueueRequest(
    val plan: EnqueueDownloads.Plan,
    val scheduledAtMillis: Long = 0,
    val chargingOnly: Boolean? = null,
    val notify: Boolean = true,
    val changeUrl: String? = null,
    val restoreInput: String = "",
    // Null when the enqueue did not start from a preview; such an
    // enqueue must never close whatever preview is on screen.
    val previewGeneration: Long?,
)

enum class SearchSubmitOutcome {
    BLANK,
    BULK,
    ANALYZE,
    SEARCH,
}

private const val GENERIC_ENGINE_MESSAGE =
    "The download failed. Open the task log for details."

/**
 * Search, probe, and enqueue state for Home and Quick Download. All
 * dependencies are seams; unit tests drive it with fakes.
 */
class HomeController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val settingsController: SettingsUpdater,
    private val clock: () -> Long = System::currentTimeMillis,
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

    // Repeat searches and provider switches back are instant; the
    // extractor itself is the slow part, so results are kept briefly.
    // Incognito searches never read or write this cache.
    private data class CachedSearch(
        val results: List<com.wyzro.cassandra.core.model.PlaylistEntry>,
        val storedAtMillis: Long,
    )

    private val searchCache = LinkedHashMap<String, CachedSearch>()
    private val searchRegistry = ProcessRegistry("search")

    private val probes = ProbeCoordinator(clock)

    /** Preview/screenshot seam: set probe state without reflection. */
    fun showProbePreview(state: ProbeState) {
        _probeState.value = state
    }

    /** Preview/screenshot seam: set search state without reflection. */
    fun showSearchPreview(state: SearchState) {
        _searchState.value = state
    }

    fun isMeteredNetwork(): Boolean = platform.isMeteredNetwork()

    /** Generic engine failures get copy for the action the user took. */
    private fun contextMessage(message: String, fallbackRes: Int): String =
        if (message == GENERIC_ENGINE_MESSAGE) platform.string(fallbackRes) else message

    /**
     * Cookie status bookkeeping is best-effort: a storage failure while
     * recording "valid"/"needs-login" must not replace the search or
     * probe outcome the user is about to see, or crash the app.
     * Cancellation and programming errors still propagate.
     */
    private suspend fun markCookieStatus(profileId: String, status: String) {
        runCatchingCancellable { cookies.markStatus(profileId, status) }
    }

    /**
     * Releases the materialized cookie file after a search or probe.
     * Read-back persists any session the site rotated; if that storage
     * write fails, the already-published result or failure stands
     * instead of an uncaught exception in a finally block. The vault
     * deletes the file on the last lease release even when read-back
     * fails, and runs to completion under cancellation.
     */
    private suspend fun releaseCookieFile(profileId: String?, file: File?) {
        if (profileId != null && file != null) {
            runCatchingCancellable { cookies.readBackAndDelete(profileId, file) }
        } else {
            file?.delete()
        }
    }

    suspend fun importLinks(uri: String) = platform.readLinkImport(uri)

    fun communityVideoId(url: String, extractor: String, mediaId: String) =
        engine.communityVideoId(url, extractor, mediaId)

    suspend fun communitySegments(videoId: String, categories: String, apiBase: String) =
        engine.communitySegments(videoId, categories, apiBase)

    suspend fun communityBranding(videoId: String, apiBase: String) =
        engine.communityBranding(videoId, apiBase)

    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions? = null) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        settingsController.updateSettings { it.copy(lastSearchSource = source.name) }
        hideProbe()
        searchJob?.cancel()
        searchRegistry.cancelAll(engine::cancel)
        val run = searchRegistry.begin(stageCount = 1)
        searchJob = scope.launch {
            var cookieProfileId: String? = null
            var cookieFile: File? = null
            var safeMode = false
            // Ticker stages stream in from the engine output thread;
            // the lock keeps appends ordered and the state current.
            val activityLock = Any()
            var searchActivity: List<ProbeActivity> = emptyList()
            fun appendSearchActivity(rawActivity: ProbeActivity) {
                // A search stays a search: playlist/resolving lines
                // are engine framing, not a user stage. Only the
                // searching stage itself, a real challenge, or a
                // retry may replace the line, always under the
                // source the user picked.
                val activity = when (rawActivity.kind) {
                    ProbeActivityKind.SEARCH -> ProbeActivity(
                        ProbeActivityKind.SEARCH,
                        primary = source.label,
                    )
                    ProbeActivityKind.CHALLENGE,
                    ProbeActivityKind.CHALLENGE_RESOLVED,
                    ProbeActivityKind.CAPTCHA,
                    ProbeActivityKind.CAPTCHA_RESOLVED,
                    ProbeActivityKind.RETRY,
                    ProbeActivityKind.COOKIE_PROFILE,
                    ProbeActivityKind.COOKIE_NONE,
                    ProbeActivityKind.COOKIE_VALID,
                    ProbeActivityKind.COOKIE_REJECTED,
                    ProbeActivityKind.PO_TOKEN,
                    ProbeActivityKind.RATE_LIMIT,
                    ProbeActivityKind.LOGIN_GATE,
                    ProbeActivityKind.AGE_GATE,
                    -> rawActivity
                    else -> return
                }
                synchronized(activityLock) {
                    searchActivity =
                        ProbeActivityLog.append(searchActivity, activity)
                    if (searchRegistry.isCurrent(run) &&
                        _searchState.value is SearchState.Searching
                    ) {
                        _searchState.value = SearchState.Searching(
                            source,
                            query,
                            searchActivity,
                        )
                    }
                }
            }
            try {
                val settings = settingsRepository.current()
                safeMode = settings.safeMode
                val effectiveForKey = (options ?: settings.defaultOptions).let {
                    if (settings.safeMode) it.sanitizedForSafeMode() else it
                }
                val searchUrl = source.query(query)
                cookieProfileId = if (settings.safeMode) {
                    null
                } else {
                    cookies.resolveProfileId(
                        effectiveForKey.cookieProfileId,
                        source.siteUrl,
                    )
                }
                // Key on the full probe fingerprint, not a few option
                // fields: geo country, headers, user agent, and the
                // rest all change what the extractor returns, so a
                // cached answer from other options is a wrong answer.
                val cacheKey = source.name + "\u0000" + query.lowercase() +
                    "\u0000safe=" + settings.safeMode +
                    "\u0000" + engine.probeFingerprint(
                        options = effectiveForKey,
                        cookieProfileId = cookieProfileId,
                        // Safe mode never injects the PO token provider.
                        potProviderEnabled = settings.engine
                            .potProviderEnabled && !settings.safeMode,
                        potProviderBaseUrl =
                            settings.engine.potProviderBaseUrl,
                    )
                if (!settings.incognito) {
                    val cached = synchronized(searchCache) {
                        searchCache[cacheKey]?.takeIf {
                            clock() - it.storedAtMillis < SEARCH_CACHE_TTL_MILLIS
                        }
                    }
                    if (cached != null && searchRegistry.isCurrent(run)) {
                        _searchState.value =
                            SearchState.Results(source, query, cached.results)
                        return@launch
                    }
                }
                searchActivity = ProbeActivityLog.append(
                    emptyList(),
                    ProbeActivity(
                        ProbeActivityKind.SEARCH,
                        primary = source.label,
                    ),
                )
                _searchState.value =
                    SearchState.Searching(source, query, searchActivity)
                appendSearchActivity(
                    if (cookieProfileId != null) {
                        ProbeActivity(
                            ProbeActivityKind.COOKIE_PROFILE,
                            primary = cookies.profile(cookieProfileId)
                                ?.label ?: cookieProfileId,
                        )
                    } else {
                        ProbeActivity(ProbeActivityKind.COOKIE_NONE)
                    },
                )
                settingsController.ensureEngineFresh()
                val effectiveOptions = effectiveForKey
                if (cookieProfileId != null) {
                    cookieFile = cookies.materialize(
                        cookieProfileId,
                        run.stage(0),
                    )
                }
                val potProvider = engine.potProviderInjection(
                    settings = settings,
                    url = searchUrl,
                    extractor = "",
                    options = effectiveOptions,
                    incognito = settings.incognito,
                )
                if (potProvider != null) {
                    appendSearchActivity(
                        ProbeActivity(ProbeActivityKind.PO_TOKEN),
                    )
                }
                val metadata = engine.probe(
                    url = searchUrl,
                    flatPlaylist = true,
                    options = effectiveOptions,
                    cookieFile = cookieFile,
                    processId = run.stage(0),
                    potProvider = potProvider,
                    onLog = { line ->
                        ProbeActivityParser.parse(line)
                            ?.let(::appendSearchActivity)
                    },
                    // A search lists a short result set, so it gets a
                    // shorter total deadline than a playlist listing.
                    timeoutMillis = probeDeadlineMillis(
                        kind = ProbeKind.SEARCH,
                        socketTimeoutSeconds =
                            effectiveOptions.socketTimeoutSeconds,
                        sleepRequestsSeconds =
                            effectiveOptions.sleepRequestsSeconds,
                    ),
                )
                if (cookieProfileId != null) {
                    markCookieStatus(cookieProfileId, "valid")
                }
                val rawResults = metadata.playlistEntries.filter { entry ->
                    entry.title.isNotBlank() && entry.title != "NA" &&
                        !entry.url.contains("/browse/")
                }
                // Show what the extractor returned immediately;
                // author/thumbnail enrichment updates the same list
                // instead of holding the whole search hostage.
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value =
                        SearchState.Results(source, query, rawResults)
                }
                val results = engine.enrichSearchResults(source, rawResults)
                if (!settings.incognito &&
                    !settingsRepository.current().incognito
                ) {
                    synchronized(searchCache) {
                        searchCache[cacheKey] = CachedSearch(results, clock())
                        while (searchCache.size > SEARCH_CACHE_MAX_ENTRIES) {
                            searchCache.remove(searchCache.keys.first())
                        }
                    }
                }
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Results(source, query, results)
                }
            } catch (_: EngineCanceledException) {
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Idle
                }
            } catch (_: EngineTimeoutException) {
                if (searchRegistry.isCurrent(run)) {
                    _searchState.value = SearchState.Failed(
                        source,
                        query,
                        platform.string(R.string.search_timed_out_body),
                    )
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                if (searchRegistry.isCurrent(run)) {
                    val classified = when (error) {
                        is EngineExecutionException ->
                            engine.classifyError(error.output, error.exitCode)
                        else -> engine.classifyLocalError(error)
                    }
                    if (classified.kind ==
                        com.wyzro.cassandra.core.model.ErrorKind.AUTH_REQUIRED ||
                        classified.kind ==
                        com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID
                    ) {
                        if (classified.kind ==
                            com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID &&
                            cookieProfileId != null
                        ) {
                            markCookieStatus(cookieProfileId, "needs-login")
                        }
                        _searchState.value = SearchState.Failed(
                            source,
                            query,
                            platform.string(
                                when {
                                    safeMode -> R.string.cookie_safe_mode
                                    cookieFile != null ->
                                        R.string.cookie_session_rejected
                                    cookieProfileId != null ->
                                        R.string.cookie_session_rejected
                                    else -> R.string.cookie_session_missing
                                },
                            ),
                            cookieFailureAction = when {
                                safeMode -> null
                                cookieProfileId != null ->
                                    CookieFailureAction.TEST_OR_REFRESH_PROFILE
                                else -> CookieFailureAction.ADD_PROFILE
                            },
                        )
                    } else {
                        _searchState.value = SearchState.Failed(
                            source,
                            query,
                            contextMessage(
                                classified.message,
                                R.string.search_failed_body,
                            ),
                        )
                    }
                }
            } finally {
                searchRegistry.finish(run)
                releaseCookieFile(cookieProfileId, cookieFile)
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
        // Every analyze shows a new preview instance, even for the
        // same key or an invalid link with no key at all.
        probes.markVisibleChanged()
        val url = Urls.first(rawInput) ?: rawInput.trim()
        if (!Urls.isSupportedInput(url)) {
            probes.visibleKey = null
            _probeState.value = ProbeState.Failed(
                url,
                platform.string(R.string.msg_enter_valid_link),
                previewEntry = previewEntry,
            )
            return
        }
        val settings = settingsController.settings.value
        val effectiveOptions = options ?: settings.defaultOptions
        val key = ProbeCoordinator.Key(
            url = url,
            fingerprint = probeFingerprint(effectiveOptions, settings.engine) +
                "\u0000safe=" + settings.safeMode,
        )
        probes.visibleKey = key
        probes.runs[key]?.let { existing ->
            _probeState.value = ProbeState.Analyzing(
                url,
                previewEntry,
                synchronized(existing) { existing.activity },
            )
            return
        }

        val sequence = probes.nextSequence()
        val run = ProbeCoordinator.Run(
            key = key,
            processIds = (0 until 3).map { stage ->
                "probe-$sequence-$stage-${java.util.UUID.randomUUID()}"
            },
            retainResult = !settings.incognito,
        )
        // The opening stage is a fact known at submit time; every
        // stage after it comes from the process output.
        run.activity = ProbeActivityLog.resolving(url)
            ?.let { ProbeActivityLog.append(emptyList(), it) }
            .orEmpty()
        probes.runs[key] = run
        _probeState.value = ProbeState.Analyzing(url, previewEntry, run.activity)
        run.job = scope.launch {
            var cookieFile: File? = null
            var cookieProfileId: String? = null
            var safeMode = false
            var effectiveKey = key

            // Process lines arrive on the engine output thread; the
            // run lock keeps ticker appends ordered, and only the
            // visible run may publish them.
            fun appendProbeActivity(activity: ProbeActivity) {
                synchronized(run) {
                    run.activity =
                        ProbeActivityLog.append(run.activity, activity)
                    val current =
                        _probeState.value as? ProbeState.Analyzing
                    if (probes.visibleKey == key &&
                        current != null && current.url == url
                    ) {
                        // Keep the visible preview entry, which may
                        // differ from the one this run started with.
                        _probeState.value =
                            current.copy(activity = run.activity)
                    }
                }
            }
            try {
                settingsController.ensureEngineFresh()
                val currentSettings = settingsRepository.current()
                safeMode = currentSettings.safeMode
                val metadata = probes.slots.withPermit {
                    val runOptions = (options ?: currentSettings.defaultOptions).let {
                        if (currentSettings.safeMode) it.sanitizedForSafeMode() else it
                    }
                    val potProvider = engine.potProviderInjection(
                        settings = currentSettings,
                        url = url,
                        extractor = "",
                        options = runOptions,
                        incognito = currentSettings.incognito,
                    )
                    cookieProfileId = if (currentSettings.safeMode) {
                        null
                    } else {
                        cookies.resolveProfileId(runOptions.cookieProfileId, url)
                    }
                    effectiveKey = ProbeCoordinator.Key(
                        url = url,
                        fingerprint = key.fingerprint +
                            "\u0000cookie=" + cookieProfileId.orEmpty(),
                    )
                    val cached = if (currentSettings.incognito) {
                        null
                    } else {
                        probes.cached(effectiveKey)
                    }
                    if (cached != null) {
                        cached
                    } else {
                        appendProbeActivity(
                            if (cookieProfileId != null) {
                                ProbeActivity(
                                    ProbeActivityKind.COOKIE_PROFILE,
                                    primary = cookies
                                        .profile(cookieProfileId)
                                        ?.label ?: cookieProfileId,
                                )
                            } else {
                                ProbeActivity(
                                    ProbeActivityKind.COOKIE_NONE,
                                )
                            },
                        )
                        if (potProvider != null) {
                            appendProbeActivity(
                                ProbeActivity(
                                    ProbeActivityKind.PO_TOKEN,
                                ),
                            )
                        }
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
                            onActivity = ::appendProbeActivity,
                        )
                    }
                }
                if (cookieProfileId != null && cookieFile != null) {
                    markCookieStatus(cookieProfileId, "valid")
                    appendProbeActivity(
                        ProbeActivity(ProbeActivityKind.COOKIE_VALID),
                    )
                }
                if (run.retainResult && !currentSettings.incognito) {
                    probes.store(effectiveKey, metadata)
                }
                if (probes.visibleKey == key) {
                    _probeState.value = ProbeState.Ready(url, metadata)
                }
            } catch (_: EngineCanceledException) {
                if (probes.visibleKey == key) {
                    probes.visibleKey = null
                    _probeState.value = ProbeState.Idle
                }
            } catch (error: EngineTimeoutException) {
                if (probes.visibleKey == key) {
                    _probeState.value = ProbeState.Failed(
                        url = url,
                        message = platform.string(
                            R.string.analyze_timed_out_body,
                        ),
                        technicalDetail = error.message.orEmpty(),
                        previewEntry = previewEntry,
                    )
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                val classified = when (error) {
                    is EngineExecutionException ->
                        engine.classifyError(error.output, error.exitCode)
                    else -> engine.classifyLocalError(error)
                }
                val cookieFailure = classified.kind ==
                    com.wyzro.cassandra.core.model.ErrorKind.AUTH_REQUIRED ||
                    classified.kind ==
                    com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID
                if (classified.kind ==
                    com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID &&
                    cookieProfileId != null
                ) {
                    markCookieStatus(cookieProfileId, "needs-login")
                    appendProbeActivity(
                        ProbeActivity(
                            ProbeActivityKind.COOKIE_REJECTED,
                        ),
                    )
                }
                if (probes.visibleKey == key) {
                    _probeState.value = ProbeState.Failed(
                        url = url,
                        message = if (cookieFailure) {
                            platform.string(
                                when {
                                    safeMode -> R.string.cookie_safe_mode
                                    cookieProfileId != null ->
                                        R.string.cookie_session_rejected
                                    else -> R.string.cookie_session_missing
                                },
                            )
                        } else {
                            contextMessage(
                                classified.message,
                                R.string.analyze_failed_body,
                            )
                        },
                        technicalDetail = classified.technicalDetail,
                        previewEntry = previewEntry,
                        cookieFailureAction = when {
                            !cookieFailure || safeMode -> null
                            cookieProfileId != null ->
                                CookieFailureAction.TEST_OR_REFRESH_PROFILE
                            else -> CookieFailureAction.ADD_PROFILE
                        },
                    )
                }
            } finally {
                if (probes.runs[key] === run) {
                    probes.runs.remove(key)
                }
                releaseCookieFile(cookieProfileId, cookieFile)
            }
        }
    }

    private suspend fun probeMedia(
        url: String,
        previewEntry: PlaylistEntry?,
        options: DownloadOptions,
        cookieFile: File?,
        processIds: List<String>,
        potProvider: com.wyzro.cassandra.core.model.PotProviderInjection?,
        onActivity: (ProbeActivity) -> Unit,
    ): MediaMetadata {
        val onLog: (String) -> Unit = { line ->
            ProbeActivityParser.parse(line)?.let(onActivity)
        }
        if (previewEntry != null || isSingleMediaUrl(url)) {
            return engine.probe(
                url = url,
                flatPlaylist = false,
                options = options,
                cookieFile = cookieFile,
                processId = processIds[0],
                potProvider = potProvider,
                onLog = onLog,
            )
        }
        // Both stages share one budget so a single analyze cannot hold
        // an analyzing slot for two full deadlines back to back.
        val startedAtMillis = clock()
        val flatDeadlineMillis = probeDeadlineMillis(
            kind = ProbeKind.PLAYLIST,
            socketTimeoutSeconds = options.socketTimeoutSeconds,
            sleepRequestsSeconds = options.sleepRequestsSeconds,
        )
        val singleDeadlineMillis = probeDeadlineMillis(
            kind = ProbeKind.SINGLE,
            socketTimeoutSeconds = options.socketTimeoutSeconds,
            sleepRequestsSeconds = options.sleepRequestsSeconds,
        )
        fun remainingStageMillis(): Long =
            (flatDeadlineMillis + singleDeadlineMillis -
                (clock() - startedAtMillis)).coerceAtLeast(1)
        val flat = engine.probe(
            url = url,
            flatPlaylist = true,
            options = options,
            cookieFile = cookieFile,
            processId = processIds[0],
            potProvider = potProvider,
            onLog = onLog,
            timeoutMillis = flatDeadlineMillis,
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
                        onLog = onLog,
                        timeoutMillis = minOf(
                            singleDeadlineMillis,
                            remainingStageMillis(),
                        ),
                    )
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    // The flat result is still usable on its own, so a
                    // failed or timed-out second stage degrades to it.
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
                        onLog = onLog,
                        timeoutMillis = minOf(
                            singleDeadlineMillis,
                            remainingStageMillis(),
                        ),
                    )
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    // Nothing usable came back, so a timeout must
                    // surface instead of an empty ready state.
                    if (error is EngineTimeoutException) throw error
                    flat
                }
            }
            else -> flat
        }
    }

    private fun probeFingerprint(
        options: DownloadOptions,
        engineSettings: com.wyzro.cassandra.core.settings.EngineSettings,
    ): String = engine.probeFingerprint(
        options = options,
        cookieProfileId = options.cookieProfileId,
        potProviderEnabled = engineSettings.potProviderEnabled,
        potProviderBaseUrl = engineSettings.potProviderBaseUrl,
    )

    private fun isSingleMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("list=" in lower) return false
        return Regex(
            """^https?://(?:www\.|m\.|music\.)?youtube\.com/(?:watch\?|shorts/|live/)""" +
                """|^https?://youtu\.be/""",
        ).containsMatchIn(lower)
    }

    fun cancelProbe() {
        val key = probes.visibleKey
        probes.visibleKey = null
        _probeState.value = ProbeState.Idle
        val run = key?.let { probes.runs.remove(it) } ?: return
        run.processIds.forEach(engine::cancel)
        run.job?.cancel()
    }

    private fun hideProbe() {
        probes.visibleKey = null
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
        destinationUriOverride: String = "",
        onQueued: (QueuedEvent?) -> Unit = {},
    ) {
        val previewGeneration = probes.visibleGeneration
        scope.launch {
            runCatching {
                enqueueMetadataNow(
                    previewGeneration = previewGeneration,
                    url = url,
                    metadata = metadata,
                    selectedEntries = selectedEntries,
                    options = options,
                    scheduledAtMillis = scheduledAtMillis,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    notify = true,
                    perItemOptions = perItemOptions,
                    destinationUriOverride = destinationUriOverride,
                )
            }.onSuccess { event -> onQueued(event) }
                .onFailure { error ->
                    reportEnqueueError(error)
                    onQueued(null)
                }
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
        destinationUriOverride: String = "",
        previewGeneration: Long? = null,
    ): QueuedEvent? {
        val generation = previewGeneration ?: probes.visibleGeneration
        val settings = settingsRepository.current()
        val plan = EnqueueDownloads.planMetadata(
            settings = settings,
            url = url,
            metadata = metadata,
            selectedEntries = selectedEntries,
            options = options,
            wifiOnlyOverride = wifiOnly,
            perItemOptions = perItemOptions,
            destinationUriOverride = destinationUriOverride,
        )
        rememberLastChoices(options)
        return enqueuePlanNow(
            EnqueueRequest(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            chargingOnly = chargingOnly,
            notify = notify,
            previewGeneration = generation,
            ),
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
        destinationUriOverride: String = "",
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
                    destinationUriOverride = destinationUriOverride,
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
        destinationUriOverride: String = "",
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
            destinationUriOverride = destinationUriOverride,
        )
        if (rememberChoices) rememberLastChoices(effectiveInputOptions)
        val event = enqueuePlanNow(
            EnqueueRequest(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            notify = notify,
            changeUrl = resolvedUrls.singleOrNull(),
            restoreInput = rawInput,
            previewGeneration = null,
            ),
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
        val cappedSpecs = specs.take(LoadCaps.MAX_ENQUEUE_ITEMS)
        if (cappedSpecs.size < specs.size) {
            messages.showPlural(
                R.plurals.msg_enqueue_truncated,
                LoadCaps.MAX_ENQUEUE_ITEMS,
                LoadCaps.MAX_ENQUEUE_ITEMS,
            )
        }
        val plan = EnqueueDownloads.Plan(
            specs = cappedSpecs.map { spec ->
                spec.copy(
                    options = EnqueueDownloads.effectiveOptions(settings, spec.options, spec.url),
                    destinationUri = spec.destinationUri.ifBlank {
                        settings.destinationFor(spec.options.mode)
                    },
                    incognito = spec.incognito || settings.incognito,
                )
            },
            wifiOnly = wifiOnly,
            effectiveOptions = cappedSpecs.first().options,
        )
        return enqueuePlanNow(
            EnqueueRequest(
            plan = plan,
            scheduledAtMillis = scheduledAtMillis,
            chargingOnly = chargingOnly,
            notify = notify,
            changeUrl = changeUrl,
            restoreInput = restoreInput,
            previewGeneration = null,
            ),
        )
    }

    private suspend fun enqueuePlanNow(request: EnqueueRequest): QueuedEvent? {
        val plan = request.plan
        val scheduledAtMillis = request.scheduledAtMillis
        val chargingOnly = request.chargingOnly
        val notify = request.notify
        val changeUrl = request.changeUrl
        val restoreInput = request.restoreInput
        if (plan.specs.isEmpty()) {
            messages.showRes(R.string.ui_select_at_least_one_item_to_download)
            return null
        }
        val taskIds = downloads.enqueueNow(
            specs = plan.specs,
            scheduledAtMillis = scheduledAtMillis,
            wifiOnly = plan.wifiOnly,
            chargingOnly = chargingOnly,
        )
        if (plan.truncatedCount > 0) {
            messages.showPlural(
                R.plurals.msg_enqueue_truncated,
                plan.specs.size,
                plan.specs.size,
            )
        }
        // Report tasks actually queued, not specs submitted: items
        // already in the download archive are skipped, and duplicates
        // resolve to the existing task.
        val queuedCount = taskIds.distinct().size
        // The user may have dismissed this preview and opened
        // another while queueing; only the preview that started the
        // enqueue may be closed by its success.
        val previewStillOpen = request.previewGeneration != null &&
            probes.visibleGeneration == request.previewGeneration
        val event = QueuedEvent(
            taskIds = taskIds,
            count = queuedCount,
            changeUrl = changeUrl,
            restoreInput = restoreInput,
            previewStillOpen = previewStillOpen,
        )
        if (queuedCount == 0) {
            // Nothing was queued. Say so, start nothing, and keep the
            // probe open so the options can be adjusted and retried.
            if (notify) {
                messages.showRes(R.string.msg_nothing_added_to_queue)
            } else {
                queuedEvents.emit(event)
            }
            return event
        }
        // Close it in the same synchronous stretch that judged it
        // still open, so no newer preview can appear in between.
        if (previewStillOpen) hideProbe()
        if (scheduledAtMillis > clock()) {
            // enqueueNow already refreshed the persistent wakeup through
            // the queue owner guard; scheduling again here could replace
            // a worker that is actively downloading.
            messages.showRes(R.string.ui_download_scheduled)
        } else {
            downloads.startService()
            downloadStartedEvents.emit(Unit)
            if (notify) {
                if (queuedCount == 1) {
                    messages.showRes(R.string.msg_added_to_queue)
                } else {
                    messages.showPlural(
                        R.plurals.msg_added_items_to_queue,
                        queuedCount,
                        queuedCount,
                    )
                }
            } else {
                queuedEvents.emit(event)
            }
        }
        return event
    }

    private fun reportEnqueueError(error: Throwable) {
        when (error) {
            is kotlinx.coroutines.CancellationException -> throw error
            is PreflightException ->
                messages.showRes(
                    com.wyzro.cassandra.ui.preflightMessageRes(error.reason),
                )
            is com.wyzro.cassandra.core.util.StorageBudgetExceededException ->
                messages.showRes(R.string.msg_storage_budget_reached)
            is IllegalArgumentException ->
                messages.show(error.message ?: platform.string(R.string.msg_options_not_supported))
            else -> messages.showRes(R.string.msg_could_not_queue)
        }
    }

    private companion object {
        const val SEARCH_CACHE_TTL_MILLIS = 5 * 60 * 1000L
        const val SEARCH_CACHE_MAX_ENTRIES = 16
    }
}
