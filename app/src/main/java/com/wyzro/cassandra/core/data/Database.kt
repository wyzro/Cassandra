package com.wyzro.cassandra.core.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "download_tasks",
    indices = [
        Index(value = ["status", "createdAtMillis"]),
        Index(value = ["parentId"]),
        Index(value = ["extractor", "mediaId", "specHash"]),
    ],
)
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val parentId: String? = null,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val specJson: String,
    val specHash: String,
    val status: String,
    val phase: String,
    val progressPercent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val attemptCount: Int = 0,
    val processId: String = "",
    val tempDirectory: String = "",
    val outputUri: String = "",
    val outputName: String = "",
    val outputMimeType: String = "",
    val outputSizeBytes: Long = 0,
    val errorKind: String = "NONE",
    val errorMessage: String = "",
    val scheduledAtMillis: Long = 0,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val incognito: Boolean = false,
    val sortOrder: Long = 0,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val startedAtMillis: Long = 0,
    val completedAtMillis: Long = 0,
)

@Entity(
    tableName = "task_logs",
    indices = [Index(value = ["taskId", "createdAtMillis"])],
)
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val level: String,
    val message: String,
    val createdAtMillis: Long,
)

@Entity(
    tableName = "cookie_profiles",
    indices = [Index(value = ["siteKey"]), Index(value = ["isDefaultForSite"])],
)
data class CookieProfileEntity(
    @PrimaryKey val id: String,
    val label: String,
    val siteKey: String,
    val allowedDomainsJson: String,
    val encryptedPayloadBase64: String,
    val initializationVectorBase64: String,
    val cookieCount: Int = 0,
    val earliestExpiryMillis: Long = 0,
    val status: String = "unknown",
    val captureMode: String = "snapshot",
    val isDefaultForSite: Boolean = false,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastValidatedAtMillis: Long = 0,
)

@Entity(tableName = "command_templates")
data class CommandTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val arguments: String,
    val optionsJson: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "observed_sources",
    indices = [Index(value = ["enabled", "nextCheckAtMillis"])],
)
data class ObservedSourceEntity(
    @PrimaryKey val id: String,
    val label: String,
    val url: String,
    val optionsJson: String,
    val destinationUri: String = "",
    val enabled: Boolean = true,
    val intervalMinutes: Long = 360,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val lastCheckedAtMillis: Long = 0,
    val nextCheckAtMillis: Long = 0,
    val lastError: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "download_archive",
    primaryKeys = ["extractor", "mediaId"],
)
data class DownloadArchiveEntity(
    val extractor: String,
    val mediaId: String,
    val title: String = "",
    val downloadedAtMillis: Long,
)


/**
 * Lightweight task projection for lists, badges, and notifications. It
 * deliberately excludes specJson (and process/temp internals) so progress
 * ticks never drag every stored specification through the UI.
 */
data class TaskOrder(val id: String, val sortOrder: Long)

data class TaskSummary(
    val id: String,
    val parentId: String? = null,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val status: String,
    val phase: String,
    val progressPercent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val outputUri: String = "",
    val outputName: String = "",
    val outputMimeType: String = "",
    val outputSizeBytes: Long = 0,
    val errorKind: String = "NONE",
    val errorMessage: String = "",
    val scheduledAtMillis: Long = 0,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val incognito: Boolean = false,
    val sortOrder: Long = 0,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val startedAtMillis: Long = 0,
    val completedAtMillis: Long = 0,
)

fun DownloadTaskEntity.toSummary(): TaskSummary = TaskSummary(
    id = id,
    parentId = parentId,
    url = url,
    title = title,
    thumbnailUrl = thumbnailUrl,
    extractor = extractor,
    mediaId = mediaId,
    status = status,
    phase = phase,
    progressPercent = progressPercent,
    downloadedBytes = downloadedBytes,
    totalBytes = totalBytes,
    speedBytesPerSecond = speedBytesPerSecond,
    etaSeconds = etaSeconds,
    outputUri = outputUri,
    outputName = outputName,
    outputMimeType = outputMimeType,
    outputSizeBytes = outputSizeBytes,
    errorKind = errorKind,
    errorMessage = errorMessage,
    scheduledAtMillis = scheduledAtMillis,
    wifiOnly = wifiOnly,
    chargingOnly = chargingOnly,
    incognito = incognito,
    sortOrder = sortOrder,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    startedAtMillis = startedAtMillis,
    completedAtMillis = completedAtMillis,
)

