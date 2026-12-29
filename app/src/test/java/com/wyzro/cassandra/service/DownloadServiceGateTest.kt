package com.wyzro.cassandra.service

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadServiceGateTest {
    @Test
    fun startDuringRunRelaunchesOwnerInsteadOfStopping() {
        val gate = DownloadServiceGate()
        assertTrue(gate.onStartCommand(1) {})
        assertFalse(gate.onStartCommand(2) {})

        val stopId = AtomicInteger(-1)
        assertTrue(gate.onOwnerFinished { stopId.set(it) })
        assertEquals(-1, stopId.get())

        assertFalse(gate.onOwnerFinished { stopId.set(it) })
        assertEquals(2, stopId.get())
    }

    @Test
    fun timeoutClearsRestartRequestedBeforeIt() {
        val gate = DownloadServiceGate()
        assertTrue(gate.onStartCommand(1) {})
        assertFalse(gate.onStartCommand(2) {})
        gate.onTimeout(2)

        val stopId = AtomicInteger(-1)
        assertFalse(gate.onOwnerFinished { stopId.set(it) })
        assertEquals(2, stopId.get())
    }

    @Test
    fun startAfterTimeoutStillRelaunchesOwner() {
        val gate = DownloadServiceGate()
        assertTrue(gate.onStartCommand(1) {})
        gate.onTimeout(1)
        assertFalse(gate.onStartCommand(2) {})

        val stopId = AtomicInteger(-1)
        assertTrue(gate.onOwnerFinished { stopId.set(it) })
        assertEquals(-1, stopId.get())
    }

    @Test
    fun stopIfOwnerIdleOnlyStopsWithoutOwner() {
        val gate = DownloadServiceGate()
        gate.onTimeout(5)
        val stopId = AtomicInteger(-1)
        assertTrue(gate.stopIfOwnerIdle { stopId.set(it) })
        assertEquals(5, stopId.get())

        assertTrue(gate.onStartCommand(6) {})
        assertFalse(gate.stopIfOwnerIdle { stopId.set(it) })
        assertEquals(5, stopId.get())
    }

    @Test
    fun startPromotesOnlyAfterFinisherStopsWithOlderId() {
        val gate = DownloadServiceGate()
        assertTrue(gate.onStartCommand(1) {})

        val stopEntered = CountDownLatch(1)
        val releaseStop = CountDownLatch(1)
        val stopId = AtomicInteger(-1)
        val finisher = thread {
            gate.onOwnerFinished { id ->
                stopId.set(id)
                stopEntered.countDown()
                releaseStop.await(5, TimeUnit.SECONDS)
            }
        }
        assertTrue(stopEntered.await(5, TimeUnit.SECONDS))

        val promoted = AtomicBoolean(false)
        val shouldLaunch = AtomicBoolean(false)
        val starter = thread {
            shouldLaunch.set(
                gate.onStartCommand(2) {
                    promoted.set(true)
                },
            )
        }
        // The finisher still holds the gate, so the new start cannot
        // promote yet and cannot be stripped by the pending stop.
        Thread.sleep(100)
        assertFalse(promoted.get())

        releaseStop.countDown()
        finisher.join(5_000)
        starter.join(5_000)
        assertFalse(finisher.isAlive)
        assertFalse(starter.isAlive)
        assertEquals(1, stopId.get())
        assertTrue(promoted.get())
        assertTrue(shouldLaunch.get())
    }

    @Test
    fun finisherWaitsForPromotionAndThenRelaunches() {
        val gate = DownloadServiceGate()
        assertTrue(gate.onStartCommand(1) {})

        val promoteEntered = CountDownLatch(1)
        val releasePromote = CountDownLatch(1)
        val starter = thread {
            gate.onStartCommand(2) {
                promoteEntered.countDown()
                releasePromote.await(5, TimeUnit.SECONDS)
            }
        }
        assertTrue(promoteEntered.await(5, TimeUnit.SECONDS))

        val stopped = AtomicBoolean(false)
        val relaunched = AtomicBoolean(false)
        val finisher = thread {
            relaunched.set(
                gate.onOwnerFinished {
                    stopped.set(true)
                },
            )
        }
        Thread.sleep(100)
        assertFalse(stopped.get())

        releasePromote.countDown()
        starter.join(5_000)
        finisher.join(5_000)
        assertFalse(starter.isAlive)
        assertFalse(finisher.isAlive)
        assertFalse(stopped.get())
        assertTrue(relaunched.get())
    }
}
