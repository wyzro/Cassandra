package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.util.BoundedHttp
import com.wyzro.cassandra.core.util.Redaction
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReliabilityTest {

    @Test
    fun redactionCoversSpacedSecretValues() {
        val redacted = Redaction.redactLines(
            listOf(
                "--add-header X-Custom-Auth: spaced-header-secret",
                "--add-header 'X-Api: quoted secret value'",
                "--extractor-args youtube:po_token=extractor secret",
                "X-Custom: Bearer plain-header-secret",
                "--header Authorization: Bearer auth-secret",
                "--password = spaced-equals-secret",
                "--password= hunter2-secret",
                "--password my pass phrase",
                "--password \"quoted pass\" --format best",
                "\"password\": \"json-secret\"",
                "po token: spaced-name-secret",
                "api key: spaced-key-secret",
                "token: bare-token-secret",
                "Authorization Bearer no-colon-secret",
                "Bearer standalone-secret1",
                "https://example.test/?token = query-secret",
                "socks5://user:socks-secret@proxy.example.test:1080",
                "https://cdn.example.test/v.mp4?auth_key=authkey-secret&x=1",
                "https://s3.example.test/v?X-Amz-Signature=amz-secret",
                "{\"Cookie\": \"SID=json-cookie-secret\"}",
                "{\"Set-Cookie\": \"session=json-session-secret\"}",
                "https://cdn.example.test/v?token%3Dencoded-secret",
            ),
        )
        listOf(
            "spaced-header-secret",
            "quoted secret value",
            "extractor secret",
            "plain-header-secret",
            "auth-secret",
            "spaced-equals-secret",
            "hunter2-secret",
            "my pass phrase",
            "quoted pass",
            "json-secret",
            "spaced-name-secret",
            "spaced-key-secret",
            "bare-token-secret",
            "no-colon-secret",
            "standalone-secret1",
            "query-secret",
            "socks-secret",
            "authkey-secret",
            "amz-secret",
            "json-cookie-secret",
            "json-session-secret",
            "encoded-secret",
        ).forEach { secret ->
            assertFalse("leaked $secret in: $redacted", redacted.contains(secret))
        }
        assertTrue(redacted.contains("--format best"))
        assertEquals(
            "ERROR: basic authentication failed",
            Redaction.redact("ERROR: basic authentication failed"),
        )
        assertEquals(
            "--tokenize visible-value",
            Redaction.redact("--tokenize visible-value"),
        )
    }

    @Test
    fun communitySegmentsAreCapped() {
        val body = buildString {
            append('[')
            repeat(1_005) { index ->
                if (index > 0) append(',')
                append(
                    """{"segment":[$index,${index + 1}],"category":"sponsor"}""",
                )
            }
            append(']')
        }
        assertEquals(1_000, CommunityMetadata.parseSegments(body).size)
        assertTrue(
            CommunityMetadata.parseSegments("x".repeat(512 * 1024 + 1))
                .isEmpty(),
        )
        val exact = BoundedHttp.readBounded(
            ByteArrayInputStream(ByteArray(1_024)),
            maxBytes = 1_024L,
            maxMillis = 5_000,
        )
        assertEquals(1_024, exact?.size)
        val over = BoundedHttp.readBounded(
            ByteArrayInputStream(ByteArray(1_025)),
            maxBytes = 1_024L,
            maxMillis = 5_000,
        )
        assertEquals(null, over)
    }

    @Test
    fun probeParserCapsCollectionsAndRejectsOversizedOutput() {
        val entries = (1..5_005).joinToString(",") { index ->
            """{"id":"id$index","url":"https://example.test/$index","title":"T$index"}"""
        }
        val formats = (1..505).joinToString(",") { index ->
            """{"format_id":"f$index","ext":"mp4"}"""
        }
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """{"id":"root","title":"Root","entries":[$entries],"formats":[$formats]}""",
        )
        assertEquals(5_005, metadata.playlistEntries.size)
        assertEquals(505, metadata.formats.size)

        val hugeEntries = (1..50_001).joinToString(",") { "{\"id\":\"x$it\"}" }
        try {
            ProbeParser(Json { ignoreUnknownKeys = true }).parse(
                "{\"id\":\"root\",\"entries\":[$hugeEntries]}",
                flatPlaylist = true,
            )
            fail("entry count beyond the cap must be rejected, not truncated")
        } catch (expected: IllegalArgumentException) {
            // expected
        }

        try {
            ProbeParser(Json).parse("x".repeat(16 * 1024 * 1024 + 1))
            fail("oversized probe output must be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun probeParserTruncatesOversizedCollections() {
        val formats = (1..2_005).joinToString(",") { index ->
            """{"format_id":"f$index","ext":"mp4"}"""
        }
        val chapters = (1..10_005).joinToString(",") { index ->
            """{"title":"C$index","start_time":$index,"end_time":${index + 1}}"""
        }
        val thumbnails = (1..105).joinToString(",") { index ->
            """{"url":"https://example.test/t$index.jpg","width":$index,"height":$index}"""
        }
        val subtitleLanguages = (1..1_005).joinToString(",") { index ->
            """"lang$index":[{"ext":"vtt","name":"L$index"}]"""
        }
        val description = "d".repeat(100_005)
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """{"id":"root","title":"Root","description":"$description",""" +
                """"formats":[$formats],"chapters":[$chapters],""" +
                """"thumbnails":[$thumbnails],"subtitles":{$subtitleLanguages}}""",
        )
        assertEquals(2_000, metadata.formats.size)
        assertEquals(10_000, metadata.chapters.size)
        assertEquals(100_000, metadata.description.length)
        assertEquals(1_000, metadata.subtitles.size)
        // Only the first hundred thumbnails are considered, so the
        // largest of those wins instead of a later oversized entry.
        assertEquals("https://example.test/t100.jpg", metadata.thumbnailUrl)
    }

    @Test
    fun classifierScansBoundedSampleOfHugeOutput() {
        val output = "HTTP Error 403: Forbidden\n" +
            "x".repeat(500_000) +
            "\nERROR: requested format is not available"
        val classified = ErrorClassifier.classify(output, 1)
        assertEquals(ErrorKind.FORBIDDEN, classified.kind)
        assertTrue(classified.technicalDetail.length <= 6_000)
    }

    @Test
    fun classifierDetailRedactsSecretCrossingCutBoundary() {
        val output = "Cookie: " + "s".repeat(20_000) +
            "\nERROR: requested format is not available"
        val classified = ErrorClassifier.classify(output, 1)
        assertFalse(classified.technicalDetail.contains("ssssssss"))
        assertTrue(classified.technicalDetail.length <= 6_000)
    }

    @Test
    fun reporterWritersContinueAfterWriteFailure() = runTest {
        var progressWrites = 0
        var logWrites = 0
        var errors = 0
        val reporter = TaskProgressReporter(
            applyProgress = {
                progressWrites += 1
                if (progressWrites == 1) {
                    throw IllegalStateException("database unavailable")
                }
            },
            applyLogs = {
                logWrites += 1
                if (logWrites == 1) {
                    throw IllegalStateException("database unavailable")
                }
            },
            progressIntervalMillis = 0,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
            onError = { errors += 1 },
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 10f))
        reporter.onLog("first")
        runCurrent()
        reporter.onProgress(EngineProgress(percent = 20f))
        reporter.onLog("second")
        reporter.closeAndJoin()
        assertEquals(2, progressWrites)
        assertEquals(2, logWrites)
        assertEquals(2, errors)
    }

    @Test
    fun progressReporterFlushesThrottledLatestValue() = runTest {
        val writes = mutableListOf<Float>()
        val reporter = TaskProgressReporter(
            applyProgress = { writes += it.percent },
            applyLogs = {},
            progressIntervalMillis = 500,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 10f))
        runCurrent()
        reporter.onProgress(EngineProgress(percent = 40f))
        runCurrent()
        // No newer value arrives; the throttled one must still land.
        testScheduler.advanceTimeBy(600)
        runCurrent()
        reporter.closeAndJoin()
        assertEquals(listOf(10f, 40f), writes)
    }

    @Test
    fun progressReporterDefaultCadenceCoalescesWrites() = runTest {
        val writes = mutableListOf<Float>()
        val reporter = TaskProgressReporter(
            applyProgress = { writes += it.percent },
            applyLogs = {},
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 10f))
        runCurrent()
        assertEquals(listOf(10f), writes)
        testScheduler.advanceTimeBy(1_000)
        reporter.onProgress(EngineProgress(percent = 20f))
        runCurrent()
        assertEquals(listOf(10f), writes)
        testScheduler.advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(10f, 20f), writes)
        reporter.onProgress(EngineProgress(percent = 30f))
        runCurrent()
        reporter.closeAndJoin()
        assertEquals(listOf(10f, 20f, 30f), writes)
    }

    @Test
    fun progressReporterWritesPhaseChangesWithoutWaiting() = runTest {
        val writes = mutableListOf<DownloadPhase>()
        val reporter = TaskProgressReporter(
            applyProgress = { writes += it.phase },
            applyLogs = {},
            progressIntervalMillis = 1_000,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 90f))
        runCurrent()
        // Inside the throttle window, but past the phase-change bound:
        // a state transition after a quiet period must not sit behind
        // the full cadence.
        testScheduler.advanceTimeBy(500)
        reporter.onProgress(
            EngineProgress(phase = DownloadPhase.MERGING, percent = 100f),
        )
        runCurrent()
        assertEquals(
            listOf(DownloadPhase.DOWNLOADING, DownloadPhase.MERGING),
            writes,
        )
        reporter.closeAndJoin()
    }

    @Test
    fun progressReporterSkipsDuplicatesExceptHeartbeat() = runTest {
        var writes = 0
        val reporter = TaskProgressReporter(
            applyProgress = { writes += 1 },
            applyLogs = {},
            progressIntervalMillis = 0,
            duplicateHeartbeatMillis = 60_000,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        val progress = EngineProgress(
            percent = 50f,
            downloadedBytes = 500,
            totalBytes = 1_000,
            speedBytesPerSecond = 100,
            etaSeconds = 5,
        )
        reporter.onProgress(progress)
        runCurrent()
        // Identical repeats write nothing, even with a different
        // display message.
        reporter.onProgress(progress.copy(message = "Downloading"))
        reporter.onProgress(progress)
        runCurrent()
        assertEquals(1, writes)
        // A changed value still writes at once.
        reporter.onProgress(progress.copy(downloadedBytes = 600, percent = 60f))
        runCurrent()
        assertEquals(2, writes)
        // Once the heartbeat window passes, a repeat rewrites so the
        // row's update time stays fresh for stuck detection.
        testScheduler.advanceTimeBy(60_000)
        reporter.onProgress(progress.copy(downloadedBytes = 600, percent = 60f))
        runCurrent()
        assertEquals(3, writes)
        reporter.closeAndJoin()
    }

    @Test
    fun progressReporterBoundsAlternatingPhaseWrites() = runTest {
        val writes = mutableListOf<DownloadPhase>()
        val reporter = TaskProgressReporter(
            applyProgress = { writes += it.phase },
            applyLogs = {},
            progressIntervalMillis = 1_000,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 10f))
        runCurrent()
        // Alternating phases every 100 ms for two seconds must not
        // write per event: at most one write per phase-change bound.
        for (step in 1..20) {
            testScheduler.advanceTimeBy(100)
            reporter.onProgress(
                EngineProgress(
                    phase = if (step % 2 == 1) {
                        DownloadPhase.MERGING
                    } else {
                        DownloadPhase.DOWNLOADING
                    },
                    percent = 10f + step,
                ),
            )
            runCurrent()
        }
        assertEquals(
            listOf(
                DownloadPhase.DOWNLOADING,
                DownloadPhase.MERGING,
                DownloadPhase.DOWNLOADING,
                DownloadPhase.MERGING,
                DownloadPhase.DOWNLOADING,
            ),
            writes,
        )
        // The final phase still lands through the pending path once
        // the events stop, instead of being dropped.
        reporter.onProgress(
            EngineProgress(phase = DownloadPhase.MERGING, percent = 100f),
        )
        runCurrent()
        assertEquals(5, writes.size)
        testScheduler.advanceTimeBy(1_001)
        runCurrent()
        assertEquals(6, writes.size)
        assertEquals(DownloadPhase.MERGING, writes.last())
        reporter.closeAndJoin()
    }

    @Test
    fun progressReporterDoesNotRetryFailedPhaseChangePerEvent() = runTest {
        var attempts = 0
        var errors = 0
        var failMerging = true
        val writes = mutableListOf<DownloadPhase>()
        val reporter = TaskProgressReporter(
            applyProgress = { progress ->
                attempts += 1
                if (failMerging && progress.phase == DownloadPhase.MERGING) {
                    throw IllegalStateException("database unavailable")
                }
                writes += progress.phase
            },
            applyLogs = {},
            progressIntervalMillis = 1_000,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
            onError = { errors += 1 },
        )
        reporter.start(this)
        reporter.onProgress(EngineProgress(percent = 90f))
        runCurrent()
        testScheduler.advanceTimeBy(500)
        reporter.onProgress(
            EngineProgress(phase = DownloadPhase.MERGING, percent = 100f),
        )
        runCurrent()
        assertEquals(2, attempts)
        assertEquals(1, errors)
        // The failed attempt counts toward the bound: further lines in
        // the same phase stay pending instead of retrying per event.
        repeat(10) { index ->
            reporter.onProgress(
                EngineProgress(
                    phase = DownloadPhase.MERGING,
                    percent = 100f,
                    downloadedBytes = 1_000L + index,
                ),
            )
            runCurrent()
        }
        testScheduler.advanceTimeBy(499)
        reporter.onProgress(
            EngineProgress(phase = DownloadPhase.MERGING, percent = 100f),
        )
        runCurrent()
        assertEquals(2, attempts)
        // Once the bound passes, the next line retries the phase change.
        failMerging = false
        testScheduler.advanceTimeBy(1)
        reporter.onProgress(
            EngineProgress(phase = DownloadPhase.MERGING, percent = 100f),
        )
        runCurrent()
        assertEquals(3, attempts)
        assertEquals(
            listOf(DownloadPhase.DOWNLOADING, DownloadPhase.MERGING),
            writes,
        )
        reporter.closeAndJoin()
    }

    @Test
    fun progressReporterFailedHeartbeatDoesNotResetDuplicateWindow() = runTest {
        var attempts = 0
        val reporter = TaskProgressReporter(
            applyProgress = {
                attempts += 1
                if (attempts == 2) {
                    throw IllegalStateException("database unavailable")
                }
            },
            applyLogs = {},
            progressIntervalMillis = 0,
            duplicateHeartbeatMillis = 60_000,
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 0,
        )
        reporter.start(this)
        val progress = EngineProgress(percent = 50f, downloadedBytes = 500)
        reporter.onProgress(progress)
        runCurrent()
        // The heartbeat rewrite fails, so the next duplicate must not
        // be suppressed for another heartbeat window.
        testScheduler.advanceTimeBy(60_000)
        reporter.onProgress(progress)
        runCurrent()
        assertEquals(2, attempts)
        reporter.onProgress(progress)
        runCurrent()
        assertEquals(3, attempts)
        reporter.closeAndJoin()
    }
}