@Dao
interface DownloadTaskDao {

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', " +
            "'INTERRUPTED', 'CANCELING') ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeQueueSummaries(): Flow<List<TaskSummary>>

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('COMPLETED', 'FAILED', 'CANCELED') AND incognito = 0 " +
            "ORDER BY updatedAtMillis DESC LIMIT :limit",
    )
    fun observeHistorySummaries(limit: Int = 1000): Flow<List<TaskSummary>>

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('COMPLETED', 'FAILED', 'PAUSED', 'INTERRUPTED') " +
            "ORDER BY updatedAtMillis DESC LIMIT 3",
    )
    fun observeRecentSummaries(): Flow<List<TaskSummary>>

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('QUEUED', 'RUNNING', 'PROBING', 'CANCELING', 'PAUSED') " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeNotificationSummaries(): Flow<List<TaskSummary>>

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('QUEUED', 'RUNNING', 'PROBING', 'CANCELING', 'PAUSED') " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    suspend fun getNotificationSummaries(): List<TaskSummary>

    @Query(
        "SELECT id, parentId, url, title, thumbnailUrl, extractor, mediaId, status, phase, progressPercent, downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, outputUri, outputName, outputMimeType, outputSizeBytes, errorKind, errorMessage, scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis FROM download_tasks " +
            "WHERE status IN ('COMPLETED', 'FAILED', 'CANCELED', 'QUEUED', 'RUNNING', " +
            "'PROBING', 'SCHEDULED', 'PAUSED') ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeStorageSummaries(): Flow<List<TaskSummary>>

    @Query(
        "SELECT id FROM download_tasks WHERE status IN " +
            "('QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', 'INTERRUPTED', 'CANCELING')",
    )
    suspend fun getProtectedTaskIds(): List<String>

    @Query(
        "SELECT id, sortOrder FROM download_tasks " +
            "WHERE status IN ('QUEUED', 'SCHEDULED', 'PAUSED') " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    suspend fun getReorderCandidates(): List<TaskOrder>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    fun observeById(id: String): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun getById(id: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status IN (:statuses) ORDER BY sortOrder ASC, createdAtMillis ASC")
    suspend fun getByStatuses(statuses: List<String>): List<DownloadTaskEntity>

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE status = 'QUEUED'
        ORDER BY sortOrder ASC, createdAtMillis ASC
        LIMIT :limit
        """,
    )
    suspend fun getQueued(limit: Int): List<DownloadTaskEntity>

    @Query(
        "SELECT COUNT(*) FROM download_tasks WHERE status IN " +
            "('QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'CANCELING')",
    )
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status = 'RUNNING'")
    suspend fun runningCount(): Int

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE extractor = :extractor AND mediaId = :mediaId AND specHash = :specHash
        AND status NOT IN ('CANCELED', 'FAILED')
        LIMIT 1
        """,
    )
    suspend fun findDuplicate(extractor: String, mediaId: String, specHash: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: DownloadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<DownloadTaskEntity>)

    @Update
    suspend fun update(task: DownloadTaskEntity)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_tasks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'CANCELED', 'FAILED') AND incognito = 0")
    suspend fun clearHistory()

    @Query(
        """
        DELETE FROM download_tasks
        WHERE status IN ('COMPLETED', 'CANCELED', 'FAILED')
        AND incognito = 0
        AND id NOT IN (
            SELECT id FROM download_tasks
            WHERE status IN ('COMPLETED', 'CANCELED', 'FAILED')
            AND incognito = 0
            ORDER BY updatedAtMillis DESC
            LIMIT :limit
        )
        """,
    )
    suspend fun trimHistory(limit: Int)

    @Query(
        """
        DELETE FROM task_logs
        WHERE taskId IN (
            SELECT id FROM download_tasks
            WHERE incognito = 1 AND status IN ('COMPLETED', 'CANCELED', 'FAILED')
        )
        """,
    )
    suspend fun deleteTerminalIncognitoLogs()

    @Query(
        "DELETE FROM download_tasks WHERE incognito = 1 " +
            "AND status IN ('COMPLETED', 'CANCELED', 'FAILED')",
    )
    suspend fun deleteTerminalIncognito()

    /**
     * Removes only terminal incognito tasks. Paused, scheduled, interrupted,
     * queued, and running incognito work is resumable and must survive
     * recovery and periodic cleanup.
     */
    @Query(
        """
        DELETE FROM task_logs
        WHERE taskId IN (SELECT id FROM download_tasks WHERE incognito = 1)
        """,
    )
    suspend fun deleteIncognitoLogs()

    @Transaction
    suspend fun clearFinishedIncognito() {
        deleteTerminalIncognitoLogs()
        deleteTerminalIncognito()
    }

    @Query("SELECT * FROM download_tasks")
    suspend fun getAll(): List<DownloadTaskEntity>

    @Query(
        """
        UPDATE download_tasks
        SET specJson = :specJson, url = :url, title = :title,
            thumbnailUrl = :thumbnailUrl, extractor = :extractor,
            mediaId = :mediaId, parentId = :parentId, outputName = :outputName
        WHERE id = :id AND specJson = :oldSpecJson
        """,
    )
    suspend fun updateSpecIfUnchanged(
        id: String,
        oldSpecJson: String,
        specJson: String,
        url: String,
        title: String,
        thumbnailUrl: String,
        extractor: String,
        mediaId: String,
        parentId: String?,
        outputName: String,
    ): Int

    @Query(
        """
        UPDATE download_tasks
        SET status = 'INTERRUPTED', phase = 'QUEUED', processId = '', updatedAtMillis = :now
        WHERE status IN ('RUNNING', 'PROBING', 'CANCELING')
        """,
    )
    suspend fun markActiveInterrupted(now: Long)

    /**
     * Recovery variant that never touches tasks owned by a live job in this
     * process, so a late or repeated recovery cannot clear the process id
     * of a running download.
     */
    @Query(
        """
        UPDATE download_tasks
        SET status = 'INTERRUPTED', phase = 'QUEUED', processId = '', updatedAtMillis = :now
        WHERE status IN ('RUNNING', 'PROBING', 'CANCELING')
        AND id NOT IN (:liveTaskIds)
        """,
    )
    suspend fun markActiveInterruptedExcluding(now: Long, liveTaskIds: List<String>): Int

    @Query(
        """
        UPDATE download_tasks
        SET status = 'QUEUED', scheduledAtMillis = 0, updatedAtMillis = :now
        WHERE status = 'SCHEDULED' AND scheduledAtMillis <= :now
        """,
    )
    suspend fun releaseDueScheduled(now: Long): Int

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM download_tasks")
    suspend fun maxSortOrder(): Long
}

