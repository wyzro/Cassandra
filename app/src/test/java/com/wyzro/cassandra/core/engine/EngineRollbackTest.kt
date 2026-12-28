package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.UpdateChannel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EngineRollbackTest {
    private class FakeGateway : EngineGateway {
        var currentVersion: String = YtDlpEngine.BUNDLED_YTDLP_VERSION
        var versionAfterUpdate: String = UPDATED_VERSION
        var nextExitCode: Int = 0
        var nextOutput: String = ""
        var canaryExitCode: Int = 0
        var canaryOutput: String? = null
        var resetFails: Boolean = false
        var resetCount: Int = 0
        var updateCount: Int = 0

        override fun initialize() = Unit
        override fun version(): String = currentVersion
        override fun update(channel: UpdateChannel) {
            updateCount++
            currentVersion = versionAfterUpdate
        }

        override fun execute(
            url: String,
            arguments: List<String>,
            processId: String,
            onProgress: (Float, Long, String) -> Unit,
        ): GatewayResponse =
            if ("--version" in arguments) {
                GatewayResponse(canaryExitCode, canaryOutput ?: currentVersion, 1)
            } else {
                GatewayResponse(nextExitCode, nextOutput, 1)
            }

        override fun destroyProcess(processId: String): Boolean = true

        override fun resetToBundled() {
            if (resetFails) throw IllegalStateException("reset failed")
            resetCount++
            currentVersion = YtDlpEngine.BUNDLED_YTDLP_VERSION
        }
    }

    private fun engine(gateway: FakeGateway) =
        YtDlpEngine(ProbeParser(Json { ignoreUnknownKeys = true }), gateway)

    private suspend fun download(engine: YtDlpEngine) {
        engine.download(
            spec = DownloadSpec(url = "https://example.test/watch?v=1"),
            processId = "test-${System.nanoTime()}",
            context = CommandContext(outputTemplate = "/tmp/out.%(ext)s"),
            onProgress = {},
            onLog = {},
        )
    }

    private suspend fun downloadExpectingFailure(engine: YtDlpEngine) {
        try {
            download(engine)
            fail("download should have failed")
        } catch (expected: EngineExecutionException) {
            // expected
        }
    }

    @Test
    fun extractorFailureAfterUpdateRollsBackOnceToBundled(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        val freshness = engine.ensureFresh(UpdateChannel.STABLE, force = true)
        assertEquals(EngineFreshnessStatus.UPDATED, freshness.status)
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())

        gateway.nextExitCode = 1
        gateway.nextOutput = "ERROR: Unable to extract player response"
        downloadExpectingFailure(engine)

        assertEquals(1, gateway.resetCount)
        assertEquals(YtDlpEngine.BUNDLED_YTDLP_VERSION, engine.version())
        assertEquals("", engine.pendingEngineVersion())
        assertEquals(UPDATED_VERSION, engine.rolledBackEngineVersion())

        // A second failure on the bundled version never rolls back again.
        downloadExpectingFailure(engine)
        assertEquals(1, gateway.resetCount)
    }

    @Test
    fun successfulDownloadProvesUpdatedVersion(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.ensureFresh(UpdateChannel.STABLE, force = true)
        gateway.nextExitCode = 0
        download(engine)
        assertEquals("", engine.pendingEngineVersion())

        gateway.nextExitCode = 1
        gateway.nextOutput = "ERROR: Unable to extract player response"
        downloadExpectingFailure(engine)
        assertEquals(0, gateway.resetCount)
        assertEquals(UPDATED_VERSION, engine.version())
    }

    @Test
    fun siteRejectionAfterUpdateDoesNotRollBack(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.ensureFresh(UpdateChannel.STABLE, force = true)

        gateway.nextExitCode = 1
        gateway.nextOutput = "ERROR: HTTP Error 403: Forbidden"
        downloadExpectingFailure(engine)
        assertEquals(0, gateway.resetCount)
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())

        gateway.nextOutput = "ERROR: HTTP Error 429: Too Many Requests"
        downloadExpectingFailure(engine)
        assertEquals(0, gateway.resetCount)
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())
    }

    @Test
    fun crashSignatureAfterUpdateRollsBackButPlainUnknownDoesNot(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.ensureFresh(UpdateChannel.STABLE, force = true)

        gateway.nextExitCode = 1
        gateway.nextOutput = "ERROR: something unexpected happened"
        downloadExpectingFailure(engine)
        assertEquals(0, gateway.resetCount)
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())

        gateway.nextOutput = "Traceback (most recent call last):\n" +
            "ModuleNotFoundError: No module named 'yt_dlp.extractor'"
        downloadExpectingFailure(engine)
        assertEquals(1, gateway.resetCount)
        assertEquals(YtDlpEngine.BUNDLED_YTDLP_VERSION, engine.version())
    }

    @Test
    fun failureWithoutPendingUpdateDoesNotRollBack(): Unit = runBlocking {
        val gateway = FakeGateway().apply {
            currentVersion = UPDATED_VERSION
            nextExitCode = 1
            nextOutput = "ERROR: Unable to extract player response"
        }
        val engine = engine(gateway)
        downloadExpectingFailure(engine)
        assertEquals(0, gateway.resetCount)
    }

    @Test
    fun automaticUpdateIsHeldAfterRollbackButManualUpdateOverrides(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.ensureFresh(UpdateChannel.STABLE, force = true)
        gateway.nextExitCode = 1
        gateway.nextOutput = "ERROR: Unable to extract player response"
        downloadExpectingFailure(engine)
        assertEquals(1, gateway.resetCount)
        val updatesBeforeHold = gateway.updateCount

        // Automatic freshness checks keep the bundled version instead of
        // reinstalling the version that just failed, and report CURRENT
        // so a retrying caller proceeds on the bundled engine.
        val held = engine.ensureFresh(UpdateChannel.STABLE, force = true)
        assertEquals(EngineFreshnessStatus.CURRENT, held.status)
        assertTrue(held.canRetryAfterEngineUpdate)
        assertEquals(updatesBeforeHold, gateway.updateCount)
        assertEquals(YtDlpEngine.BUNDLED_YTDLP_VERSION, engine.version())

        // A manual update is the user's explicit choice and overrides.
        engine.update(UpdateChannel.STABLE)
        assertEquals(updatesBeforeHold + 1, gateway.updateCount)
        assertEquals(UPDATED_VERSION, engine.version())
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())
    }

    @Test
    fun manualResetRestoresBundledAndClearsPending(): Unit = runBlocking {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.ensureFresh(UpdateChannel.STABLE, force = true)
        assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())

        val active = engine.resetToBundled()
        assertEquals(YtDlpEngine.BUNDLED_YTDLP_VERSION, active)
        assertEquals(1, gateway.resetCount)
        assertEquals("", engine.pendingEngineVersion())
    }

    @Test
    fun canaryFailureRollsBackImmediatelyAndMarksVersionBad(): Unit = runBlocking {
        val gateway = FakeGateway().apply {
            canaryExitCode = 1
            canaryOutput = "Traceback (most recent call last): ImportError"
        }
        val engine = engine(gateway)
        val freshness = engine.ensureFresh(UpdateChannel.STABLE, force = true)

        // Rolled back before any download ran; CURRENT so a retrying
        // caller proceeds on the bundled engine.
        assertEquals(EngineFreshnessStatus.CURRENT, freshness.status)
        assertTrue(freshness.canRetryAfterEngineUpdate)
        assertEquals(1, gateway.resetCount)
        assertEquals(YtDlpEngine.BUNDLED_YTDLP_VERSION, engine.version())
        assertEquals("", engine.pendingEngineVersion())
        assertEquals(UPDATED_VERSION, engine.rolledBackEngineVersion())

        // The bad version is held from automatic reinstall.
        val updatesBefore = gateway.updateCount
        engine.ensureFresh(UpdateChannel.STABLE, force = true)
        assertEquals(updatesBefore, gateway.updateCount)
    }

    @Test
    fun canaryReportingWrongVersionFails(): Unit = runBlocking {
        val gateway = FakeGateway().apply {
            canaryOutput = YtDlpEngine.BUNDLED_YTDLP_VERSION
        }
        val engine = engine(gateway)
        val freshness = engine.ensureFresh(UpdateChannel.STABLE, force = true)
        assertEquals(EngineFreshnessStatus.CURRENT, freshness.status)
        assertEquals(1, gateway.resetCount)
        assertEquals(UPDATED_VERSION, engine.rolledBackEngineVersion())
    }

    @Test
    fun canaryFailureWithFailedRollbackReportsFailedAndKeepsPending(): Unit =
        runBlocking {
            val gateway = FakeGateway().apply {
                canaryExitCode = 1
                canaryOutput = "boom"
                resetFails = true
            }
            val engine = engine(gateway)
            val freshness = engine.ensureFresh(UpdateChannel.STABLE, force = true)
            assertEquals(EngineFreshnessStatus.FAILED, freshness.status)
            assertEquals(UPDATED_VERSION, engine.version())
            assertEquals(UPDATED_VERSION, engine.pendingEngineVersion())
            assertEquals(UPDATED_VERSION, engine.rolledBackEngineVersion())
        }

    @Test
    fun canaryPolicyAcceptsNightlySuffixAndRejectsCrashOutput() {
        assertTrue(
            EngineCanaryPolicy.isHealthy(0, "2999.01.01.123456", UPDATED_VERSION),
        )
        assertTrue(EngineCanaryPolicy.isHealthy(0, UPDATED_VERSION, UPDATED_VERSION))
        assertEquals(
            false,
            EngineCanaryPolicy.isHealthy(1, UPDATED_VERSION, UPDATED_VERSION),
        )
        assertEquals(false, EngineCanaryPolicy.isHealthy(0, "", UPDATED_VERSION))
        assertEquals(
            false,
            EngineCanaryPolicy.isHealthy(0, "2025.11.12", UPDATED_VERSION),
        )
    }

    private companion object {
        const val UPDATED_VERSION = "2999.01.01"
    }
}
