package com.wyzro.cassandra.core.model

/** The queue-row fields integrity repair is allowed to judge. */
data class QueueRowSnapshot(
    val id: String,
    val status: String,
    val phase: String,
    val processId: String = "",
    val scheduledAtMillis: Long = 0,
    val sortOrder: Long = 0,
    val createdAtMillis: Long = 0,
    val extractor: String = "",
    val mediaId: String = "",
    val specHash: String = "",
    val incognito: Boolean = false,
    val activeKey: String? = null,
    val progressPercent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val attemptCount: Int = 0,
)

/** Replacement values for one repaired row; identity fields never change. */
data class QueueRepair(
    val id: String,
    val status: String,
    val phase: String,
    val processId: String,
    val scheduledAtMillis: Long,
    val sortOrder: Long,
    val progressPercent: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSecond: Long,
    val etaSeconds: Long,
    val attemptCount: Int,
)

/**
 * Safe queue repair planning. Every rule settles a row into a state
 * the user can still act on: nothing is deleted, finished history is
 * left alone, and a task a live job owns is never touched. Rows that
 * need no change produce no repair, so running this on a healthy
 * queue is a no-op.
 */
object QueueIntegrity {
    /** Schedules further out than this are treated as corrupt. */
    const val MAX_SCHEDULE_HORIZON_MILLIS: Long = 366L * 24 * 60 * 60 * 1000

    fun plan(
        rows: List<QueueRowSnapshot>,
        liveTaskIds: Set<String>,
        nowMillis: Long,
    ): List<QueueRepair> {
        val canceledDuplicates = duplicateLosers(rows, liveTaskIds)
        val renumbered = renumberedSortOrders(rows, canceledDuplicates)
        // Cancel duplicate losers first: settling another copy into
        // an active status before the loser is canceled would trip
        // the unique active-identity index mid-repair.
        return rows.mapNotNull { row ->
            repairFor(row, liveTaskIds, nowMillis, canceledDuplicates, renumbered)
        }.sortedByDescending { it.id in canceledDuplicates }
    }

    private fun repairFor(
        row: QueueRowSnapshot,
        liveTaskIds: Set<String>,
        nowMillis: Long,
        canceledDuplicates: Set<String>,
        renumbered: Map<String, Long>,
    ): QueueRepair? {
        if (row.id in liveTaskIds) return null
        val status = TaskStatuses.parse(row.status)
        if (status != null && status in TaskStatuses.terminal) {
            // History is never rewritten; only a stale active identity
            // is cleared so it cannot block a fresh download.
            return if (row.activeKey != null) row.toRepair() else null
        }
        var nextStatus = status ?: TaskStatus.INTERRUPTED
        // Clamp corrupt schedules into a sane window: a far-future
        // value would park the task effectively forever, and a
        // negative one is meaningless.
        var scheduledAt = row.scheduledAtMillis.coerceIn(
            0,
            nowMillis + MAX_SCHEDULE_HORIZON_MILLIS,
        )
        when {
            row.id in canceledDuplicates -> nextStatus = TaskStatus.CANCELED
            nextStatus == TaskStatus.RUNNING ||
                nextStatus == TaskStatus.PROBING ||
                nextStatus == TaskStatus.CANCELING ->
                // No live job owns it: the process that did is gone.
                nextStatus = TaskStatus.INTERRUPTED
            nextStatus == TaskStatus.SCHEDULED && scheduledAt <= nowMillis -> {
                nextStatus = TaskStatus.QUEUED
                scheduledAt = 0
            }
            nextStatus == TaskStatus.QUEUED && scheduledAt > nowMillis ->
                // Queued rows ignore their schedule when the queue
                // drains; restore the schedule the user picked.
                nextStatus = TaskStatus.SCHEDULED
        }
        val repair = QueueRepair(
            id = row.id,
            status = nextStatus.name,
            phase = normalizedPhase(row.phase, nextStatus),
            processId = "",
            scheduledAtMillis = scheduledAt,
            sortOrder = renumbered[row.id] ?: row.sortOrder,
            progressPercent = row.progressPercent
                .takeIf { it.isFinite() }
                ?.coerceIn(0f, 100f)
                ?: 0f,
            downloadedBytes = row.downloadedBytes.coerceAtLeast(0),
            totalBytes = row.totalBytes.coerceAtLeast(0),
            speedBytesPerSecond = 0,
            etaSeconds = 0,
            attemptCount = row.attemptCount.coerceIn(0, 1_000),
        )
        val identityStale = row.activeKey != expectedActiveKey(row, nextStatus)
        return if (identityStale || repair != row.toRepair()) repair else null
    }

