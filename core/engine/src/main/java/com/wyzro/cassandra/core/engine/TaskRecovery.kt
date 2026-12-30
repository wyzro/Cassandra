package com.wyzro.cassandra.core.engine

import android.database.sqlite.SQLiteConstraintException
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.QueueIntegrityCandidateRow
import com.wyzro.cassandra.core.model.QueueIntegrity
import com.wyzro.cassandra.core.model.QueueRowSnapshot
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.MediaTitles
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Gate every queue, control, and admission path waits on before work. */
internal interface RecoveryGate {
    suspend fun ensureRecovered()
}

/**
 * Startup recovery: interrupt tasks no live job owns, scrub finished
 * incognito rows, reconcile the legacy archive, and backfill completed
 * metadata. Runs once before the manager accepts work.
 */
internal class TaskRecovery(
    private val database: CassandraDatabase,
    private val registry: TaskRuntimeRegistry,
    private val stateStore: TaskStateStore,
    private val storagePublisher: StoragePublisher,
    private val localThumbnails: LocalThumbnailStore,
    private val backfillAttempts: MetadataBackfillAttemptStore,
) : RecoveryGate {
    private companion object {
        const val INTEGRITY_PAGE_SIZE = 500
        const val BACKFILL_PAGE_SIZE = 100
        const val BACKFILL_MAX_SCAN = 500
    }

    private val recoveryMutex = Mutex()
    private val backfillMutex = Mutex()
    private val recoveryDone = AtomicBoolean(false)

    /**
     * Recovery runs exactly once before the manager accepts work (enqueue,
     * queue ownership, and control operations all wait for it), and repeat
     * calls only interrupt tasks that no live job in this process owns, so
     * a live task's process id is never cleared by recovery.
     */
    override suspend fun ensureRecovered() {
        if (recoveryDone.get()) return
        recoveryMutex.withLock {
            if (recoveryDone.get()) return
            recoverInterruptedLocked()
            recoveryDone.set(true)
        }
    }

    suspend fun recoverInterrupted(): Int = recoveryMutex.withLock {
        val recovered = recoverInterruptedLocked()
        recoveryDone.set(true)
        recovered
    }

    private suspend fun recoverInterruptedLocked(): Int {
        val liveTaskIds = registry.jobs.filterValues { it.isActive }.keys.toList()
        val now = System.currentTimeMillis()
        val recovered = if (liveTaskIds.isEmpty()) {
            database.downloadTasks().markActiveInterrupted(now)
        } else {
            database.downloadTasks().markActiveInterruptedExcluding(now, liveTaskIds)
        }
        database.downloadTasks().clearFinishedIncognito()
        val repaired = repairQueueIntegrity(liveTaskIds.toSet(), now)
        reconcileLegacyArchive()
        return recovered + repaired
    }

    /**
     * Settles queue rows into states the user can act on: unknown or
     * ownerless active statuses become interrupted, duplicate active
     * copies are canceled down to one, due schedules release, stale
     * process and progress values clear, and orphan logs drop.
     * Finished history and live tasks are never touched.
     */
    private suspend fun repairQueueIntegrity(
        liveTaskIds: Set<String>,
        now: Long,
    ): Int {
        // Page through every candidate before planning: duplicate
        // and sort-order decisions need the whole queue, and a
        // single bounded page would leave later rows unrepaired
        // forever behind healthy rows that sort earlier.
        val rows = mutableListOf<QueueIntegrityCandidateRow>()
        while (true) {
            val page = database.downloadTasks().getQueueIntegrityCandidates(
                limit = INTEGRITY_PAGE_SIZE,
                offset = rows.size,
            )
            rows += page
            if (page.size < INTEGRITY_PAGE_SIZE) break
        }
        val snapshots = rows.map { row ->
            QueueRowSnapshot(
                id = row.id,
                status = row.status,
                phase = row.phase,
                processId = row.processId,
                scheduledAtMillis = row.scheduledAtMillis,
                sortOrder = row.sortOrder,
                createdAtMillis = row.createdAtMillis,
                extractor = row.extractor,
                mediaId = row.mediaId,
                specHash = row.specHash,
                incognito = row.incognito,
                activeKey = row.activeKey,
                progressPercent = row.progressPercent,
                downloadedBytes = row.downloadedBytes,
                totalBytes = row.totalBytes,
                speedBytesPerSecond = row.speedBytesPerSecond,
                etaSeconds = row.etaSeconds,
                attemptCount = row.attemptCount,
            )
        }
        val plannedFrom = rows.associateBy { it.id }
        var repaired = 0
        for (repair in QueueIntegrity.plan(snapshots, liveTaskIds, now)) {
            val source = plannedFrom.getValue(repair.id)
            // One row tripping the unique active-identity index must
            // not abort recovery for every other row; the next pass
            // re-plans it once the keeper settles.
            repaired += try {
                database.downloadTasks().repairTaskState(
                    id = repair.id,
                    expectedStatus = source.status,
                    status = repair.status,
                    phase = repair.phase,
                    processId = repair.processId,
                    scheduledAtMillis = repair.scheduledAtMillis,
                    sortOrder = repair.sortOrder,
                    progressPercent = repair.progressPercent,
                    downloadedBytes = repair.downloadedBytes,
                    totalBytes = repair.totalBytes,
                    speedBytesPerSecond = repair.speedBytesPerSecond,
                    etaSeconds = repair.etaSeconds,
                    attemptCount = repair.attemptCount,
                    now = now,
                    expectedUpdatedAtMillis = source.updatedAtMillis,
                )
            } catch (_: SQLiteConstraintException) {
                0
            }
        }
        repaired += database.taskLogs().deleteOrphanLogs()
        return repaired
    }

    /**
     * Bounded startup backfill for completed downloads that finished
     * before local thumbnails and filename titles existed, or whose
     * probe failed: title from the published file name, thumbnail
     * frame/cover from the published file itself. Incognito rows are
     * never touched, and rows that stay unfixable are retried at
     * most weekly. Fail-soft per task; returns rows updated.
     */
    suspend fun backfillCompletedMetadata(limit: Int = 25): Int =
        // One pass at a time: concurrent passes would race the
        // attempt records and the same thumbnail files.
        backfillMutex.withLock { backfillCompletedMetadataLocked(limit) }

    private suspend fun backfillCompletedMetadataLocked(limit: Int): Int {
        val boundedLimit = limit.coerceIn(1, 100)
        val now = System.currentTimeMillis()
        // A broken attempt store must not disable the backfill; it
        // only loses the retry spacing.
        val loaded = runCatching { backfillAttempts.load() }
        val loadedAttempts = loaded.getOrDefault(emptyMap())
        val attempts = loadedAttempts.toMutableMap()
        // Rows attempted recently are skipped, so scan past them in
        // pages until enough due rows are found or the scan bound
        // is reached; otherwise unfixable rows would block the
        // older candidates behind them on each cold start. Rows
        // beyond the bound wait until newer ones settle.
        val candidates = mutableListOf<DownloadTaskEntity>()
        var scanned = 0
        while (candidates.size < boundedLimit && scanned < BACKFILL_MAX_SCAN) {
            // The first page only needs the rows this pass can use;
            // later pages step over recently attempted rows.
            val wanted = if (scanned == 0) boundedLimit else BACKFILL_PAGE_SIZE
            val pageSize = minOf(wanted, BACKFILL_MAX_SCAN - scanned)
            val page = database.downloadTasks()
                .getMetadataBackfillCandidates(pageSize, scanned)
            if (page.isEmpty()) break
            scanned += page.size
            for (task in page) {
                if (candidates.size >= boundedLimit) break
                if (!task.incognito &&
                    metadataBackfillDue(attempts[task.id], now) &&
                    candidates.none { it.id == task.id }
                ) {
                    candidates += task
                }
            }
            if (page.size < pageSize) break
        }
        var updated = 0
        for (task in candidates) {
            if (task.incognito) continue
            val title = MediaTitles.resolve(
                task.title,
                task.url,
                MediaTitles.fromOutputName(task.outputName),
            )
            val thumbnailPath = if (task.localThumbnailPath.isNotBlank() &&
                File(task.localThumbnailPath).isFile
            ) {
                task.localThumbnailPath
            } else {
                withContext(Dispatchers.IO) {
                    localThumbnails.capture(
                        task.id,
                        android.net.Uri.parse(task.outputUri),
                    )
                }
            }
            if (title == task.title &&
                thumbnailPath == task.localThumbnailPath
            ) {
                // Nothing could be fixed this time; space the next
                // attempt instead of retrying every cold start.
                attempts[task.id] = now
                continue
            }
            val changed = stateStore.updateIfStatus(
                task.id,
                setOf(TaskStatus.COMPLETED),
            ) { current ->
                if (current.incognito) {
                    current
                } else {
                    current.copy(
                        title = MediaTitles.resolve(
                            current.title,
                            current.url,
                            title,
                        ),
                        localThumbnailPath = thumbnailPath.ifBlank {
                            current.localThumbnailPath
                        },
                    )
                }
            }
            if (changed != null) {
                updated += 1
                if (!changed.incognito &&
                    (changed.localThumbnailPath.isBlank() ||
                        MediaTitles.isPlaceholder(changed.title, changed.url))
                ) {
                    // Still missing something after this attempt.
                    attempts[task.id] = now
                } else {
                    attempts.remove(task.id)
                }
            }
            // A row that vanished or changed status earns no
            // suppression; it is simply not a candidate any more.
        }
        // Records for removed downloads expire with the retry
        // interval and the cap in the prune below.
        val prunedAttempts = pruneMetadataBackfillAttempts(attempts, now)
        if (loaded.isSuccess && prunedAttempts != loadedAttempts) {
            runCatching { backfillAttempts.save(prunedAttempts) }
        }
        withContext(Dispatchers.IO) {
            localThumbnails.deleteOrphans(
                database.downloadTasks().getAllTaskIds().toSet(),
            )
        }
        return updated
    }

    /**
     * One-time reconciliation of the legacy yt-dlp archive file into the
     * Room archive (the single owner), then the file is deleted so the
     * two can never diverge again.
     */
    private suspend fun reconcileLegacyArchive() {
        val file = storagePublisher.legacyArchiveFile()
        val lines = runCatching {
            if (file.isFile) file.readLines() else emptyList()
        }.getOrDefault(emptyList())
        if (lines.isNotEmpty()) {
            val now = System.currentTimeMillis()
            lines.forEach { line ->
                val parts = line.trim().split(Regex("\\s+"), limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    database.downloadArchive().insert(
                        DownloadArchiveEntity(
                            extractor = parts[0],
                            mediaId = parts[1],
                            downloadedAtMillis = now,
                        ),
                    )
                }
            }
        }
        runCatching { file.delete() }
    }
}
