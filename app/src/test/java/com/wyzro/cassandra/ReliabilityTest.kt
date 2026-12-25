package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.CommunityMetadata
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.MAX_ENGINE_OUTPUT_CHARS
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.ProcessRunner
import com.wyzro.cassandra.core.engine.TaskProgressReporter
import com.wyzro.cassandra.core.engine.boundEngineOutput
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.util.Redaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
                "--add-header X-Custom-Auth: Bearer spaced-header-secret",
                "--add-header 'X-Api: quoted secret value'",
                "--extractor-args youtube:player_client=web;po_token=extractor secret",
                "X-Custom: Bearer plain-header-secret",
                "--header Authorization: Bearer auth-secret",
            ),
        )
        listOf(
            "spaced-header-secret",
            "quoted secret value",
            "extractor secret",
            "plain-header-secret",
            "auth-secret",
        ).forEach { secret ->
            assertFalse("leaked $secret in: $redacted", redacted.contains(secret))
        }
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
        assertEquals(5_000, metadata.playlistEntries.size)
        assertEquals(500, metadata.formats.size)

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
    fun engineOutputKeepsHeadAndTailWithinCap() {
        val out = "HEAD" + "a".repeat(MAX_ENGINE_OUTPUT_CHARS)
        val err = "b".repeat(MAX_ENGINE_OUTPUT_CHARS) + "TAIL"
        val bounded = boundEngineOutput(out, err)
        assertTrue(bounded.length <= MAX_ENGINE_OUTPUT_CHARS + 1)
        assertTrue(bounded.startsWith("HEAD"))
        assertTrue(bounded.endsWith("TAIL"))
        assertEquals("one\ntwo", boundEngineOutput("one", "two"))
    }

    @Test
    fun reporterWritersDisableThemselvesOnWriteFailure() = runBlocking {
        var progressWrites = 0
        var logWrites = 0
        val reporter = TaskProgressReporter(
            applyProgress = {
                progressWrites += 1
                throw IllegalStateException("database unavailable")
            },
            applyLogs = {
                logWrites += 1
                throw IllegalStateException("database unavailable")
            },
            progressIntervalMillis = 0,
            logBatchWindowMillis = 0,
        )
        reporter.start(CoroutineScope(Dispatchers.Default))
        reporter.onProgress(EngineProgress(percent = 10f))
        reporter.onLog("line")
        withTimeout(2_000) { reporter.closeAndJoin() }
        assertEquals(1, progressWrites)
        assertEquals(1, logWrites)
    }
}
