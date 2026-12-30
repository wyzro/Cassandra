package com.wyzro.cassandra.notification

import com.wyzro.cassandra.notification.ActiveNotificationThrottle.Offer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveNotificationThrottleTest {
    private fun throttle() = ActiveNotificationThrottle<String>(1_000)

    @Test
    fun firstAndStructuralChangesPostImmediately() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        // Pause action appearing is structural: no throttle delay.
        assertEquals(
            Offer.Post,
            throttle.offer("b", "task|paused", "task|paused|1%", 10),
        )
    }

    @Test
    fun identicalContentNeverReposts() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Suppress,
            throttle.offer("a", "task", "task|1%", 5_000),
        )
    }

    @Test
    fun progressChangesThrottleAndFlushTheNewest() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(800),
            throttle.offer("b", "task", "task|2% fast", 200),
        )
        // Newer progress replaces the pending update without
        // scheduling a second flush.
        assertEquals(
            Offer.Suppress,
            throttle.offer("c", "task", "task|3% slow", 400),
        )
        assertEquals("c", throttle.takePending(1_000))
        assertNull(throttle.takePending(1_000))
        // The flushed content is now the visible one.
        assertEquals(
            Offer.Suppress,
            throttle.offer("c", "task", "task|3% slow", 5_000),
        )
    }

    @Test
    fun progressAfterIntervalPostsImmediately() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(Offer.Post, throttle.offer("b", "task", "task|2%", 1_000))
    }

    @Test
    fun revertingToVisibleContentDropsPending() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(500),
            throttle.offer("b", "task", "task|2%", 500),
        )
        assertEquals(
            Offer.Suppress,
            throttle.offer("a", "task", "task|1%", 600),
        )
        assertNull(throttle.takePending(1_000))
    }

    @Test
    fun structuralPostReschedulesPendingFlush() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(500),
            throttle.offer("b", "task", "task|2%", 500),
        )
        assertEquals(
            Offer.Post,
            throttle.offer("c", "other", "other|1%", 600),
        )
        // The structural post supersedes the pending update.
        assertNull(throttle.takePending(650))
        // The flush queued for t=1000 must move to a full interval
        // after the structural post at t=600.
        assertEquals(
            Offer.Schedule(900),
            throttle.offer("d", "other", "other|2%", 700),
        )
        assertEquals("d", throttle.takePending(1_600))
    }

    @Test
    fun revertThenProgressReusesScheduledFlush() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(500),
            throttle.offer("b", "task", "task|2%", 500),
        )
        assertEquals(
            Offer.Suppress,
            throttle.offer("a", "task", "task|1%", 600),
        )
        // The flush queued for t=1000 is still live and takes the
        // newest pending update.
        assertEquals(
            Offer.Suppress,
            throttle.offer("c", "task", "task|3%", 700),
        )
        assertEquals("c", throttle.takePending(1_000))
    }

    @Test
    fun skippedFlushKeepsPendingForNextOffer() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(500),
            throttle.offer("b", "task", "task|2%", 500),
        )
        // Permission revoked at flush time: pending is not marked
        // visible, so the same content posts after re-grant.
        throttle.noteFlushSkipped()
        assertEquals(Offer.Post, throttle.offer("b", "task", "task|2%", 1_500))
    }

    @Test
    fun resetClearsPendingAndVisibleContent() {
        val throttle = throttle()
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 0))
        assertEquals(
            Offer.Schedule(500),
            throttle.offer("b", "task", "task|2%", 500),
        )
        throttle.reset()
        assertNull(throttle.takePending(1_000))
        assertEquals(Offer.Post, throttle.offer("a", "task", "task|1%", 600))
    }
}
