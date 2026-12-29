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
}
