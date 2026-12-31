package com.wyzro.cassandra.core.model

import com.wyzro.cassandra.core.settings.AppSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeguardsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun safeModeDefaultsOffAndRoundTrips() {
        assertFalse(AppSettings().safeMode)
        assertFalse(AppSettings().engine.safeMode)

        val encoded = json.encodeToString(AppSettings(safeMode = true))
        assertTrue(encoded.contains("\"safeMode\":true"))
        assertTrue(json.decodeFromString<AppSettings>(encoded).safeMode)

        // Payloads written before Safe mode existed decode as off.
        val legacy = json.decodeFromString<AppSettings>(
            """{"maxConcurrentDownloads":4}""",
        )
        assertFalse(legacy.safeMode)
        assertEquals(4, legacy.maxConcurrentDownloads)

        // Flat copy and grouped copy agree.
        assertTrue(AppSettings().copy(safeMode = true).engine.safeMode)
        assertFalse(
            AppSettings(safeMode = true).copy(safeMode = false).safeMode,
        )
    }

    @Test
    fun sanitizerStripsInjectionAndKeepsFrequentChoices() {
        val options = DownloadOptions(
            mode = DownloadMode.VIDEO,
            preset = QualityPreset.P1080,
            formatSelector = "bv[height>4000]",
            formatSort = "res",
            mergeOutputFormat = "mkv",
            remuxVideo = "webm",
            writeSubtitles = true,
            sponsorBlockMode = SponsorBlockMode.REMOVE,
            filenameTemplate = "%(title)s.%(ext)s",
            cookieProfileId = "profile-1",
            poToken = "token",
            impersonate = "chrome",
            userAgent = "agent",
            httpHeaders = "X-Test: 1",
            noCheckCertificates = true,
            useAria2c = true,
            aria2cConnections = 16,
            concurrentFragments = 32,
            proxy = "socks5://127.0.0.1:1080",
            customArguments = "--no-mtime",
            customCommand = "yt-dlp {url}",
            extractorArguments = "youtube:player_client=web",
            jsRuntime = "node",
            matchFilters = "duration>60",
            retries = 99,
            downloadArchive = true,
            sponsorBlockApi = "https://example.test",
        )
        val safe = options.sanitizedForSafeMode()

        assertEquals(DownloadMode.VIDEO, safe.mode)
        assertEquals(QualityPreset.P1080, safe.preset)
        assertEquals("mp4", safe.mergeOutputFormat)
        assertTrue(safe.writeSubtitles)
        assertEquals(SponsorBlockMode.REMOVE, safe.sponsorBlockMode)
        assertEquals("%(title)s.%(ext)s", safe.filenameTemplate)

        assertEquals("", safe.formatSelector)
        assertEquals("", safe.formatSort)
        assertEquals("", safe.remuxVideo)
        assertNull(safe.cookieProfileId)
        assertEquals("", safe.poToken)
        assertEquals("", safe.impersonate)
        assertEquals("", safe.userAgent)
        assertEquals("", safe.httpHeaders)
        assertFalse(safe.noCheckCertificates)
        assertFalse(safe.useAria2c)
        assertEquals(DownloadOptions().concurrentFragments, safe.concurrentFragments)
        assertEquals("", safe.proxy)
        assertEquals("", safe.customArguments)
        assertEquals("", safe.customCommand)
        assertEquals("", safe.extractorArguments)
        assertEquals("quickjs", safe.jsRuntime)
        assertEquals("", safe.matchFilters)
        assertEquals(DownloadOptions().retries, safe.retries)
        assertFalse(safe.downloadArchive)
        assertEquals("", safe.sponsorBlockApi)
    }

    @Test
    fun sanitizerFallsBackFromCustomModes() {
        val custom = DownloadOptions(
            mode = DownloadMode.CUSTOM,
            preset = QualityPreset.CUSTOM_FORMAT,
            customCommand = "yt-dlp {url}",
        ).sanitizedForSafeMode()
        assertEquals(DownloadMode.VIDEO, custom.mode)
        assertEquals(QualityPreset.COMPATIBILITY, custom.preset)
        assertEquals("", custom.customCommand)

        val audio = DownloadOptions(
            mode = DownloadMode.AUDIO,
            audioFormat = "mp3",
            mergeOutputFormat = "mkv",
        ).sanitizedForSafeMode()
        assertEquals(DownloadMode.AUDIO, audio.mode)
        assertEquals("mp3", audio.audioFormat)
    }

    @Test
    fun stablePresetsMatchOnlyRealSiteHosts() {
        assertEquals(
            StableSitePreset.YOUTUBE_COMPATIBLE_MP4,
            stableSitePresetForUrl("https://www.youtube.com/watch?v=1"),
        )
        assertEquals(
            StableSitePreset.YOUTUBE_COMPATIBLE_MP4,
            stableSitePresetForUrl("https://music.youtube.com/watch?v=1"),
        )
        assertEquals(
            StableSitePreset.YOUTUBE_COMPATIBLE_MP4,
            stableSitePresetForUrl("https://youtu.be/abc"),
        )
        assertEquals(
            StableSitePreset.SOCIAL_BEST_COMPATIBLE,
            stableSitePresetForUrl("https://vm.tiktok.com/abc"),
        )
        assertEquals(
            StableSitePreset.SOCIAL_BEST_COMPATIBLE,
            stableSitePresetForUrl("https://www.instagram.com/reel/abc"),
        )
        assertEquals(
            StableSitePreset.SOUNDCLOUD_MP3,
            stableSitePresetForUrl("https://soundcloud.com/artist/track"),
        )
        assertNull(stableSitePresetForUrl("https://youtube.com.example.test/"))
        assertNull(stableSitePresetForUrl("https://notyoutube.com/watch"))
        assertNull(stableSitePresetForUrl("https://example.test/youtube.com"))
        assertNull(stableSitePresetForUrl(""))
    }

    @Test
    fun stablePresetsApplyWithoutOverridingAudioOrSubtitles() {
        val youtube = DownloadOptions(preset = QualityPreset.BEST)
            .withStableSitePreset("https://www.youtube.com/watch?v=1")
        assertEquals(DownloadMode.VIDEO, youtube.mode)
        assertEquals(QualityPreset.COMPATIBILITY, youtube.preset)
        assertEquals("mp4", youtube.mergeOutputFormat)

        val social = DownloadOptions(preset = QualityPreset.P2160)
            .withStableSitePreset("https://www.tiktok.com/@a/video/1")
        assertEquals(QualityPreset.COMPATIBILITY, social.preset)

        val soundCloud = DownloadOptions()
            .withStableSitePreset("https://soundcloud.com/a/b")
        assertEquals(DownloadMode.AUDIO, soundCloud.mode)
        assertEquals("mp3", soundCloud.audioFormat)

        val audioKept = DownloadOptions(
            mode = DownloadMode.AUDIO,
            audioFormat = "opus",
        ).withStableSitePreset("https://www.youtube.com/watch?v=1")
        assertEquals(DownloadMode.AUDIO, audioKept.mode)
        assertEquals("opus", audioKept.audioFormat)

        val subtitlesKept = DownloadOptions(mode = DownloadMode.SUBTITLES)
            .withStableSitePreset("https://soundcloud.com/a/b")
        assertEquals(DownloadMode.SUBTITLES, subtitlesKept.mode)

        val other = DownloadOptions(preset = QualityPreset.BEST)
            .withStableSitePreset("https://example.test/video")
        assertEquals(QualityPreset.BEST, other.preset)
    }

    @Test
    fun loadCapsBoundEveryLargeInput() {
        assertEquals(500, LoadCaps.cappedEnqueueCount(10_000))
        assertEquals(0, LoadCaps.cappedEnqueueCount(-1))
        assertEquals(9_500, LoadCaps.truncatedEnqueueCount(10_000))
        assertEquals(0, LoadCaps.truncatedEnqueueCount(500))
        assertEquals(1, LoadCaps.effectiveHistoryLimit(0))
        assertEquals(10_000, LoadCaps.effectiveHistoryLimit(100_000))
        assertEquals(500, LoadCaps.effectiveHistoryLimit(500))
        assertEquals(1, LoadCaps.effectiveLogRetentionDays(0))
        assertEquals(365, LoadCaps.effectiveLogRetentionDays(3_650))
        assertEquals(50, LoadCaps.effectiveSearchResultLimit(500))
        assertEquals(20, LoadCaps.effectiveSearchResultLimit(20))
        assertEquals(0, LoadCaps.effectiveSearchResultLimit(0))
        assertEquals(200, LoadCaps.cappedSearchQuery("x".repeat(500)).length)
        assertEquals("lofi", LoadCaps.cappedSearchQuery("  lofi  "))
    }

    @Test
    fun probeDeadlineBoundsEveryKind() {
        // Default socket timeout: search shortest, playlist longest.
        assertEquals(90_000L, probeDeadlineMillis(ProbeKind.SEARCH, 30))
        assertEquals(120_000L, probeDeadlineMillis(ProbeKind.SINGLE, 30))
        assertEquals(300_000L, probeDeadlineMillis(ProbeKind.PLAYLIST, 30))
        // A short socket timeout never shrinks the base budget.
        assertEquals(90_000L, probeDeadlineMillis(ProbeKind.SEARCH, 5))
        assertEquals(300_000L, probeDeadlineMillis(ProbeKind.PLAYLIST, 0))
        // A user-raised socket timeout extends past one socket window.
        assertEquals(345_000L, probeDeadlineMillis(ProbeKind.SEARCH, 300))
        assertEquals(360_000L, probeDeadlineMillis(ProbeKind.SINGLE, 300))
        assertEquals(450_000L, probeDeadlineMillis(ProbeKind.PLAYLIST, 300))
        // Out-of-range socket values are clamped, deadline stays finite.
        assertEquals(345_000L, probeDeadlineMillis(ProbeKind.SEARCH, 10_000))
        // User request pacing extends the budget per kind.
        assertEquals(
            140_000L,
            probeDeadlineMillis(ProbeKind.SEARCH, 30, sleepRequestsSeconds = 10),
        )
        assertEquals(
            270_000L,
            probeDeadlineMillis(ProbeKind.SINGLE, 30, sleepRequestsSeconds = 10),
        )
        assertEquals(
            600_000L,
            probeDeadlineMillis(ProbeKind.PLAYLIST, 30, sleepRequestsSeconds = 10),
        )
        // Extreme pacing is capped so the bound always holds.
        assertEquals(
            1_800_000L,
            probeDeadlineMillis(ProbeKind.PLAYLIST, 300, sleepRequestsSeconds = 3_600),
        )
        assertEquals(
            90_000L,
            probeDeadlineMillis(ProbeKind.SEARCH, 30, sleepRequestsSeconds = -5),
        )
    }

    @Test
    fun workerRetryBudgetIsBounded() {
        assertTrue(shouldRetryWorker(attemptCount = 0, maxRetries = 5))
        assertTrue(shouldRetryWorker(attemptCount = 4, maxRetries = 5))
        assertFalse(shouldRetryWorker(attemptCount = 5, maxRetries = 5))
        assertFalse(shouldRetryWorker(attemptCount = 0, maxRetries = 0))
    }

    @Test
    fun startupEngineCheckIsThrottledToDailyCadence() {
        val now = 10L * ENGINE_CHECK_MIN_INTERVAL_MILLIS
        fun due(
            lastCheckedMillis: Long,
            urgent: Boolean = false,
            attemptCount: Int = 0,
        ) = startupEngineCheckDue(lastCheckedMillis, now, urgent, attemptCount)

        assertTrue(due(lastCheckedMillis = 0))
        assertFalse(due(lastCheckedMillis = now))
        assertFalse(
            due(lastCheckedMillis = now - ENGINE_CHECK_MIN_INTERVAL_MILLIS + 1),
        )
        assertTrue(
            due(lastCheckedMillis = now - ENGINE_CHECK_MIN_INTERVAL_MILLIS),
        )
        // A stale engine and a WorkManager retry bypass the throttle.
        assertTrue(due(lastCheckedMillis = now, urgent = true))
        assertTrue(due(lastCheckedMillis = now, attemptCount = 1))
        // Clock skew or an imported future timestamp never suppresses.
        assertTrue(due(lastCheckedMillis = now + 1))
    }

    @Test
    fun observedRunStartsSourceOnlyWhenReserveFitsBudget() {
        val budget = 8 * 60_000L
        val reserve = 150_000L
        assertTrue(observedRunCanStartAnotherSource(0, budget, reserve))
        assertTrue(
            observedRunCanStartAnotherSource(budget - reserve, budget, reserve),
        )
        assertFalse(
            observedRunCanStartAnotherSource(
                budget - reserve + 1,
                budget,
                reserve,
            ),
        )
        assertFalse(observedRunCanStartAnotherSource(budget, budget, reserve))
    }

    @Test
    fun observedContinuationStagesAlternate() {
        assertEquals(1, nextObservedContinuationStage(0))
        assertEquals(0, nextObservedContinuationStage(1))
        assertEquals(1, nextObservedContinuationStage(7))
    }

    @Test
    fun observedContinuationChainIsBounded() {
        assertTrue(observedContinuationAllowed(0))
        assertTrue(
            observedContinuationAllowed(MAX_OBSERVED_CONTINUATION_DEPTH - 1),
        )
        assertFalse(observedContinuationAllowed(MAX_OBSERVED_CONTINUATION_DEPTH))
        assertFalse(observedContinuationAllowed(-1))
    }

    @Test
    fun migrationSnapshotTakenOncePerSourceVersion() {
        assertTrue(
            shouldSnapshotBeforeMigration(
                payloadVersion = 1,
                existingSnapshotVersion = null,
                currentVersion = 2,
            ),
        )
        assertFalse(
            shouldSnapshotBeforeMigration(
                payloadVersion = 1,
                existingSnapshotVersion = 1,
                currentVersion = 2,
            ),
        )
        assertFalse(
            shouldSnapshotBeforeMigration(
                payloadVersion = 2,
                existingSnapshotVersion = null,
                currentVersion = 2,
            ),
        )
        assertTrue(
            shouldSnapshotBeforeMigration(
                payloadVersion = 2,
                existingSnapshotVersion = 1,
                currentVersion = 3,
            ),
        )
        assertFalse(
            shouldSnapshotBeforeMigration(
                payloadVersion = 0,
                existingSnapshotVersion = null,
                currentVersion = 2,
            ),
        )
    }

    @Test
    fun sqliteUserVersionReadsHeaderOnly() {
        val header = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
            .copyInto(header)
        header[63] = 4
        assertEquals(4, sqliteUserVersion(header))

        header[60] = 1
        header[63] = 0
        assertEquals(1 shl 24, sqliteUserVersion(header))

        assertNull(sqliteUserVersion(ByteArray(100)))
        assertNull(sqliteUserVersion(ByteArray(10)))
    }
}
