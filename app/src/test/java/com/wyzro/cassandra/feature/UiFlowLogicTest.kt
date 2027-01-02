package com.wyzro.cassandra.feature

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.redactedForExport
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineTimeoutException
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.fakes.FakeAppUpdateGateway
import com.wyzro.cassandra.fakes.FakeBackupFileStore
import com.wyzro.cassandra.fakes.FakeCookieRepository
import com.wyzro.cassandra.fakes.FakeDownloadGateway
import com.wyzro.cassandra.fakes.FakeEngineGateway
import com.wyzro.cassandra.fakes.FakeMessageSink
import com.wyzro.cassandra.fakes.FakeObservedSourceRepository
import com.wyzro.cassandra.fakes.FakePlatformActions
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.fakes.FakeTaskRepository
import com.wyzro.cassandra.fakes.FakeTemplateRepository
import com.wyzro.cassandra.fakes.FakeTemporaryFileCleaner
import com.wyzro.cassandra.feature.downloads.DownloadSort
import com.wyzro.cassandra.feature.downloads.DownloadStatusFilter
import com.wyzro.cassandra.feature.downloads.DownloadTypeFilter
import com.wyzro.cassandra.feature.downloads.DownloadsFilter
import com.wyzro.cassandra.feature.downloads.DownloadsFilterState
import com.wyzro.cassandra.feature.home.HomeController
import com.wyzro.cassandra.feature.home.SearchHistory
import com.wyzro.cassandra.feature.home.SearchSubmitOutcome
import com.wyzro.cassandra.feature.settings.SettingsController
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.theme.ThemePresets
import com.wyzro.cassandra.ui.theme.cassandraColorScheme
import com.wyzro.cassandra.ui.theme.resolveThemePreset
import com.wyzro.cassandra.ui.theme.selectColorScheme
import com.wyzro.cassandra.ui.ThumbnailSource
import com.wyzro.cassandra.ui.thumbnailBucket
import com.wyzro.cassandra.ui.thumbnailSource
import com.wyzro.cassandra.ui.thumbnailUrlForWidth
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFlowLogicTest {
    private fun task(
        id: String,
        title: String,
        status: TaskStatus,
        extractor: String,
        mime: String,
        size: Long,
        updated: Long,
    ) = TaskSummary(
        id = id,
        url = "https://example.com/$id",
        title = title,
        extractor = extractor,
        status = status,
        phase = DownloadPhase.COMPLETED,
        outputName = "$title.${mime.substringAfter('/')}",
        outputMimeType = mime,
        outputSizeBytes = size,
        createdAtMillis = updated - 1_000,
        updatedAtMillis = updated,
    )

    @Test
    fun downloadsFilterCombinesStatusTypeSourceQueryAndSort() {
        val tasks = listOf(
            task("a", "Summer Music", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 9, 300),
            task("b", "Summer Video", TaskStatus.COMPLETED, "youtube", "video/mp4", 20, 400),
            task("c", "Summer Live", TaskStatus.RUNNING, "soundcloud", "audio/mpeg", 30, 500),
            task("d", "Winter Music", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 40, 200),
        )
        val result = DownloadsFilter.apply(
            tasks,
            query = "summer",
            filter = DownloadsFilterState(
                status = DownloadStatusFilter.COMPLETED,
                type = DownloadTypeFilter.AUDIO,
                source = "youtube",
                sort = DownloadSort.SIZE,
            ),
        )
        assertEquals(listOf("a"), result.map { it.id })
        assertEquals(listOf("soundcloud", "youtube"), DownloadsFilter.sources(tasks))
    }

    @Test
    fun downloadsSortsByNameAndOldest() {
        val tasks = listOf(
            task("b", "Beta", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 1, 200),
            task("a", "Alpha", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 1, 300),
        )
        assertEquals(
            listOf("a", "b"),
            DownloadsFilter.apply(
                tasks,
                "",
                DownloadsFilterState(sort = DownloadSort.NAME),
            ).map { it.id },
        )
        assertEquals(
            listOf("b", "a"),
            DownloadsFilter.apply(
                tasks,
                "",
                DownloadsFilterState(sort = DownloadSort.OLDEST),
            ).map { it.id },
        )
    }

    @Test
    fun searchHistoryDedupesCapsAndRemoves() {
        var values = emptyList<String>()
        repeat(15) { index ->
            values = SearchHistory.add(values, SearchSource.YOUTUBE, "query $index")
        }
        values = SearchHistory.add(values, SearchSource.YOUTUBE, "Query 14")
        val decoded = SearchHistory.decode(values)
        assertEquals(SearchHistory.MAX_ENTRIES, decoded.size)
        assertEquals("Query 14", decoded.first().query)
        assertEquals(1, decoded.count { it.query.equals("query 14", true) })
        val removed = SearchHistory.remove(values, decoded.first())
        assertTrue(SearchHistory.decode(removed).none {
            it.query.equals("query 14", true)
        })
    }

    @Test
    fun searchHistorySurvivesSettingsRoundTripAndOldJson() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val settings = AppSettings(
            searchHistory = listOf("YOUTUBE\tsummer music"),
        )
        val encoded = json.encodeToString(AppSettings.serializer(), settings)
        val decoded = json.decodeFromString(AppSettings.serializer(), encoded)
        assertEquals(settings.searchHistory, decoded.searchHistory)
        val old = json.decodeFromString(
            AppSettings.serializer(),
            """{"lastSearchSource":"SOUNDCLOUD"}""",
        )
        assertEquals("SOUNDCLOUD", old.lastSearchSource)
        assertTrue(old.searchHistory.isEmpty())
    }

    @Test
    fun backupExportExcludesSearchHistoryAndOldBackupsDecode() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val backup = CassandraBackup(
            exportedAtMillis = 1,
            settings = AppSettings(
                searchHistory = listOf("YOUTUBE\tprivate query"),
            ),
        )
        val exported = json.encodeToString(
            CassandraBackup.serializer(),
            backup.redactedForExport(json),
        )
        assertFalse(exported.contains("private query"))
        assertTrue(
            json.decodeFromString(CassandraBackup.serializer(), exported)
                .settings.searchHistory.isEmpty(),
        )
        val withHistory = json.decodeFromString(
            CassandraBackup.serializer(),
            """{"exportedAtMillis":1,"settings":{"searchHistory":["YOUTUBE\told query"]}}""",
        )
        assertEquals(1, withHistory.settings.searchHistory.size)
        val withoutHistory = json.decodeFromString(
            CassandraBackup.serializer(),
            """{"exportedAtMillis":1,"settings":{}}""",
        )
        assertTrue(withoutHistory.settings.searchHistory.isEmpty())
    }

    @Test
    fun backgroundPromptOnlyWhenRestrictedAndNotDismissed() {
        assertTrue(BackgroundActivity.shouldPrompt(false, false))
        assertFalse(BackgroundActivity.shouldPrompt(true, false))
        assertFalse(BackgroundActivity.shouldPrompt(false, true))
        assertFalse(BackgroundActivity.shouldPrompt(true, true))
    }

    @Test
    fun dismissedProbeKeepsRunningAndResultIsReused() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = FakeEngineGateway(probeGate = gate)
        val home = homeController(engine)
        val entry = PlaylistEntry(
            id = "abc",
            url = "https://www.youtube.com/watch?v=abc",
            title = "Title",
        )

        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertEquals(listOf(false), engine.probeFlatFlags)

        home.clearProbe()
        assertEquals(ProbeState.Idle, home.probeState.value)
        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertTrue(home.probeState.value is ProbeState.Analyzing)

        gate.complete(Unit)
        assertTrue(home.probeState.value is ProbeState.Ready)
        home.clearProbe()
        home.analyze(entry.url, DownloadOptions(), entry)
        assertEquals(1, engine.probeCalls)
        assertTrue(home.probeState.value is ProbeState.Ready)
    }

    @Test
    fun queuedPreviewDoesNotCloseOrNavigateAfterUserMovesOn() = runTest {
        val downloads = FakeDownloadGateway()
        val home = homeController(FakeEngineGateway(), downloads = downloads)
        home.analyze("https://youtu.be/aaaaaaaaaaa", DownloadOptions(), null)
        val ready = home.probeState.value as ProbeState.Ready

        // Queueing hangs in the gateway while the user dismisses
        // this preview and opens another one.
        val gate = CompletableDeferred<Unit>()
        downloads.enqueueGate = gate
        var queued: QueuedEvent? = null
        home.enqueueMetadata(
            ready.url,
            ready.metadata,
            emptyList(),
            DownloadOptions(),
        ) { queued = it }
        home.clearProbe()
        home.analyze("https://youtu.be/bbbbbbbbbbb", DownloadOptions(), null)
        assertTrue(home.probeState.value is ProbeState.Ready)

        gate.complete(Unit)
        assertEquals(1, queued?.count)
        assertEquals(false, queued?.previewStillOpen)
        val current = home.probeState.value as ProbeState.Ready
        assertEquals("https://youtu.be/bbbbbbbbbbb", current.url)
    }

    @Test
    fun queuedPreviewStillClosesWhenItStayedOpen() = runTest {
        val home = homeController(FakeEngineGateway())
        home.analyze("https://youtu.be/aaaaaaaaaaa", DownloadOptions(), null)
        val ready = home.probeState.value as ProbeState.Ready

        var queued: QueuedEvent? = null
        home.enqueueMetadata(
            ready.url,
            ready.metadata,
            emptyList(),
            DownloadOptions(),
        ) { queued = it }

        assertEquals(1, queued?.count)
        assertEquals(true, queued?.previewStillOpen)
        assertEquals(ProbeState.Idle, home.probeState.value)
    }

    @Test
    fun directEnqueueDoesNotCloseAnOpenPreview() = runTest {
        val home = homeController(FakeEngineGateway())
        home.analyze("https://youtu.be/aaaaaaaaaaa", DownloadOptions(), null)
        assertTrue(home.probeState.value is ProbeState.Ready)

        val event = home.enqueueUrlsNow("https://youtu.be/ccccccccccc")

        assertEquals(1, event?.count)
        assertEquals(false, event?.previewStillOpen)
        val current = home.probeState.value as ProbeState.Ready
        assertEquals("https://youtu.be/aaaaaaaaaaa", current.url)
    }

    @Test
    fun probeTimeoutSurfacesTimedOutFailureNotIdle() = runTest {
        val engine = FakeEngineGateway(probeFailure = EngineTimeoutException())
        val home = homeController(engine)

        home.search(SearchSource.YOUTUBE, "lofi", DownloadOptions())
        val searchState = home.searchState.value
        assertTrue(searchState is SearchState.Failed)
        assertEquals(
            "string-${R.string.search_timed_out_body}",
            (searchState as SearchState.Failed).message,
        )
        // Search passes its own shorter total deadline to the engine.
        assertEquals(listOf(90_000L), engine.probeTimeouts)

        home.analyze(
            "https://www.youtube.com/watch?v=abc",
            DownloadOptions(),
            null,
        )
        val probeState = home.probeState.value
        assertTrue(probeState is ProbeState.Failed)
        assertEquals(
            "string-${R.string.analyze_timed_out_body}",
            (probeState as ProbeState.Failed).message,
        )
    }

    @Test
    fun supersededProviderPingResultIsNotDelivered() = runTest {
        val engine = FakeEngineGateway()
        val gate = CompletableDeferred<PotPingResult>()
        engine.pingGates["http://127.0.0.1:4416"] = gate
        engine.pingResult = PotPingResult.OK
        val settings = settingsController(engine)
        val staleResults = mutableListOf<PotPingResult>()
        val latestResults = mutableListOf<PotPingResult>()

        // The first test is still in flight when the address is
        // edited and tested again; only the newer result may land.
        settings.pingPotProvider("http://127.0.0.1:4416") {
            staleResults += it
        }
        settings.pingPotProvider("http://127.0.0.1:4417") {
            latestResults += it
        }
        assertEquals(listOf(PotPingResult.OK), latestResults)

        gate.complete(PotPingResult.UNREACHABLE)
        assertTrue(staleResults.isEmpty())
        assertEquals(listOf(PotPingResult.OK), latestResults)
    }

    @Test
    fun latestProviderPingFailureIsStillDelivered() = runTest {
        val engine = FakeEngineGateway()
        val gate = CompletableDeferred<PotPingResult>()
        engine.pingGates["http://127.0.0.1:4416"] = gate
        val settings = settingsController(engine)
        val results = mutableListOf<PotPingResult>()

        settings.pingPotProvider("http://127.0.0.1:4416") { results += it }
        gate.completeExceptionally(IOException("connection refused"))

        assertEquals(listOf(PotPingResult.UNREACHABLE), results)
    }

    @Test
    fun searchAndAnalyzeApplyResolvedCookieProfile() = runTest {
        val engine = FakeEngineGateway()
        val cookies = FakeCookieRepository(resolvedProfileId = "youtube-profile")
        val home = homeController(engine, cookies = cookies)

        home.search(SearchSource.YOUTUBE, "MrBeast", DownloadOptions())
        assertTrue(home.searchState.value is SearchState.Results)
        assertEquals(listOf(true), engine.probeCookieFiles)
        assertEquals(listOf("youtube-profile"), cookies.materializedProfileIds)

        home.analyze("https://youtu.be/cmGMlzXlbUQ", DownloadOptions(), null)
        assertTrue(home.probeState.value is ProbeState.Ready)
        assertEquals(listOf(true, true), engine.probeCookieFiles)
        assertTrue(cookies.resolveUrls.any { it.contains("youtu.be") })
    }

    @Test
    fun cookieFailureCopyDistinguishesMissingFromRejectedProfile() = runTest {
        val failure = EngineExecutionException(
            "ERROR: Sign in to confirm you are not a bot",
            1,
        )
        val rejectedCookies =
            FakeCookieRepository(resolvedProfileId = "youtube-profile")
        val rejectedHome = homeController(
            FakeEngineGateway(probeFailure = failure),
            cookies = rejectedCookies,
        )
        rejectedHome.analyze(
            "https://youtu.be/cmGMlzXlbUQ",
            DownloadOptions(),
            null,
        )
        val rejected = rejectedHome.probeState.value as ProbeState.Failed
        assertEquals(
            "string-${R.string.cookie_session_rejected}",
            rejected.message,
        )
        assertEquals(
            CookieFailureAction.TEST_OR_REFRESH_PROFILE,
            rejected.cookieFailureAction,
        )
        // Auth-required can be private/members-only; it must not
        // condemn an otherwise valid profile.
        assertTrue(rejectedCookies.markedStatuses.isEmpty())

        val missingHome = homeController(
            FakeEngineGateway(probeFailure = failure),
        )
        missingHome.analyze(
            "https://youtu.be/cmGMlzXlbUQ",
            DownloadOptions(),
            null,
        )
        val missing = missingHome.probeState.value as ProbeState.Failed
        assertEquals(
            "string-${R.string.cookie_session_missing}",
            missing.message,
        )
        assertEquals(CookieFailureAction.ADD_PROFILE, missing.cookieFailureAction)
    }

    @Test
    fun cookieBookkeepingFailureKeepsSearchAndProbeResults() = runTest {
        // Recording the profile status and reading the rotated session
        // back are best-effort storage writes; their failure must not
        // turn a successful search or probe into a failure or crash.
        val cookies = FakeCookieRepository(resolvedProfileId = "youtube-profile")
        cookies.markStatusFailure = IOException("disk full")
        cookies.readBackFailure = IOException("disk full")
        val home = homeController(FakeEngineGateway(), cookies = cookies)

        home.search(SearchSource.YOUTUBE, "MrBeast", DownloadOptions())
        assertTrue(home.searchState.value is SearchState.Results)

        home.analyze("https://youtu.be/cmGMlzXlbUQ", DownloadOptions(), null)
        assertTrue(home.probeState.value is ProbeState.Ready)

        // The bookkeeping really was attempted (and failed) on both
        // paths; the results above are not vacuous.
        assertEquals(2, cookies.materializedProfileIds.size)
        assertEquals(2, cookies.markStatusAttempts)
        assertEquals(2, cookies.readBackAttempts)
    }

    @Test
    fun cookieBookkeepingFailureKeepsCookieFailureState() = runTest {
        // Same guard on the failure path: marking the profile
        // needs-login and releasing the cookie file happen around the
        // failure state, so their failure must not swallow it.
        val failure = EngineExecutionException(
            "ERROR: cookies are no longer valid",
            1,
        )
        val cookies = FakeCookieRepository(resolvedProfileId = "youtube-profile")
        cookies.markStatusFailure = IOException("disk full")
        cookies.readBackFailure = IOException("disk full")
        val home = homeController(
            FakeEngineGateway(probeFailure = failure),
            cookies = cookies,
        )

        home.analyze("https://youtu.be/cmGMlzXlbUQ", DownloadOptions(), null)
        val probe = home.probeState.value as ProbeState.Failed
        assertEquals(
            "string-${R.string.cookie_session_rejected}",
            probe.message,
        )
        assertEquals(
            CookieFailureAction.TEST_OR_REFRESH_PROFILE,
            probe.cookieFailureAction,
        )

        home.search(SearchSource.YOUTUBE, "MrBeast", DownloadOptions())
        val search = home.searchState.value as SearchState.Failed
        assertEquals(
            "string-${R.string.cookie_session_rejected}",
            search.message,
        )
        assertEquals(
            CookieFailureAction.TEST_OR_REFRESH_PROFILE,
            search.cookieFailureAction,
        )
    }

    @Test
    fun thumbnailVariantMatchesDisplayWidth() {
        val url = "https://i.ytimg.com/vi/abc/maxresdefault.jpg"
        assertEquals(
            "https://i.ytimg.com/vi/abc/mqdefault.jpg",
            thumbnailUrlForWidth(url, 320),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            thumbnailUrlForWidth(url, 640),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/sddefault.jpg",
            thumbnailUrlForWidth(url, 960),
        )
        assertEquals(320, thumbnailBucket(288))
        assertEquals(960, thumbnailBucket(1_080))
        assertEquals(
            "https://example.com/image.jpg",
            thumbnailUrlForWidth("https://example.com/image.jpg", 320),
        )
    }

    @Test
    fun thumbnailPrefersLocalFrameAndFallsBackBothWays() {
        val url = "https://example.com/image.jpg"
        val local = "/data/thumb.jpg"
        // A captured frame needs no network and cannot expire.
        assertEquals(
            ThumbnailSource.LOCAL,
            thumbnailSource(url, local, localFailed = false, remoteFailed = false),
        )
        assertEquals(
            ThumbnailSource.LOCAL,
            thumbnailSource("", local, localFailed = false, remoteFailed = false),
        )
        // A deleted local file falls back to the remote address.
        assertEquals(
            ThumbnailSource.REMOTE,
            thumbnailSource(url, local, localFailed = true, remoteFailed = false),
        )
        // No local frame: remote only, as before.
        assertEquals(
            ThumbnailSource.REMOTE,
            thumbnailSource(url, "", localFailed = false, remoteFailed = false),
        )
        // Both sources gone or failed: placeholder, no request.
        assertEquals(
            ThumbnailSource.NONE,
            thumbnailSource(url, local, localFailed = true, remoteFailed = true),
        )
        assertEquals(
            ThumbnailSource.NONE,
            thumbnailSource("", "", localFailed = false, remoteFailed = false),
        )
        assertEquals(
            ThumbnailSource.NONE,
            thumbnailSource(url, "", localFailed = false, remoteFailed = true),
        )
    }

    @Test
    fun submitSearchRoutesAndRecordsHistoryUnlessIncognito() = runTest {
        val engine = FakeEngineGateway(probeGate = CompletableDeferred(Unit))
        val settings = FakeSettingsRepository()
        val home = homeController(engine, settings)

        assertEquals(
            SearchSubmitOutcome.BLANK,
            home.submitSearch(SearchSource.YOUTUBE, "  ", DownloadOptions()),
        )
        assertEquals(
            SearchSubmitOutcome.BULK,
            home.submitSearch(
                SearchSource.YOUTUBE,
                "https://example.test/a https://example.test/b",
                DownloadOptions(),
            ),
        )
        assertEquals(0, engine.probeCalls)
        assertEquals(
            SearchSubmitOutcome.ANALYZE,
            home.submitSearch(
                SearchSource.YOUTUBE,
                "https://www.youtube.com/watch?v=abc",
                DownloadOptions(),
            ),
        )
        assertTrue(settings.current().searchHistory.isEmpty())

        assertEquals(
            SearchSubmitOutcome.SEARCH,
            home.submitSearch(SearchSource.SOUNDCLOUD, "lofi beats", DownloadOptions()),
        )
        assertEquals("SOUNDCLOUD", settings.current().lastSearchSource)
        assertEquals(1, settings.current().searchHistory.size)
        assertTrue(settings.current().searchHistory.single().contains("lofi beats"))

        settings.replace(settings.current().copy(incognito = true))
        assertEquals(
            SearchSubmitOutcome.SEARCH,
            home.submitSearch(SearchSource.YOUTUBE, "secret query", DownloadOptions()),
        )
        assertEquals(1, settings.current().searchHistory.size)
        assertFalse(
            settings.current().searchHistory.any { it.contains("secret query") },
        )

        home.removeSearchHistory(
            com.wyzro.cassandra.feature.home.SearchHistoryEntry(
                SearchSource.SOUNDCLOUD,
                "lofi beats",
            ),
        )
        assertTrue(settings.current().searchHistory.isEmpty())
    }

    private fun homeController(
        engine: EngineGateway,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        cookies: FakeCookieRepository = FakeCookieRepository(),
        downloads: FakeDownloadGateway = FakeDownloadGateway(),
    ): HomeController {
        val messages = FakeMessageSink()
        return HomeController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            settingsController = settingsController(
                engine,
                settings,
                downloads,
                messages,
            ),
            clock = { 1_000L },
            engine = engine,
            cookies = cookies,
            downloads = downloads,
            platform = FakePlatformActions(),
            messages = messages,
        )
    }

    private fun settingsController(
        engine: EngineGateway,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        downloads: FakeDownloadGateway = FakeDownloadGateway(),
        messages: FakeMessageSink = FakeMessageSink(),
    ): SettingsController {
        val templates = FakeTemplateRepository()
        val observed = FakeObservedSourceRepository()
        return SettingsController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            templatesRepository = templates,
            observedSourcesRepository = observed,
            tasks = FakeTaskRepository(),
            engine = engine,
            downloads = downloads,
            backupManager = BackupManager(settings, templates, observed, Json),
            backupFiles = FakeBackupFileStore(),
            temporaryFiles = FakeTemporaryFileCleaner(),
            appUpdates = FakeAppUpdateGateway(),
            platform = FakePlatformActions(),
            messages = messages,
        )
    }

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val channel = value.toDouble()
            return if (channel <= 0.04045) {
                channel / 12.92
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(foreground: Color, background: Color): Double {
        val first = luminance(foreground)
        val second = luminance(background)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    @Test
    fun everyThemeKeepsReadableTextAndProgress() {
        ThemePresets.forEach { accent ->
            listOf(false, true).forEach { dark ->
                val scheme = cassandraColorScheme(accent, darkTheme = dark)
                val textPairs = listOf(
                    scheme.onPrimary to scheme.primary,
                    scheme.onPrimaryContainer to scheme.primaryContainer,
                    scheme.onSecondaryContainer to scheme.secondaryContainer,
                    scheme.onTertiaryContainer to scheme.tertiaryContainer,
                    scheme.onSurface to scheme.background,
                    scheme.onSurfaceVariant to scheme.surfaceContainerLow,
                    scheme.onErrorContainer to scheme.errorContainer,
                )
                textPairs.forEach { (foreground, background) ->
                    assertTrue(
                        "${accent.primaryArgb} dark=$dark contrast ${contrast(foreground, background)}",
                        contrast(foreground, background) >= 4.5,
                    )
                }
                assertTrue(
                    "${accent.primaryArgb} dark=$dark progress contrast",
                    contrast(scheme.primary, scheme.surfaceContainerHighest) >= 3.0,
                )
            }
        }
    }

    @Test
    fun themesAreTintedThreeColorAndLegacySeedsResolve() {
        ThemePresets.forEach { preset ->
            listOf(false, true).forEach { dark ->
                val scheme = cassandraColorScheme(preset, darkTheme = dark)
                // Background stays neutral Material with a barely
                // perceptible theme tint, never a color wash.
                val channels = listOf(scheme.background.red, scheme.background.green, scheme.background.blue)
                val spread = channels.max() - channels.min()
                assertTrue("tint spread $spread dark=$dark", spread in 0.015f..0.045f)
                // Stock Material tonal tiers.
                if (dark) {
                    assertTrue(scheme.background.red < 0.12f)
                    assertTrue(scheme.surfaceContainerHighest.red > scheme.background.red)
                } else {
                    assertTrue(scheme.background.red > 0.88f)
                    assertTrue(scheme.surfaceContainerHighest.red < scheme.background.red)
                }
                assertTrue(scheme.surfaceContainerHigh != scheme.background)
                // Three distinct families.
                assertTrue(scheme.primary != scheme.secondary)
                assertTrue(scheme.secondary != scheme.tertiary)
                assertTrue(scheme.primary != scheme.tertiary)
            }
            // Stored seeds from before presets resolve back to the preset.
            assertEquals(preset, resolveThemePreset(preset.primaryArgb))
        }
        // Unknown seed takes the nearest hue instead of crashing.
        assertEquals(ThemePresets.first(), resolveThemePreset(0xFF6750A4))
    }

    @Test
    fun dynamicColorUsesWholeSystemSchemeAndDefaultsOn() {
        val systemScheme = lightColorScheme(
            primary = Color(0xFF00696D),
            secondary = Color(0xFF4A6364),
            tertiary = Color(0xFF52606F),
            surfaceContainer = Color(0xFFECEFF0),
        )
        val selected = selectColorScheme(
            dynamicScheme = systemScheme,
            seedColor = Color(0xFF6750A4),
            darkTheme = false,
            highContrast = false,
            amoled = false,
        )
        assertSame(systemScheme, selected)
        assertEquals(systemScheme.secondary, selected.secondary)
        assertEquals(systemScheme.tertiary, selected.tertiary)
        assertEquals(systemScheme.surfaceContainer, selected.surfaceContainer)
        assertNotSame(
            systemScheme,
            selectColorScheme(
                dynamicScheme = null,
                seedColor = Color(0xFF6750A4),
                darkTheme = false,
                highContrast = false,
                amoled = false,
            ),
        )
        assertTrue(AppSettings().dynamicColor)
    }

    @Test
    fun reduceMotionFollowsUserSettingOrSystemAnimator() {
        assertTrue(
            com.wyzro.cassandra.ui.effectiveReduceMotion(
                userSetting = true,
                animatorDurationScale = 1f,
            ),
        )
        assertTrue(
            com.wyzro.cassandra.ui.effectiveReduceMotion(
                userSetting = false,
                animatorDurationScale = 0f,
            ),
        )
        assertFalse(
            com.wyzro.cassandra.ui.effectiveReduceMotion(
                userSetting = false,
                animatorDurationScale = 1f,
            ),
        )
    }
}
