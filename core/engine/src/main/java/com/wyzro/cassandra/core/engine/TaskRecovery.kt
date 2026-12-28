package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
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
) : RecoveryGate {
    private val recoveryMutex = Mutex()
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
        reconcileLegacyArchive()
        return recovered
    }

    /**
     * Bounded startup backfill for completed downloads that finished
     * before local thumbnails and filename titles existed, or whose
     * probe failed: title from the published file name, thumbnail
     * frame/cover from the published file itself. Incognito rows are
     * never touched. Fail-soft per task; returns rows updated.
     */
    suspend fun backfillCompletedMetadata(limit: Int = 25): Int {
        val candidates = database.downloadTasks()
            .getMetadataBackfillCandidates(limit.coerceIn(1, 100))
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
            if (changed != null) updated += 1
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
