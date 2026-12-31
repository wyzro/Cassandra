package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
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
import com.wyzro.cassandra.feature.ProbeActivity
import com.wyzro.cassandra.feature.ProbeActivityKind
import com.wyzro.cassandra.feature.ProbeState
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.settings.SettingsController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeActivityTest {
    @Test
    fun parserMapsRealProcessLinesToStages() {
        val cases = mapOf(
            "[youtube] Extracting URL: https://www.youtube.com/watch?v=abc" to
                ProbeActivity(ProbeActivityKind.RESOLVING, "youtube", "youtube.com"),
            "[youtube] abc123: Downloading webpage" to
                ProbeActivity(ProbeActivityKind.WEBPAGE, "youtube"),
            "[youtube] abc123: Downloading tv client config" to
                ProbeActivity(ProbeActivityKind.PLAYER, "youtube"),
            "[youtube] abc123: Downloading tv player API JSON" to
                ProbeActivity(ProbeActivityKind.PLAYER, "youtube"),
            "[vimeo] 12345: Downloading JSON metadata" to
                ProbeActivity(ProbeActivityKind.METADATA, "vimeo"),
            "[generic] Extracting information" to
                ProbeActivity(ProbeActivityKind.METADATA, "generic"),
            "[info] abc123: Downloading 1 format(s): 137+140" to
                ProbeActivity(ProbeActivityKind.FORMATS, "1"),
            "[info] Writing video subtitles to: /data/user/0/app/title.en.vtt" to
                ProbeActivity(ProbeActivityKind.SUBTITLES),
            "[info] Downloading subtitles: en" to
                ProbeActivity(ProbeActivityKind.SUBTITLES, "en"),
            "[info] Writing chapters to: /data/user/0/app/title.chapters" to
                ProbeActivity(ProbeActivityKind.CHAPTERS),
            "[info] Writing thumbnail to: /data/user/0/app/title.webp" to
                ProbeActivity(ProbeActivityKind.THUMBNAIL),
            "[download] Downloading playlist: Some title" to
                ProbeActivity(ProbeActivityKind.PLAYLIST),
            "[download] Downloading item 3 of 20" to
                ProbeActivity(ProbeActivityKind.PLAYLIST, "3", "20"),
            "[youtube:tab] Playlist PL123: Downloading 42 items" to
                ProbeActivity(ProbeActivityKind.PLAYLIST, secondary = "42"),
            "[youtube:search] Extracting URL: ytsearch10:lofi beats" to
                ProbeActivity(ProbeActivityKind.SEARCH, "youtube"),
            "[youtube] Solving JS challenges using quickjs" to
                ProbeActivity(ProbeActivityKind.CHALLENGE, "QuickJS"),
            "WARNING: [youtube] [jsc] Error solving 2 challenge requests " +
                "using \"quickjs\" provider" to
                ProbeActivity(ProbeActivityKind.CHALLENGE, "QuickJS"),
            "[download] Got error: HTTP Error 503. Retrying (2/3)..." to
                ProbeActivity(ProbeActivityKind.RETRY, "2", "3"),
        )
        cases.forEach { (line, expected) ->
            assertEquals(line, expected, ProbeActivityParser.parse(line))
        }
    }

    @Test
    fun parserNeverSurfacesSecretsSignedUrlsOrRawText() {
        // Signed query strings collapse to the host.
        val resolving = ProbeActivityParser.parse(
            "[generic] Extracting URL: https://cdn.example.test/v.mp4" +
                "?token=supersecret&sig=abcdef123456",
        )
        assertEquals(
            ProbeActivity(ProbeActivityKind.RESOLVING, "generic", "cdn.example.test"),
            resolving,
        )
        // Secret-bearing, debug, JSON, and unknown lines are dropped.
        listOf(
            "[debug] [youtube] Extracting URL: https://youtube.com/watch?v=x",
            "{\"id\":\"abc\",\"formats\":[{\"url\":\"https://signed.test/x\"}]}",
            "[youtube] Using cookie file: /data/user/0/app/cookies.txt",
            "[youtube] Authorization: Bearer abcdef1234567890",
            "[youtube] Downloading webpage with proxy http://user:pass@proxy.test:8080",
            "[youtube] po_token=supersecret Downloading webpage",
            "--add-header \"Cookie: session=supersecret\"",
            "[youtube] Some extractor-specific note with a title",
            "ERROR: Sign in to confirm you are not a bot",
            "",
            "   ",
        ).forEach { line ->
            assertNull(line, ProbeActivityParser.parse(line))
        }
        // A mapped stage never carries the signed URL or path with it.
        val thumbnail = ProbeActivityParser.parse(
            "[info] Downloading thumbnail from https://i.ytimg.com/x.jpg?sig=abcdef123456",
        )
        assertEquals(ProbeActivity(ProbeActivityKind.THUMBNAIL), thumbnail)
    }

    @Test
    fun logBoundsSanitizesAndDedupes() {
        var lines = emptyList<ProbeActivity>()
        repeat(20) { index ->
            lines = ProbeActivityLog.append(
                lines,
                ProbeActivity(ProbeActivityKind.WEBPAGE, "extractor$index"),
            )
        }
        assertEquals(ProbeActivityLog.MAX_LINES, lines.size)
        assertEquals("extractor19", lines.last().primary)

        // Consecutive duplicates collapse.
        val once = ProbeActivityLog.append(
            emptyList(),
            ProbeActivity(ProbeActivityKind.METADATA, "youtube"),
        )
        assertEquals(
            once,
            ProbeActivityLog.append(
                once,
                ProbeActivity(ProbeActivityKind.METADATA, "youtube"),
            ),
        )

        // Fast counters update in place instead of flooding the ticker.
        var playlist = ProbeActivityLog.append(
            emptyList(),
            ProbeActivity(ProbeActivityKind.PLAYLIST),
        )
        playlist = ProbeActivityLog.append(
            playlist,
            ProbeActivity(ProbeActivityKind.PLAYLIST, "1", "20"),
        )
        playlist = ProbeActivityLog.append(
            playlist,
            ProbeActivity(ProbeActivityKind.PLAYLIST, "2", "20"),
        )
        assertEquals(
            listOf(ProbeActivity(ProbeActivityKind.PLAYLIST, "2", "20")),
            playlist,
        )

        // Controller resolving line merges with the extractor line.
        var resolving = ProbeActivityLog.append(
            emptyList(),
            ProbeActivity(ProbeActivityKind.RESOLVING, secondary = "youtube.com"),
        )
        resolving = ProbeActivityLog.append(
            resolving,
            ProbeActivity(ProbeActivityKind.RESOLVING, "youtube", "youtube.com"),
        )
        assertEquals(
            listOf(
                ProbeActivity(ProbeActivityKind.RESOLVING, "youtube", "youtube.com"),
            ),
            resolving,
        )

        // Fields are single-line, bounded, and secret-free.
        assertEquals(
            "one line",
            ProbeActivityLog.sanitizeField("one\nline\t"),
        )
        assertEquals(
            "youtube.com",
            ProbeActivityLog.sanitizeField(
                "https://www.youtube.com/watch?v=x&token=secret",
            ),
        )
        assertEquals("", ProbeActivityLog.sanitizeField("token=supersecret"))
        assertEquals(
            "",
            ProbeActivityLog.sanitizeField("a".repeat(48)),
        )
        val long = ProbeActivityLog.sanitizeField("word ".repeat(40))
        assertTrue(long.length <= ProbeActivityLog.MAX_FIELD_CHARS)
        assertTrue(long.endsWith("…"))
        assertFalse(long.contains("\n"))
    }

    @Test
    fun engineAndCookieStagesCarryNamesOnly() {
        assertEquals(
            ProbeActivity(ProbeActivityKind.ENGINE, "2025.11.12", "QuickJS"),
            ProbeActivityLog.engine("2025.11.12", "quickjs"),
        )
        assertEquals(
            ProbeActivity(ProbeActivityKind.ENGINE, "2025.11.12", "QuickJS"),
            ProbeActivityLog.engine("v2025.11.12", ""),
        )
        assertEquals(
            ProbeActivity(ProbeActivityKind.ENGINE, "", "Deno"),
            ProbeActivityLog.engine("not a version", "deno"),
        )
        // A runtime path is never shown.
        assertEquals("", ProbeActivityLog.runtimeLabel("/data/user/0/node"))
        val cookie = ProbeActivityLog.append(
            emptyList(),
            ProbeActivityLog.cookieProfile("Main account", "youtube.com"),
        )
        assertEquals(
            listOf(
                ProbeActivity(
                    ProbeActivityKind.COOKIE_PROFILE,
                    "Main account",
                    "youtube.com",
                ),
            ),
            cookie,
        )
    }

    @Test
    fun elapsedLabelStaysQuietThenCounts() {
        assertEquals("", probeElapsedLabel(0))
        assertEquals("", probeElapsedLabel(1))
        assertEquals("2s", probeElapsedLabel(2))
        assertEquals("59s", probeElapsedLabel(59))
        assertEquals("1:00", probeElapsedLabel(60))
        assertEquals("2:05", probeElapsedLabel(125))
    }

    @Test
    fun analyzeStreamsRealStagesAndKeepsCancel() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = FakeEngineGateway(
            probeGate = gate,
            probeLines = listOf(
                "[youtube] Extracting URL: https://www.youtube.com/watch?v=abc&token=secret",
                "[youtube] abc: Downloading webpage",
                "[youtube] Solving JS challenges using quickjs",
                "[info] abc: Downloading 1 format(s): 137+140",
                "[debug] Authorization: Bearer secret",
            ),
        )
        val cookies = FakeCookieRepository(
            profiles = listOf(
                CookieProfileUi(
                    id = "yt",
                    label = "Main account",
                    siteKey = "youtube.com",
                    createdAtMillis = 1,
                    updatedAtMillis = 1,
                ),
            ),
            resolvedProfileId = "yt",
        )
        val home = homeController(engine, cookies)

        home.analyze(
            "https://www.youtube.com/watch?v=abc",
            DownloadOptions(),
            null,
        )
        val analyzing = home.probeState.value as ProbeState.Analyzing
        assertEquals(
            listOf(
                ProbeActivityKind.ENGINE,
                ProbeActivityKind.RESOLVING,
                ProbeActivityKind.COOKIE_PROFILE,
                ProbeActivityKind.WEBPAGE,
                ProbeActivityKind.CHALLENGE,
                ProbeActivityKind.FORMATS,
            ),
            analyzing.activity.map { it.kind },
        )
        assertEquals("2026.01.01", analyzing.activity.first().primary)
        assertEquals("QuickJS", analyzing.activity.first().secondary)
        assertEquals("Main account", analyzing.activity[2].primary)
        assertFalse(
            analyzing.activity.any { line ->
                "secret" in line.primary || "secret" in line.secondary
            },
        )

        home.cancelProbe()
        assertEquals(ProbeState.Idle, home.probeState.value)
        gate.complete(Unit)
    }

    @Test
    fun searchStreamsRealStagesAndKeepsCancel() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = FakeEngineGateway(
            probeGate = gate,
            probeLines = listOf(
                "[youtube:search] Extracting URL: ytsearch10:lofi",
                "[download] Downloading playlist: lofi",
                "[download] Downloading item 2 of 10",
            ),
        )
        val home = homeController(engine)

        home.search(SearchSource.YOUTUBE, "lofi", DownloadOptions())
        val searching = home.searchState.value as SearchState.Searching
        assertEquals(
            listOf(
                ProbeActivityKind.ENGINE,
                ProbeActivityKind.SEARCH,
                ProbeActivityKind.PLAYLIST,
            ),
            searching.activity.map { it.kind },
        )
        assertEquals("YouTube", searching.activity[1].primary)
        assertEquals("lofi", searching.activity[1].secondary)
        assertEquals("2", searching.activity[2].primary)
        assertEquals("10", searching.activity[2].secondary)

        home.cancelSearch()
        assertEquals(SearchState.Idle, home.searchState.value)
        gate.complete(Unit)
    }

    private fun homeController(
        engine: FakeEngineGateway,
        cookies: FakeCookieRepository = FakeCookieRepository(),
    ): HomeController {
        val settings = FakeSettingsRepository()
        val templates = FakeTemplateRepository()
        val observed = FakeObservedSourceRepository()
        val messages = FakeMessageSink()
        val downloads = FakeDownloadGateway()
        val settingsController = SettingsController(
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
        return HomeController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            settingsController = settingsController,
            clock = { 1_000L },
            engine = engine,
            cookies = cookies,
            downloads = downloads,
            platform = FakePlatformActions(),
            messages = messages,
        )
    }
}
