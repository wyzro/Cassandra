package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.CommandContext
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.engine.EngineGate
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.engine.EngineGateway
import com.wyzro.cassandra.core.engine.GatewayResponse
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.UpdateChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class EngineGateTest {

    @Test
    fun exclusiveWaitsForSharedAndSharedWaitsForExclusive() = runTest {
        val gate = EngineGate()
        val shared = gate.acquireShared()
        val exclusive = async { gate.acquireExclusive() }
        runCurrent()
        assertFalse(exclusive.isCompleted)
        shared.release()
        val exclusivePermit = exclusive.await()

        val lateShared = async { gate.acquireShared() }
        runCurrent()
        assertFalse(lateShared.isCompleted)
        exclusivePermit.release()
        lateShared.await().release()
    }

    @Test
    fun queuedExclusiveIsNotOvertakenByLaterShared() = runTest {
        val gate = EngineGate()
        val first = gate.acquireShared()
        val exclusive = async { gate.acquireExclusive() }
        runCurrent()
        val laterShared = async { gate.acquireShared() }
        runCurrent()
        // The later reader must queue behind the waiting writer even though
        // a shared permit is currently active.
        assertFalse(laterShared.isCompleted)
        first.release()
        val exclusivePermit = exclusive.await()
        runCurrent()
        assertFalse(laterShared.isCompleted)
        exclusivePermit.release()
        laterShared.await().release()
    }

    @Test
    fun concurrentSharedPermitsDoNotBlockEachOther() = runTest {
        val gate = EngineGate()
        val permits = (1..8).map { async { gate.acquireShared() } }
        advanceUntilIdle()
        assertTrue(permits.all { it.isCompleted })
        permits.map { it.await() }.forEach { it.release() }
        // Gate is fully free afterwards.
        gate.acquireExclusive().release()
    }

    @Test
    fun canceledWaiterDoesNotLeakPermit() = runTest {
        val gate = EngineGate()
        val exclusive = gate.acquireExclusive()
        val waiter = async { gate.acquireShared() }
        runCurrent()
        waiter.cancel()
        try {
            waiter.await()
            fail("canceled waiter must throw CancellationException")
        } catch (expected: CancellationException) {
            // expected
        }
        exclusive.release()
        gate.acquireExclusive().release()
        gate.acquireShared().release()
    }

    @Test
    fun doubleReleaseIsHarmless() = runTest {
        val gate = EngineGate()
        val permit = gate.acquireExclusive()
        permit.release()
        permit.release()
        gate.acquireExclusive().release()
    }
}

/** Blocking fake for the yt-dlp library surface. */
internal class FakeEngineGateway : EngineGateway {
    @Volatile var currentVersion: String = "2999.01.01"
    @Volatile var versionAfterUpdate: String = "2999.01.01"
    val executeStarted = CountDownLatch(1)
    @Volatile var executeRelease = CountDownLatch(1)
    val updateStarted = CountDownLatch(1)
    val updateRelease = CountDownLatch(1)
    @Volatile var blockExecute = false
    @Volatile var blockUpdate = false
    val destroyedProcessIds = mutableListOf<String>()
    private val destroyedLock = Any()
    val executeFinished = AtomicBoolean(false)
    val updateFinished = AtomicBoolean(false)
    @Volatile var executeFailure: Throwable? = null
    @Volatile var createPartialFile = false
    @Volatile var destroyUnblocks = true
    val executeCount = java.util.concurrent.atomic.AtomicInteger(0)
    /** Probe JSON returned for --dump-single-json; null keeps default. */
    @Volatile var probeJson: String? = null
    /** When set, probe executions throw instead of returning JSON. */
    @Volatile var probeFailure: Throwable? = null
    /** Finished media file to create in the output directory. */
    @Volatile var outputFileName: String? = null

    override fun initialize() = Unit
    override fun version(): String = currentVersion

    override fun update(channel: UpdateChannel) {
        updateStarted.countDown()
        if (blockUpdate) {
            updateRelease.await(10, TimeUnit.SECONDS)
        }
        currentVersion = versionAfterUpdate
        updateFinished.set(true)
    }

