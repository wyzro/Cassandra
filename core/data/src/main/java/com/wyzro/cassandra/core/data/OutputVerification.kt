package com.wyzro.cassandra.core.data

import androidx.core.net.toUri
import com.wyzro.cassandra.core.storage.PublishedState
import com.wyzro.cassandra.core.storage.StoragePublisher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val verificationMutex = Mutex()

/**
 * Bounded reconciliation of recorded storage against disk. Each pass
 * verifies at most [limit] completed outputs (oldest verification
 * first, at most once a day per row) and refreshes partial bytes for
 * at most [limit] queued or failed tasks, so a large history never
 * turns into an unbounded scan. Only a proven absence marks a file
 * missing; an unreadable file keeps its recorded state and is
 * retried on a later pass. Files deleted outside the app stop
 * counting toward downloaded totals once verified, and sidecar
 * sizes are re-measured from the recorded published URIs.
 */
suspend fun verifyStoredOutputs(
    dao: DownloadTaskDao,
    publisher: StoragePublisher,
    limit: Int = 100,
    nowMillis: Long = System.currentTimeMillis(),
) = verificationMutex.withLock {
    val staleBefore = nowMillis - VERIFY_INTERVAL_MILLIS
    val completed = dao.getCompletedForVerification(staleBefore, limit)
    withContext(Dispatchers.IO) {
        completed.forEach { task ->
            val published = task.publishedUris.split('\n')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val primaryUri = task.outputUri.ifBlank {
                published.firstOrNull().orEmpty()
            }
            if (primaryUri.isBlank()) return@forEach
            val primary = publisher.publishedState(primaryUri.toUri())
            if (primary == PublishedState.Unknown) return@forEach
            var sidecarBytes = 0L
            var sidecarUnknown = false
            published.filter { it != primaryUri }.forEach { uri ->
                when (val state = publisher.publishedState(uri.toUri())) {
                    is PublishedState.Exists ->
                        sidecarBytes += state.sizeBytes ?: 0L
                    PublishedState.Missing -> Unit
                    PublishedState.Unknown -> sidecarUnknown = true
                }
            }
            if (sidecarUnknown) return@forEach
            val primarySize = (primary as? PublishedState.Exists)
                ?.sizeBytes ?: task.outputSizeBytes
            val missing = primary == PublishedState.Missing
            if (missing == task.outputMissing &&
                primarySize == task.outputSizeBytes &&
                sidecarBytes == task.sidecarBytes &&
                task.outputVerifiedAtMillis > staleBefore
            ) {
                return@forEach
            }
            dao.updateOutputVerification(
                id = task.id,
                missing = missing,
                outputSizeBytes = primarySize,
                sidecarBytes = sidecarBytes,
                now = nowMillis,
            )
        }
        dao.getPartialForVerification(staleBefore, limit).forEach { task ->
            // The stamp gates the next scan to once a day per row.
            dao.updatePartialBytes(
                task.id,
                publisher.partialBytes(task.id),
                nowMillis,
            )
        }
    }
}

private const val VERIFY_INTERVAL_MILLIS = 24L * 60L * 60L * 1000L
