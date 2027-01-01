package com.wyzro.cassandra.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SliderDraftTest {
    @Test
    fun dragCommitsOnceOnFinish() {
        val draft = SliderDraft<Int>()
        val commits = mutableListOf<Int>()
        draft.moveTo(10)
        draft.moveTo(14)
        draft.moveTo(20)
        // Moving alone is not a physical drag; the interaction
        // source owns that flag.
        assertFalse(draft.dragging)
        assertEquals(emptyList<Int>(), commits)
        draft.finish(stored = 16) { commits += it }
        assertEquals(listOf(20), commits)
        // A settle pass after the finish must not write again.
        draft.finish(stored = 16) { commits += it }
        assertEquals(listOf(20), commits)
    }

    @Test
    fun finishAtStoredValueWritesNothing() {
        val draft = SliderDraft<Int>()
        val commits = mutableListOf<Int>()
        draft.moveTo(20)
        draft.moveTo(16)
        draft.finish(stored = 16) { commits += it }
        assertEquals(emptyList<Int>(), commits)
        assertNull(draft.committed)
    }

    @Test
    fun movingAfterCommitClearsTheCommittedMarker() {
        val draft = SliderDraft<Int>()
        val commits = mutableListOf<Int>()
        draft.moveTo(20)
        draft.finish(stored = 16) { commits += it }
        draft.moveTo(24)
        assertNull(draft.committed)
        draft.finish(stored = 20) { commits += it }
        assertEquals(listOf(20, 24), commits)
    }
}
