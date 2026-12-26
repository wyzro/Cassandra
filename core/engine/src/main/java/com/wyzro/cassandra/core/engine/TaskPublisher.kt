package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.DownloadArchiveDao
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.storage.PublishedFile
import com.wyzro.cassandra.core.storage.StoragePublisher

/**
 * Publishes a finished download and records it in the download archive.
 * State transitions stay with the caller: the completed transition is the
 * commit point between [publish] and [recordAndCleanUp].
 */
internal class TaskPublisher(
    private val storagePublisher: StoragePublisher,
    private val archiveDao: DownloadArchiveDao,
) {
    suspend fun publish(
        taskId: String,
        spec: DownloadSpec,
        result: EngineResult,
    ): List<PublishedFile> =
        storagePublisher.publish(taskId, result.outputPaths, spec.destinationUri)

    suspend fun rollback(
        taskId: String,
        published: List<PublishedFile>,
    ): Boolean = storagePublisher.rollbackPublished(taskId, published)

    suspend fun recordAndCleanUp(
        taskId: String,
        spec: DownloadSpec,
        completedAtMillis: Long,
    ) {
        if (!spec.incognito && spec.extractor.isNotBlank() && spec.mediaId.isNotBlank()) {
            archiveDao.insert(
                DownloadArchiveEntity(
                    extractor = spec.extractor,
                    mediaId = spec.mediaId,
                    title = spec.title,
                    downloadedAtMillis = completedAtMillis,
                ),
            )
        }
        storagePublisher.deleteTaskFiles(taskId)
    }
}
