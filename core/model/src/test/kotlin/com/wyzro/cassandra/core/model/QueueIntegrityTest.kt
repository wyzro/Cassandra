package com.wyzro.cassandra.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueIntegrityTest {
    private fun row(
        id: String,
        status: String = "QUEUED",
        phase: String = "QUEUED",
        processId: String = "",
        scheduledAtMillis: Long = 0,
        sortOrder: Long = 1_000,
        createdAtMillis: Long = 1,
        extractor: String = "",
        mediaId: String = "",
        specHash: String = "",
        incognito: Boolean = false,
        activeKey: String? = null,
        progressPercent: Float = 0f,
        downloadedBytes: Long = 0,
        totalBytes: Long = 0,
        speedBytesPerSecond: Long = 0,
        etaSeconds: Long = 0,
        attemptCount: Int = 0,
    ): QueueRowSnapshot = QueueRowSnapshot(
        id = id,
        status = status,
        phase = phase,
        processId = processId,
        scheduledAtMillis = scheduledAtMillis,
        sortOrder = sortOrder,
        createdAtMillis = createdAtMillis,
        extractor = extractor,
        mediaId = mediaId,
        specHash = specHash,
        incognito = incognito,
        activeKey = activeKey,
        progressPercent = progressPercent,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        speedBytesPerSecond = speedBytesPerSecond,
        etaSeconds = etaSeconds,
        attemptCount = attemptCount,
    )

    @Test
    fun healthyQueueNeedsNoRepair() {
        val rows = listOf(
            row("a", sortOrder = 1_000),
            row(
                "b",
                status = "SCHEDULED",
                scheduledAtMillis = 10_000,
                sortOrder = 2_000,
            ),
            row(
                "c",
                status = "RUNNING",
                phase = "DOWNLOADING",
                processId = "c-1",
                sortOrder = 3_000,
                speedBytesPerSecond = 100,
            ),
            row("d", status = "COMPLETED", phase = "COMPLETED", sortOrder = 4_000),
        )
        assertTrue(
            QueueIntegrity.plan(rows, liveTaskIds = setOf("c"), nowMillis = 5_000)
                .isEmpty(),
        )
    }

    @Test
    fun ownerlessActiveAndUnknownStatusesBecomeInterrupted() {
        val repairs = QueueIntegrity.plan(
            listOf(
                row("run", status = "RUNNING", phase = "DOWNLOADING", processId = "p"),
                row("cancel", status = "CANCELING", phase = "DOWNLOADING"),
                row("odd", status = "SOMETHING_ELSE", phase = "DOWNLOADING"),
                row(
                    "live",
                    status = "RUNNING",
                    phase = "DOWNLOADING",
                    processId = "live-p",
                    sortOrder = 2_000,
                ),
            ),
            liveTaskIds = setOf("live"),
            nowMillis = 5_000,
        )
        assertEquals(setOf("run", "cancel", "odd"), repairs.map { it.id }.toSet())
        repairs.forEach { repair ->
            assertEquals("INTERRUPTED", repair.status)
            assertEquals("QUEUED", repair.phase)
            assertEquals("", repair.processId)
        }
    }

    @Test
    fun duplicateActiveCopiesCancelDownToEarliestOrLive() {
        fun duplicate(id: String, created: Long, status: String = "QUEUED") = row(
            id,
            status = status,
            phase = if (status == "RUNNING") "DOWNLOADING" else "QUEUED",
            processId = if (status == "RUNNING") "$id-p" else "",
            createdAtMillis = created,
            extractor = "youtube",
            mediaId = "m1",
            specHash = "hash",
            activeKey = if (id == "first") "youtube|m1|hash" else null,
        )
        val repairs = QueueIntegrity.plan(
            listOf(duplicate("second", 2), duplicate("first", 1)),
            liveTaskIds = emptySet(),
            nowMillis = 5_000,
        )
        assertEquals(listOf("second"), repairs.map { it.id })
        assertEquals("CANCELED", repairs.single().status)

        // A live later copy is the keeper; the queued earlier copy goes.
        val liveRepairs = QueueIntegrity.plan(
            listOf(
                duplicate("first", 1),
                duplicate("second", 2, status = "RUNNING"),
            ),
            liveTaskIds = setOf("second"),
            nowMillis = 5_000,
        )
        assertEquals(listOf("first"), liveRepairs.map { it.id })
        assertEquals("CANCELED", liveRepairs.single().status)

        // Incognito and unidentified rows are never duplicates.
        val untouched = QueueIntegrity.plan(
            listOf(
                row("x", sortOrder = 1_000),
                row("y", sortOrder = 2_000),
                row(
                    "z",
                    sortOrder = 3_000,
                    extractor = "youtube",
                    mediaId = "m1",
                    specHash = "hash",
                    incognito = true,
                ),
            ),
            liveTaskIds = emptySet(),
            nowMillis = 5_000,
        )
        assertTrue(untouched.isEmpty())
    }

    @Test
    fun scheduleAndStaleProgressAreNormalized() {
        val repairs = QueueIntegrity.plan(
            listOf(
                row("due", status = "SCHEDULED", scheduledAtMillis = 4_000),
                row(
                    "future",
                    status = "QUEUED",
                    scheduledAtMillis = 9_000,
                    sortOrder = 2_000,
                ),
                row(
                    "stale",
                    status = "PAUSED",
                    phase = "COMPLETED",
                    processId = "old",
                    sortOrder = 3_000,
                    progressPercent = 140f,
                    downloadedBytes = -5,
                    speedBytesPerSecond = 999,
                    etaSeconds = 30,
                    attemptCount = -1,
                ),
            ),
            liveTaskIds = emptySet(),
            nowMillis = 5_000,
        ).associateBy { it.id }
        assertEquals("QUEUED", repairs.getValue("due").status)
        assertEquals(0, repairs.getValue("due").scheduledAtMillis)
        assertEquals("SCHEDULED", repairs.getValue("future").status)
        assertEquals(9_000, repairs.getValue("future").scheduledAtMillis)
        val stale = repairs.getValue("stale")
        assertEquals("PAUSED", stale.status)
        assertEquals("QUEUED", stale.phase)
        assertEquals("", stale.processId)
        assertEquals(100f, stale.progressPercent)
        assertEquals(0, stale.downloadedBytes)
        assertEquals(0, stale.speedBytesPerSecond)
        assertEquals(0, stale.etaSeconds)
        assertEquals(0, stale.attemptCount)
    }

    @Test
    fun collidingSortOrdersRenumberPreservingSequence() {
        val repairs = QueueIntegrity.plan(
            listOf(
                row("b", sortOrder = 1_000, createdAtMillis = 2),
                row("a", sortOrder = 1_000, createdAtMillis = 1),
                row("c", status = "PAUSED", sortOrder = 1_000, createdAtMillis = 3),
            ),
            liveTaskIds = emptySet(),
            nowMillis = 5_000,
        ).associateBy { it.id }
        // The first row already holds its renumbered order, so it
        // needs no repair row at all.
        assertEquals(1_000, repairs["a"]?.sortOrder ?: 1_000)
        assertEquals(2_000, repairs.getValue("b").sortOrder)
        assertEquals(3_000, repairs.getValue("c").sortOrder)
    }

    @Test
    fun finishedHistoryOnlyLosesStaleActiveIdentity() {
        val repairs = QueueIntegrity.plan(
            listOf(
                row(
                    "done",
                    status = "COMPLETED",
                    phase = "COMPLETED",
                    extractor = "youtube",
                    mediaId = "m1",
                    specHash = "hash",
                    activeKey = "youtube|m1|hash",
                    progressPercent = 100f,
                ),
                row(
                    "clean",
                    status = "FAILED",
                    phase = "FAILED",
                    sortOrder = 2_000,
                ),
            ),
            liveTaskIds = emptySet(),
            nowMillis = 5_000,
        )
        assertEquals(listOf("done"), repairs.map { it.id })
        assertEquals("COMPLETED", repairs.single().status)
    }

    @Test
    fun farFutureScheduleClampsAndUnknownDuplicatesCancelFirst() {
        val now = 5_000L
        val repairs = QueueIntegrity.plan(
            listOf(
                row(
                    "keeper",
                    status = "SOMETHING_ELSE",
                    extractor = "yt",
                    mediaId = "1",
                    specHash = "hash",
                    createdAtMillis = 1,
                    sortOrder = 1_000,
                ),
                row(
                    "loser",
                    status = "ALSO_UNKNOWN",
                    extractor = "yt",
                    mediaId = "1",
                    specHash = "hash",
                    createdAtMillis = 2,
                    sortOrder = 2_000,
                ),
                row(
                    "far",
                    status = "QUEUED",
                    scheduledAtMillis = Long.MAX_VALUE,
                    sortOrder = 3_000,
                ),
            ),
            liveTaskIds = emptySet(),
            nowMillis = now,
        )
        // Duplicate loser is canceled before the keeper settles, so
        // the unique active identity cannot collide mid-repair.
        assertEquals("loser", repairs.first().id)
        assertEquals("CANCELED", repairs.first().status)
        val far = repairs.first { it.id == "far" }
        assertEquals("SCHEDULED", far.status)
        assertEquals(
            now + QueueIntegrity.MAX_SCHEDULE_HORIZON_MILLIS,
            far.scheduledAtMillis,
        )
    }

}
