package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.CommunityMetadata
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.ProcessRunner
import com.wyzro.cassandra.core.engine.TaskProgressReporter
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.util.BoundedHttp
import com.wyzro.cassandra.core.util.Redaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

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
    fun processRunnerBoundsOutputAndEnforcesTimeout() {
        val chatty = ProcessRunner.run(
            listOf("sh", "-c", "printf 'a%.0s' $(seq 1 200000); printf tail"),
            timeoutMillis = 10_000,
            maxOutputBytes = 1_024,
        )
        assertEquals(0, chatty.exitCode)
        assertFalse(chatty.timedOut)
        assertTrue(chatty.outputTail.length <= 1_024)
        assertTrue(chatty.outputTail.endsWith("tail"))

        val startedAt = System.currentTimeMillis()
        val hung = ProcessRunner.run(
            listOf("sh", "-c", "sleep 30"),
            timeoutMillis = 200,
        )
        assertTrue(hung.timedOut)
        assertTrue(System.currentTimeMillis() - startedAt < 10_000)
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
    fun reporterWritersContinueAfterWriteFailure() = runBlocking {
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
            logBatchWindowMillis = 0,
            onError = { errors += 1 },
        )
        reporter.start(CoroutineScope(Dispatchers.Default))
        reporter.onProgress(EngineProgress(percent = 10f))
        reporter.onLog("first")
        delay(200)
        reporter.onProgress(EngineProgress(percent = 20f))
        reporter.onLog("second")
        withTimeout(2_000) { reporter.closeAndJoin() }
        assertEquals(2, progressWrites)
        assertEquals(2, logWrites)
        assertEquals(2, errors)
    }
}
