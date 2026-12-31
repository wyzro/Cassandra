package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.EngineTimeoutException
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.fakes.FakeBlockingEngineGateway
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

/**
 * The library surface blocks real threads, so these tests drive it with
 * latches in real time; virtual time cannot release a blocked thread.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YtDlpEngineConcurrencyTest {
    private fun engine(gateway: FakeBlockingEngineGateway) =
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
        val gateway = FakeBlockingEngineGateway().apply {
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
        val gateway = FakeBlockingEngineGateway().apply {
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
        val gateway = FakeBlockingEngineGateway().apply {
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
        withTimeout(2_000) { engine.state.first { it == EngineState.READY } }
        assertTrue(gateway.updateFinished.get())
        withTimeout(2_000) { download(engine, "proc-3b") }
    }

    @Test
    fun updateCallerCancellationDoesNotReleaseGate(): Unit = runBlocking {
        val gateway = FakeBlockingEngineGateway().apply {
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
        val gateway = FakeBlockingEngineGateway().apply { blockExecute = true }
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
        val gateway = FakeBlockingEngineGateway().apply { blockExecute = true }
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
        val gateway = FakeBlockingEngineGateway().apply {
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

    @Test
    fun probeDeadlineDestroysProcessAndReportsTimeout(): Unit = runBlocking {
        val gateway = FakeBlockingEngineGateway().apply { blockProbe = true }
        val engine = engine(gateway)
        // Supervisor so the expected timeout surfaces at await instead
        // of canceling the test scope.
        val probe = async(Dispatchers.Default + SupervisorJob()) {
            engine.probe(
                url = "https://example.test/watch?v=1",
                flatPlaylist = false,
                options = DownloadOptions(),
                processId = "probe-timeout",
                timeoutMillis = 500,
            )
        }
        // The process really started, so the deadline (not a startup
        // race) is what destroys it.
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))
        try {
            withTimeout(5_000) { probe.await() }
            fail("probe past its deadline must time out")
        } catch (expected: EngineTimeoutException) {
            // The deadline destroyed the process instead of leaving the
            // analyzing slot held by a trickling host.
            assertTrue("probe-timeout" in gateway.destroyedSnapshot())
            assertEquals(500L, expected.deadlineMillis)
        }
    }

    @Test
    fun probeUserCancelStaysCancellationNotTimeout(): Unit = runBlocking {
        val gateway = FakeBlockingEngineGateway().apply { blockProbe = true }
        val engine = engine(gateway)
        val probe = async(Dispatchers.Default) {
            engine.probe(
                url = "https://example.test/watch?v=1",
                flatPlaylist = false,
                options = DownloadOptions(),
                processId = "probe-cancel",
                timeoutMillis = 60_000,
            )
        }
        assertTrue(gateway.executeStarted.await(2, TimeUnit.SECONDS))
        probe.cancel()
        try {
            withTimeout(5_000) { probe.await() }
            fail("canceled probe must not complete")
        } catch (expected: CancellationException) {
            // The outer withTimeout must not be what ended the probe;
            // that would false-pass if cancel never unblocked it.
            assertFalse(
                expected is kotlinx.coroutines.TimeoutCancellationException,
            )
            assertTrue("probe-cancel" in gateway.destroyedSnapshot())
        }
    }

    @Test
    fun timedExclusiveAcquireTimesOutWithoutLeaking() = runTest {
        val gate = EngineGate()
        val shared = gate.acquireShared()
        // Times out while a reader holds the gate; the waiter is
        // removed, so releasing the reader does not grant a ghost.
        assertEquals(null, gate.acquireExclusiveOrNull(1_000))
        shared.release()
        val exclusive = gate.acquireExclusiveOrNull(1_000)
        assertTrue(exclusive != null)
        exclusive!!.release()
        // Gate is fully free afterwards.
        gate.acquireShared().release()
    }
}