    private fun QueueRowSnapshot.toRepair(): QueueRepair = QueueRepair(
        id = id,
        status = status,
        phase = phase,
        processId = processId,
        scheduledAtMillis = scheduledAtMillis,
        sortOrder = sortOrder,
        progressPercent = progressPercent,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        speedBytesPerSecond = speedBytesPerSecond,
        etaSeconds = etaSeconds,
        attemptCount = attemptCount,
    )

    private fun normalizedPhase(phase: String, status: TaskStatus): String {
        val parsed = DownloadPhase.entries.firstOrNull { it.name == phase }
        return when (status) {
            TaskStatus.QUEUED, TaskStatus.SCHEDULED, TaskStatus.CANCELED,
            TaskStatus.INTERRUPTED,
            -> DownloadPhase.QUEUED.name
            else -> if (
                parsed == null ||
                parsed == DownloadPhase.COMPLETED ||
                parsed == DownloadPhase.FAILED
            ) {
                DownloadPhase.QUEUED.name
            } else {
                phase
            }
        }
    }

    private fun expectedActiveKey(
        row: QueueRowSnapshot,
        status: TaskStatus,
    ): String? {
        if (status in TaskStatuses.terminal || row.incognito) return null
        if (row.extractor.isBlank() || row.mediaId.isBlank() ||
            row.specHash.isBlank()
        ) {
            return null
        }
        return "${row.extractor}|${row.mediaId}|${row.specHash}"
    }

    /**
     * Later copies of one active download, canceled so exactly one
     * copy can run. The keeper is a live copy when one exists,
     * otherwise the earliest queued copy. Incognito rows and rows
     * without a media identity are never treated as duplicates.
     */
    private fun duplicateLosers(
        rows: List<QueueRowSnapshot>,
        liveTaskIds: Set<String>,
    ): Set<String> {
        val groups = rows
            .filter { row ->
                // Unknown statuses settle to INTERRUPTED (active), so
                // they must dedupe too or the second copy trips the
                // unique active-identity index when it settles.
                val status = TaskStatuses.parse(row.status)
                (status == null || status !in TaskStatuses.terminal) &&
                    !row.incognito && row.extractor.isNotBlank() &&
                    row.mediaId.isNotBlank() && row.specHash.isNotBlank()
            }
            .groupBy { "${it.extractor}|${it.mediaId}|${it.specHash}" }
        val losers = mutableSetOf<String>()
        for (group in groups.values) {
            if (group.size < 2) continue
            val keeper = group.firstOrNull { it.id in liveTaskIds }
                ?: group.minWith(
                    compareBy<QueueRowSnapshot> { it.createdAtMillis }
                        .thenBy { it.id },
                )
            group.forEach { row ->
                if (row.id != keeper.id && row.id !in liveTaskIds) {
                    losers += row.id
                }
            }
        }
        return losers
    }

    /**
     * Fresh spaced sort orders when queue rows collide on one order,
     * preserving the visible sequence. A collision-free queue keeps
     * its orders untouched.
     */
    private fun renumberedSortOrders(
        rows: List<QueueRowSnapshot>,
        canceledDuplicates: Set<String>,
    ): Map<String, Long> {
        val queued = rows.filter { row ->
            row.id !in canceledDuplicates &&
                TaskStatuses.parse(row.status) in setOf(
                    TaskStatus.QUEUED,
                    TaskStatus.SCHEDULED,
                    TaskStatus.PAUSED,
                )
        }
        if (queued.map { it.sortOrder }.distinct().size == queued.size) {
            return emptyMap()
        }
        return queued
            .sortedWith(
                compareBy<QueueRowSnapshot> { it.sortOrder }
                    .thenBy { it.createdAtMillis }
                    .thenBy { it.id },
            )
            .mapIndexed { index, row -> row.id to (index + 1) * 1_000L }
            .toMap()
    }
}