@Dao
interface TaskLogDao {
    @Query(
        "SELECT * FROM (" +
            "SELECT * FROM task_logs WHERE taskId = :taskId " +
            "ORDER BY createdAtMillis DESC, id DESC LIMIT 2000" +
            ") ORDER BY createdAtMillis ASC, id ASC",
    )
    fun observeForTask(taskId: String): Flow<List<TaskLogEntity>>

    @Query("SELECT * FROM task_logs WHERE taskId = :taskId ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getForTask(taskId: String): List<TaskLogEntity>

    @Insert
    suspend fun insert(log: TaskLogEntity)

    @Insert
    suspend fun insertAll(logs: List<TaskLogEntity>)

    @Query("SELECT COUNT(*) FROM task_logs WHERE taskId = :taskId")
    suspend fun countForTask(taskId: String): Int

    @Query(
        "DELETE FROM task_logs WHERE taskId = :taskId AND id NOT IN (" +
            "SELECT id FROM task_logs WHERE taskId = :taskId " +
            "ORDER BY createdAtMillis DESC, id DESC LIMIT :limit)",
    )
    suspend fun trimForTask(taskId: String, limit: Int)

    @Query("DELETE FROM task_logs WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: String)

    @Query("DELETE FROM task_logs WHERE createdAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM task_logs")
    suspend fun clearAll()
}

@Dao
interface CookieProfileDao {
    @Query("SELECT * FROM cookie_profiles ORDER BY siteKey ASC, label ASC")
    fun observeAll(): Flow<List<CookieProfileEntity>>

    @Query("SELECT * FROM cookie_profiles WHERE id = :id")
    suspend fun getById(id: String): CookieProfileEntity?

    @Query(
        """
        SELECT * FROM cookie_profiles
        WHERE siteKey = :siteKey AND isDefaultForSite = 1
        ORDER BY updatedAtMillis DESC
        LIMIT 1
        """,
    )
    suspend fun getDefaultForSite(siteKey: String): CookieProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: CookieProfileEntity)

    @Update
    suspend fun update(profile: CookieProfileEntity)

    @Query("UPDATE cookie_profiles SET isDefaultForSite = 0 WHERE siteKey = :siteKey")
    suspend fun clearDefaultForSite(siteKey: String)

    @Query("DELETE FROM cookie_profiles WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cookie_profiles")
    suspend fun clearAll()
}

@Dao
interface CommandTemplateDao {
    @Query("SELECT * FROM command_templates ORDER BY name ASC")
    fun observeAll(): Flow<List<CommandTemplateEntity>>