    override fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onProgress: (Float, Long, String) -> Unit,
    ): GatewayResponse {
        if ("--dump-single-json" in arguments) {
            probeFailure?.let { throw it }
            return GatewayResponse(
                exitCode = 0,
                output = probeJson
                    ?: "{\"id\":\"1\",\"title\":\"Video\"," +
                    "\"extractor\":\"Example\"}",
                elapsedMillis = 1,
            )
        }
        executeCount.incrementAndGet()
        if (createPartialFile) {
            val outputIndex = arguments.indexOf("--output")
            if (outputIndex >= 0 && outputIndex + 1 < arguments.size) {
                val parent = java.io.File(arguments[outputIndex + 1]).parentFile
                parent?.mkdirs()
                java.io.File(parent, "video.mp4.part").writeText("partial")
            }
        }
        executeStarted.countDown()
        if (blockExecute) {
            // Poll so destroyProcess can end the fake process like the real
            // library does.
            while (!executeRelease.await(10, TimeUnit.MILLISECONDS)) {
                if (destroyUnblocks) {
                    synchronized(destroyedLock) {
                        if (processId in destroyedProcessIds) {
                            throw EngineCanceledException()
                        }
                    }
                }
            }
        }
        executeFailure?.let { throw it }
        outputFileName?.let { name ->
            val outputIndex = arguments.indexOf("--output")
            if (outputIndex >= 0 && outputIndex + 1 < arguments.size) {
                val parent = java.io.File(arguments[outputIndex + 1]).parentFile
                parent?.mkdirs()
                java.io.File(parent, name).writeBytes(ByteArray(2048) { 1 })
            }
        }
        executeFinished.set(true)
        return GatewayResponse(exitCode = 0, output = "", elapsedMillis = 1)
    }

    override fun destroyProcess(processId: String): Boolean {
        synchronized(destroyedLock) { destroyedProcessIds += processId }
        return true
    }

    fun destroyedSnapshot(): List<String> = synchronized(destroyedLock) {
        destroyedProcessIds.toList()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YtDlpEngineConcurrencyTest {
    private fun engine(gateway: FakeEngineGateway) =
        YtDlpEngine(ProbeParser(Json { ignoreUnknownKeys = true }), gateway)

    private suspend fun download(engine: YtDlpEngine, processId: String) =
        engine.download(
            spec = DownloadSpec(url = "https://example.test/watch?v=1"),
            processId = processId,
            context = CommandContext(outputTemplate = "/tmp/out.%(ext)s"),
            onProgress = {},
            onLog = {},
        )

    @Test
    fun updateWaitsForRunningExecution(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply {
            blockExecute = true
            currentVersion = "2020.01.01"
        }
        val engine = engine(gateway)
        val download = async(Dispatchers.Default) { download(engine, "proc-1") }
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))

        val update = async(Dispatchers.Default) { engine.ensureFresh(UpdateChannel.STABLE, force = true) }
        delay(200)
        assertFalse("update must not start during execution", update.isCompleted)
        assertEquals(1L, gateway.updateStarted.count)

        gateway.executeRelease.countDown()
        withTimeout(2_000) { download.await() }
        val result = withTimeout(2_000) { update.await() }
        assertEquals(EngineFreshnessStatus.UPDATED, result.status)
    }

    @Test
    fun executionWaitsForRunningUpdate(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply {
            blockUpdate = true
            currentVersion = "2020.01.01"
        }
        val engine = engine(gateway)
        val update = async(Dispatchers.Default) { engine.ensureFresh(UpdateChannel.STABLE, force = true) }
        assertTrue(gateway.updateStarted.await(2, TimeUnit.SECONDS))

        val download = async(Dispatchers.Default) { download(engine, "proc-2") }
        delay(200)
        assertFalse("execution must not start during update", download.isCompleted)
        assertEquals(1L, gateway.executeStarted.count)

        gateway.updateRelease.countDown()
        withTimeout(2_000) { update.await() }
        withTimeout(2_000) { download.await() }
    }

    @Test
    fun updateTimeoutDoesNotReleaseGateWhileLibraryThreadRuns(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply {
            blockUpdate = true
            currentVersion = "2020.01.01"
        }
        val engine = engine(gateway)
        val update = async(Dispatchers.Default) {
            engine.ensureFresh(
                UpdateChannel.STABLE,
                force = true,
                timeoutMillis = 300,
                stuckGraceMillis = 100,
            )
        }
        assertTrue(gateway.updateStarted.await(2, TimeUnit.SECONDS))
        val queued = async(Dispatchers.Default) {
            runCatching { download(engine, "proc-queued") }
        }
        val result = withTimeout(5_000) { update.await() }
        assertEquals(EngineFreshnessStatus.FAILED, result.status)
        assertFalse(gateway.updateFinished.get())
        assertEquals(EngineState.UPDATE_STUCK, engine.state.value)

        // Executions fail fast with a clear error instead of queueing
        // behind a stuck update for the rest of the process lifetime.
        try {
            withTimeout(2_000) { download(engine, "proc-3") }
            fail("stuck update must fail executions fast")
        } catch (expected: EngineExecutionException) {
            assertTrue(expected.output.contains("stuck"))
        }
        assertEquals(1L, gateway.executeStarted.count)
        // The waiter queued before the update was declared stuck is
        // failed after the grace period instead of hanging forever.
        val queuedResult = withTimeout(5_000) { queued.await() }
        assertTrue(queuedResult.exceptionOrNull() is EngineExecutionException)

        gateway.updateRelease.countDown()
        withTimeout(2_000) {
            while (engine.state.value != EngineState.READY) delay(10)
        }
        assertTrue(gateway.updateFinished.get())
        withTimeout(2_000) { download(engine, "proc-3b") }
    }

    @Test
    fun updateCallerCancellationDoesNotReleaseGate(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply {
            blockUpdate = true
            currentVersion = "2020.01.01"
        }
        val engine = engine(gateway)
        val update = async(Dispatchers.Default) { engine.ensureFresh(UpdateChannel.STABLE, force = true) }
        assertTrue(gateway.updateStarted.await(2, TimeUnit.SECONDS))
        update.cancel()
        try {
            update.await()
            fail("canceled update caller must throw CancellationException")
        } catch (expected: CancellationException) {
            // expected
        }

        val download = async(Dispatchers.Default) { download(engine, "proc-4") }
        delay(250)
        assertFalse("gate must stay held after caller cancellation", download.isCompleted)

        gateway.updateRelease.countDown()
        withTimeout(2_000) { download.await() }
    }

    @Test
    fun executionCancellationDestroysProcessAndThrowsCancellation(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply { blockExecute = true }
        val engine = engine(gateway)
        val failure = AtomicReference<Throwable?>()
        val download = async(Dispatchers.Default) {
            try {
                download(engine, "proc-5")
            } catch (error: Throwable) {
                failure.set(error)
                throw error
            }
        }
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))
        download.cancel()
        try {
            withTimeout(2_000) { download.await() }
            fail("canceled execution must throw")
        } catch (expected: CancellationException) {
            // expected
        }
        assertTrue(gateway.destroyedSnapshot().contains("proc-5"))
        assertTrue(failure.get() is CancellationException)

        // Gate was released after the blocking call returned.
        gateway.blockExecute = false
        val update = async(Dispatchers.Default) {
            engine.ensureFresh(UpdateChannel.STABLE, force = true)
        }
        withTimeout(2_000) { update.await() }
    }

    @Test
    fun externalCancelSurfacesAsEngineCanceledNotCancellation(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply { blockExecute = true }
        val engine = engine(gateway)
        val download = async(Dispatchers.Default) {
            try {
                download(engine, "proc-6")
                null
            } catch (error: Throwable) {
                error
            }
        }
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))
        assertTrue(engine.cancel("proc-6"))
        val error = withTimeout(2_000) { download.await() }
        assertTrue(error is EngineCanceledException)
    }

    @Test
    fun updateQueuedBehindLongExecutionEventuallyRuns(): Unit = runBlocking {
        val gateway = FakeEngineGateway().apply {
            blockExecute = true
            currentVersion = "2020.01.01"
        }
        val engine = engine(gateway)
        val download = async(Dispatchers.Default) { download(engine, "proc-7") }
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))

        // Queueing behind a running execution is legitimate and must not
        // be failed by the update execution timeout.
        val update = async(Dispatchers.Default) {
            engine.ensureFresh(
                UpdateChannel.STABLE,
                force = true,
                timeoutMillis = 200,
            )
        }
        delay(400)
        assertFalse(update.isCompleted)
        assertEquals(1L, gateway.updateStarted.count)

        gateway.executeRelease.countDown()
        withTimeout(2_000) { download.await() }
        val result = withTimeout(5_000) { update.await() }
        assertEquals(EngineFreshnessStatus.UPDATED, result.status)
    }
}
