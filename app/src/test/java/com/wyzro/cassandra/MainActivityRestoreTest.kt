package com.wyzro.cassandra

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainActivityRestoreTest {
    @Test
    fun handledTaskIntentDoesNotReplayOnRecreation() {
        assertNull(restoredTaskToConsume("task-1", handledTaskId = "task-1"))
    }

    @Test
    fun newTaskIntentDeliveredWhileDeadIsConsumed() {
        assertEquals(
            "task-2",
            restoredTaskToConsume("task-2", handledTaskId = "task-1"),
        )
        assertEquals(
            "task-1",
            restoredTaskToConsume("task-1", handledTaskId = null),
        )
    }

    @Test
    fun unrelatedIntentLeavesPendingTaskAlone() {
        assertNull(restoredTaskToConsume(null, handledTaskId = "task-1"))
        assertNull(restoredTaskToConsume(null, handledTaskId = null))
    }

    @Test
    fun handledShareDoesNotReplayOnRecreation() {
        val shared = "https://example.com/video"
        assertNull(
            restoredSharedTextToConsume(
                shared,
                handledHash = shared.hashCode(),
                handledLength = shared.length,
            ),
        )
    }

    @Test
    fun newShareDeliveredWhileDeadIsConsumed() {
        val handled = "https://example.com/old"
        val incoming = "https://example.com/new"
        assertEquals(
            incoming,
            restoredSharedTextToConsume(
                incoming,
                handledHash = handled.hashCode(),
                handledLength = handled.length,
            ),
        )
        assertEquals(
            incoming,
            restoredSharedTextToConsume(
                incoming,
                handledHash = null,
                handledLength = null,
            ),
        )
    }

    @Test
    fun unrelatedIntentLeavesPendingShareAlone() {
        assertNull(
            restoredSharedTextToConsume(
                null,
                handledHash = "x".hashCode(),
                handledLength = 1,
            ),
        )
    }
}
