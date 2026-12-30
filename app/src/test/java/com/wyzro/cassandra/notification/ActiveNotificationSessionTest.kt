package com.wyzro.cassandra.notification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveNotificationSessionTest {
    @Test
    fun showAfterCloseIsDroppedUntilNextBegin() {
        val session = ActiveNotificationSession()
        var shows = 0
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        session.close {}
        // A show built from state read before the queue drained must
        // not resurrect the canceled notification.
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)

        session.begin()
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(2, shows)
    }

    @Test
    fun staleGenerationIsDroppedAfterReopen() {
        val session = ActiveNotificationSession()
        val stale = session.currentGeneration()
        session.close {}
        session.begin()
        var shows = 0
        // Captured before the close, delivered after the next owner
        // reopened: still dropped.
        session.runIfCurrent(stale) { shows += 1 }
        assertEquals(0, shows)
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)
    }

    @Test
    fun closeWaitsForShowInFlightThenWins() {
        val session = ActiveNotificationSession()
        val generation = session.currentGeneration()
        val showStarted = CountDownLatch(1)
        val releaseShow = CountDownLatch(1)
        val events = mutableListOf<String>()
        val showThread = thread {
            session.runIfCurrent(generation) {
                showStarted.countDown()
                releaseShow.await(5, TimeUnit.SECONDS)
                synchronized(events) { events += "show" }
            }
        }
        assertTrue(showStarted.await(5, TimeUnit.SECONDS))
        val closeDone = AtomicBoolean(false)
        val closeThread = thread {
            session.close {
                synchronized(events) { events += "close" }
            }
            closeDone.set(true)
        }
        // Close cannot overtake the in-flight show.
        Thread.sleep(100)
        assertFalse(closeDone.get())
        releaseShow.countDown()
        showThread.join(5_000)
        closeThread.join(5_000)
        assertEquals(listOf("show", "close"), synchronized(events) { events.toList() })

        var shownAfterClose = false
        session.runIfCurrent(generation) { shownAfterClose = true }
        assertFalse(shownAfterClose)
    }

    @Test
    fun showCapturedBeforeBeginWithoutCloseIsAccepted() {
        val session = ActiveNotificationSession()
        session.close {}
        session.begin()
        // State read after the last close but before the next begin
        // (a start command reopening the session) is still the
        // newest state; dropping it would leave the foreground
        // notification stale until the next emission.
        val captured = session.currentGeneration()
        session.begin()
        var shows = 0
        session.runIfCurrent(captured) { shows += 1 }
        assertEquals(1, shows)
    }

    @Test
    fun endActiveKeepsNotificationWhileForegroundServiceActive() {
        val session = ActiveNotificationSession()
        session.setForegroundServiceActive(true)
        var cancels = 0
        // Owner release must not cancel the foreground service
        // notification it shares an ID with, and updates keep
        // posting while the service may still relaunch the owner.
        session.endActive { cancels += 1 }
        assertEquals(0, cancels)
        var shows = 0
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)

        // The service stopping cancels explicitly.
        session.close { cancels += 1 }
        assertEquals(1, cancels)
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)
    }

    @Test
    fun endActiveCancelsForWorkerOnlyOwner() {
        val session = ActiveNotificationSession()
        val captured = session.currentGeneration()
        var cancels = 0
        session.endActive { cancels += 1 }
        assertEquals(1, cancels)
        var shows = 0
        session.runIfCurrent(captured) { shows += 1 }
        assertEquals(0, shows)

        // A foreground service created after that cancel reopens the
        // session for its own updates.
        session.setForegroundServiceActive(true)
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)
        session.runIfCurrent(captured) { shows += 1 }
        assertEquals(1, shows)
    }

    @Test
    fun foregroundServiceStopClosesOnlyWithoutOwner() {
        val session = ActiveNotificationSession()
        var cancels = 0
        session.setForegroundServiceActive(true)
        session.begin()
        // A worker owner outlives the service: updates keep posting.
        session.setForegroundServiceActive(
            false,
            onClose = { cancels += 1 },
        )
        assertEquals(0, cancels)
        var shows = 0
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)

        // Owner released while the service was alive, then the
        // service stops: the session closes and cancels.
        session.setForegroundServiceActive(true)
        session.endActive { cancels += 1 }
        assertEquals(0, cancels)
        session.setForegroundServiceActive(
            false,
            onClose = { cancels += 1 },
        )
        assertEquals(1, cancels)
        session.runIfCurrent(session.currentGeneration()) { shows += 1 }
        assertEquals(1, shows)
    }
}