    @Query("SELECT * FROM command_templates WHERE id = :id")
    suspend fun getById(id: String): CommandTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: CommandTemplateEntity)

    @Query("DELETE FROM command_templates WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM command_templates")
    suspend fun getAll(): List<CommandTemplateEntity>

    @Query(
        """
        UPDATE command_templates
        SET arguments = :arguments, optionsJson = :optionsJson
        WHERE id = :id AND arguments = :oldArguments AND optionsJson = :oldOptionsJson
        """,
    )
    suspend fun updateSecretsIfUnchanged(
        id: String,
        oldArguments: String,
        oldOptionsJson: String,
        arguments: String,
        optionsJson: String,
    ): Int

    @Query("DELETE FROM command_templates")
    suspend fun clearAll()
}

@Dao
interface ObservedSourceDao {
    @Query("SELECT * FROM observed_sources ORDER BY label ASC")
    fun observeAll(): Flow<List<ObservedSourceEntity>>

    @Query("SELECT * FROM observed_sources WHERE id = :id")
    suspend fun getById(id: String): ObservedSourceEntity?

    @Query("SELECT * FROM observed_sources WHERE enabled = 1 AND nextCheckAtMillis <= :now ORDER BY nextCheckAtMillis ASC")
    suspend fun getDue(now: Long): List<ObservedSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: ObservedSourceEntity)

    @Update
    suspend fun update(source: ObservedSourceEntity)

    @Query("DELETE FROM observed_sources WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM observed_sources")
    suspend fun getAll(): List<ObservedSourceEntity>

    @Query(
        """
        UPDATE observed_sources SET optionsJson = :optionsJson
        WHERE id = :id AND optionsJson = :oldOptionsJson
        """,
    )
    suspend fun updateOptionsIfUnchanged(
        id: String,
        oldOptionsJson: String,
        optionsJson: String,
    ): Int

    @Query("DELETE FROM observed_sources")
    suspend fun clearAll()
}

@Dao
interface DownloadArchiveDao {
    @Query("SELECT EXISTS(SELECT 1 FROM download_archive WHERE extractor = :extractor AND mediaId = :mediaId)")
    suspend fun contains(extractor: String, mediaId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: DownloadArchiveEntity)

    @Query("DELETE FROM download_archive")
    suspend fun clearAll()
}

@Database(
    entities = [
        DownloadTaskEntity::class,
        TaskLogEntity::class,
        CookieProfileEntity::class,
        CommandTemplateEntity::class,
        ObservedSourceEntity::class,
        DownloadArchiveEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class CassandraDatabase : RoomDatabase() {
    abstract fun downloadTasks(): DownloadTaskDao
    abstract fun taskLogs(): TaskLogDao
    abstract fun cookieProfiles(): CookieProfileDao
    abstract fun commandTemplates(): CommandTemplateDao
    abstract fun observedSources(): ObservedSourceDao
    abstract fun downloadArchive(): DownloadArchiveDao
}

/**
 * Applies the incognito persistence rules to the task columns that mirror the
 * spec. Non-incognito tasks only receive the new spec JSON.
 */
fun DownloadTaskEntity.withIncognitoScrub(
    newSpecJson: String,
    terminal: Boolean,
): DownloadTaskEntity {
    if (!incognito) return copy(specJson = newSpecJson)
    return copy(
        url = if (terminal) "" else url,
        title = "",
        thumbnailUrl = "",
        extractor = "",
        mediaId = "",
        parentId = null,
        specJson = newSpecJson,
        outputName = if (terminal) "" else outputName,
    )
}
