package com.wyzro.cassandra.core.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.wyzro.cassandra.core.model.ActiveNotificationState
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageTotals
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.shouldSnapshotBeforeMigration
import com.wyzro.cassandra.core.model.sqliteUserVersion
import com.wyzro.cassandra.core.util.Urls
import java.io.File
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "download_tasks",
    indices = [
        Index(value = ["status", "createdAtMillis"]),
        Index(value = ["parentId"]),
        Index(value = ["extractor", "mediaId", "specHash"]),
        Index(value = ["activeKey"], unique = true),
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
    /**
     * Unique identity of a non-terminal task
     * (`extractor|mediaId|specHash`), maintained by [activeIdentityKey]
     * and database triggers. Null for terminal, incognito, or
     * not-yet-identified tasks, so history never blocks a re-download.
     */
    val activeKey: String? = null,
    /** Newline-separated URIs of every file published for this task,
     * including sidecars, so removal can delete them all. */
    @ColumnInfo(defaultValue = "''") val publishedUris: String = "",
    /** App-private JPEG frame/cover captured from the finished file,
     * used when the remote thumbnail is missing or has expired. */
    @ColumnInfo(defaultValue = "''") val localThumbnailPath: String = "",
    /** Preview size estimate captured at enqueue; 0 when unknown. */
    @ColumnInfo(defaultValue = "0") val estimatedBytes: Long = 0,
    /** Published sidecar bytes (subtitles, thumbnail, lyrics). */
    @ColumnInfo(defaultValue = "0") val sidecarBytes: Long = 0,
    /** Partial download bytes last seen in the task directory. */
    @ColumnInfo(defaultValue = "0") val partialBytes: Long = 0,
    /** Published primary file verified absent from storage. */
    @ColumnInfo(defaultValue = "0") val outputMissing: Boolean = false,
    @ColumnInfo(defaultValue = "0") val outputVerifiedAtMillis: Long = 0,
)

@Entity(
    tableName = "task_logs",
    foreignKeys = [
        ForeignKey(
            entity = DownloadTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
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
    /**
     * Monotonic payload version. Every payload write increments it, so a
     * cookie file materialized from an older version can never overwrite
     * a newer profile on read-back.
     */
    @ColumnInfo(defaultValue = "0") val version: Long = 0,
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
    /** Worker claim lease: only the owner may finish a check. */
    @ColumnInfo(defaultValue = "''") val claimOwner: String = "",
    @ColumnInfo(defaultValue = "0") val claimExpiresAtMillis: Long = 0,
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

data class TaskOrder(val id: String, val sortOrder: Long)

/**
 * The columns queue integrity repair judges, plus the update stamp
 * its guarded write compares against. Projecting only these keeps
 * startup recovery from loading every candidate's spec, URLs, and
 * published-file lists into memory.
 */
data class QueueIntegrityCandidateRow(
    val id: String,
    val status: String,
    val phase: String,
    val processId: String,
    val scheduledAtMillis: Long,
    val sortOrder: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val extractor: String,
    val mediaId: String,
    val specHash: String,
    val incognito: Boolean,
    val activeKey: String?,
    val progressPercent: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSecond: Long,
    val etaSeconds: Long,
    val attemptCount: Int,
)

fun DownloadTaskEntity.toSummary(): TaskSummary = TaskSummary(
    id = id,
    parentId = parentId,
    url = url,
    title = title,
    thumbnailUrl = thumbnailUrl,
    localThumbnailPath = localThumbnailPath,
    extractor = extractor,
    mediaId = mediaId,
    status = TaskStatuses.parse(status) ?: TaskStatus.INTERRUPTED,
    phase = TaskStatuses.parsePhase(phase),
    progressPercent = progressPercent,
    downloadedBytes = downloadedBytes,
    totalBytes = totalBytes,
    speedBytesPerSecond = speedBytesPerSecond,
    etaSeconds = etaSeconds,
    outputUri = outputUri,
    outputName = outputName,
    outputMimeType = outputMimeType,
    outputSizeBytes = outputSizeBytes,
    sidecarBytes = sidecarBytes,
    estimatedBytes = estimatedBytes,
    partialBytes = partialBytes,
    outputMissing = outputMissing,
    errorKind = TaskStatuses.parseErrorKind(errorKind),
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

/** Room converters so projections expose enums, never raw status strings. */
class TaskEnumConverters {
    @TypeConverter
    fun statusToString(status: TaskStatus): String = status.name

    @TypeConverter
    fun stringToStatus(value: String): TaskStatus =
        TaskStatuses.parse(value) ?: TaskStatus.INTERRUPTED

    @TypeConverter
    fun phaseToString(phase: DownloadPhase): String = phase.name

    @TypeConverter
    fun stringToPhase(value: String): DownloadPhase = TaskStatuses.parsePhase(value)

    @TypeConverter
    fun errorKindToString(kind: ErrorKind): String = kind.name

    @TypeConverter
    fun stringToErrorKind(value: String): ErrorKind = TaskStatuses.parseErrorKind(value)
}

/**
 * The unique active identity for a task row, or null when the task must
 * not block a duplicate enqueue. Kept in sync with the SQL triggers in
 * [createActiveKeyTriggers].
 */
fun activeIdentityKey(
    status: String,
    extractor: String,
    mediaId: String,
    specHash: String,
    incognito: Boolean,
): String? {
    val parsed = TaskStatuses.parse(status) ?: return null
    if (parsed in TaskStatuses.terminal || incognito) return null
    if (extractor.isBlank() || mediaId.isBlank() || specHash.isBlank()) return null
    return "$extractor|$mediaId|$specHash"
}

fun DownloadTaskEntity.withActiveKey(): DownloadTaskEntity = copy(
    activeKey = activeIdentityKey(status, extractor, mediaId, specHash, incognito),
)

/** Constraint needs of queued work, for persistent wakeup scheduling. */
data class QueueConstraintNeeds(
    val queuedCount: Int,
    val needsWifi: Boolean,
    val needsCharging: Boolean,
)

/**
 * Candidate rows for secret re-encoding: a quoted secret field name, or a
 * unicode escape that could encode one (`"pr\u006fxy"`). Candidates are
 * confirmed in code before any row is rewritten. Keep the field names in
 * sync with the secret option fields checked there.
 */
private const val SPEC_SECRET_MARKERS =
    "specJson LIKE '%\"sponsorBlockApi\"%' OR specJson LIKE '%\"proxy\"%' OR " +
        "specJson LIKE '%\"customArguments\"%' OR " +
        "specJson LIKE '%\"customCommand\"%' OR " +
        "specJson LIKE '%\"extractorArguments\"%' OR " +
        "specJson LIKE '%\"poToken\"%' OR specJson LIKE '%\"referer\"%' OR " +
        "specJson LIKE '%\"httpHeaders\"%' OR " +
        "specJson LIKE '%\"sourceAddress\"%' OR " +
        "specJson LIKE '%\"automationToken\"%' OR specJson LIKE '%\\u%'"

private const val OPTIONS_SECRET_MARKERS =
    "optionsJson LIKE '%\"sponsorBlockApi\"%' OR " +
        "optionsJson LIKE '%\"proxy\"%' OR " +
        "optionsJson LIKE '%\"customArguments\"%' OR " +
        "optionsJson LIKE '%\"customCommand\"%' OR " +
        "optionsJson LIKE '%\"extractorArguments\"%' OR " +
        "optionsJson LIKE '%\"poToken\"%' OR optionsJson LIKE '%\"referer\"%' OR " +
        "optionsJson LIKE '%\"httpHeaders\"%' OR " +
        "optionsJson LIKE '%\"sourceAddress\"%' OR " +
        "optionsJson LIKE '%\"automationToken\"%' OR optionsJson LIKE '%\\u%'"

private const val NOTIFICATION_STATE_QUERY =
    "SELECT shownCount, activeCount, queuedCount, pausedCount, " +
        "speedBytesPerSecond, etaSeconds, runningCount, " +
        "runningDownloadedBytes, runningTotalBytes, " +
        "runningUnknownTotalCount, runningProgressPercent, " +
        "primaryId, primaryTitle, primaryStatus, primaryPhase, " +
        "primaryIncognito, primaryDownloadedBytes, primaryTotalBytes FROM (" +
        "SELECT COUNT(*) AS shownCount, " +
        "COALESCE(SUM(status IN ('QUEUED', 'RUNNING', 'PROBING', 'CANCELING')), 0) AS activeCount, " +
        "COALESCE(SUM(status = 'QUEUED'), 0) AS queuedCount, " +
        "COALESCE(SUM(status = 'PAUSED'), 0) AS pausedCount, " +
        "COALESCE(SUM(speedBytesPerSecond), 0) AS speedBytesPerSecond, " +
        "COALESCE(MAX(etaSeconds), 0) AS etaSeconds, " +
        "COALESCE(SUM(status IN ('RUNNING', 'PAUSED')), 0) AS runningCount, " +
        "COALESCE(SUM(CASE WHEN status IN ('RUNNING', 'PAUSED') " +
        "THEN MIN(downloadedBytes, totalBytes) ELSE 0 END), 0) AS runningDownloadedBytes, " +
        "COALESCE(SUM(CASE WHEN status IN ('RUNNING', 'PAUSED') " +
        "THEN totalBytes ELSE 0 END), 0) AS runningTotalBytes, " +
        "COALESCE(SUM(status IN ('RUNNING', 'PAUSED') AND totalBytes <= 0), 0) AS runningUnknownTotalCount, " +
        "COALESCE(MAX(CASE WHEN status IN ('RUNNING', 'PAUSED') " +
        "THEN progressPercent END), 0) AS runningProgressPercent " +
        "FROM download_tasks " +
        "WHERE status IN ('QUEUED', 'RUNNING', 'PROBING', 'CANCELING', 'PAUSED')" +
        ") LEFT JOIN (" +
        "SELECT id AS primaryId, title AS primaryTitle, status AS primaryStatus, " +
        "phase AS primaryPhase, incognito AS primaryIncognito, " +
        "downloadedBytes AS primaryDownloadedBytes, " +
        "totalBytes AS primaryTotalBytes FROM download_tasks " +
        "WHERE status IN ('QUEUED', 'RUNNING', 'PROBING', 'CANCELING', 'PAUSED') " +
        "ORDER BY CASE status WHEN 'RUNNING' THEN 0 WHEN 'PAUSED' THEN 2 ELSE 1 END, " +
        "sortOrder ASC, createdAtMillis ASC LIMIT 1" +
        ") ON 1 = 1"

private const val TASK_SUMMARY_PROJECTION =
    "SELECT id, parentId, url, title, thumbnailUrl, localThumbnailPath, " +
        "extractor, mediaId, " +
        "status, phase, progressPercent, downloadedBytes, totalBytes, " +
        "speedBytesPerSecond, etaSeconds, outputUri, outputName, " +
        "outputMimeType, outputSizeBytes, sidecarBytes, estimatedBytes, " +
        "partialBytes, outputMissing, '' AS downloadMode, " +
        "'' AS formatKey, errorKind, errorMessage, " +
        "scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, " +
        "createdAtMillis, updatedAtMillis, startedAtMillis, " +
        "completedAtMillis FROM download_tasks "

@Dao
interface DownloadTaskDao {

    @Query(
        TASK_SUMMARY_PROJECTION +
            "WHERE status IN (:statuses) " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC LIMIT :limit",
    )
    fun observeQueueSummaries(
        limit: Int = 1000,
        statuses: List<String> = TaskStatuses.names(TaskStatuses.queue),
    ): Flow<List<TaskSummary>>

    @Query(
        TASK_SUMMARY_PROJECTION +
            "WHERE status IN (:statuses) " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC LIMIT :limit",
    )
    fun observeActiveQueueSummaries(
        limit: Int = 3,
        statuses: List<String> = TaskStatuses.names(TaskStatuses.active),
    ): Flow<List<TaskSummary>>

    @Query(
        """
        SELECT
            COALESCE(SUM(status IN (
                'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'CANCELING',
                'PAUSED', 'INTERRUPTED'
            )), 0) AS queue,
            COALESCE(SUM(
                status IN ('COMPLETED', 'CANCELED', 'FAILED') AND incognito = 0
            ), 0) AS history,
            COALESCE(SUM(status = 'COMPLETED' AND incognito = 0), 0) AS completed,
            COALESCE(SUM(
                status IN ('FAILED', 'CANCELED') AND incognito = 0
            ), 0) AS failed,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' AND incognito = 0
                AND outputMissing = 0
                THEN outputSizeBytes + sidecarBytes ELSE 0 END), 0)
                AS historySavedBytes
        FROM download_tasks
        """,
    )
    fun observeTaskListCounts(): Flow<TaskListCounts>

    @Query(
        TASK_SUMMARY_PROJECTION +
            "WHERE status IN (:statuses) AND incognito = 0 " +
            "ORDER BY updatedAtMillis DESC LIMIT :limit",
    )
    fun observeHistorySummaries(
        limit: Int = 1000,
        statuses: List<String> = TaskStatuses.names(TaskStatuses.terminal),
    ): Flow<List<TaskSummary>>

    @Query(
        TASK_SUMMARY_PROJECTION +
            "WHERE status IN (:statuses) " +
            "AND (incognito = 0 OR status IN ('PAUSED', 'INTERRUPTED')) " +
            "ORDER BY updatedAtMillis DESC LIMIT 3",
    )
    fun observeRecentSummaries(
        statuses: List<String> = TaskStatuses.names(TaskStatuses.recent),
    ): Flow<List<TaskSummary>>

    @Query(NOTIFICATION_STATE_QUERY)
    fun observeNotificationState(): Flow<ActiveNotificationState>

    @Query(NOTIFICATION_STATE_QUERY)
    suspend fun getNotificationState(): ActiveNotificationState

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = 'COMPLETED'
                THEN sidecarBytes + CASE WHEN outputMissing = 0
                    THEN outputSizeBytes ELSE 0 END ELSE 0 END), 0)
                AS downloadedBytes,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED'
                AND outputMissing = 1 THEN sidecarBytes ELSE 0 END), 0)
                AS missingSidecarBytes,
            COALESCE(SUM(CASE WHEN status IN (
                    'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', 'INTERRUPTED'
                ) THEN MAX(
                    CASE WHEN totalBytes > 0 THEN totalBytes
                        ELSE estimatedBytes END
                    - MAX(downloadedBytes, partialBytes), 0)
                ELSE 0 END), 0) AS queuedEstimateBytes,
            COALESCE(SUM(CASE WHEN status IN (
                    'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED',
                    'INTERRUPTED', 'FAILED'
                ) THEN MAX(downloadedBytes, partialBytes) ELSE 0 END), 0)
                AS partialBytes,
            COALESCE(SUM(status IN (
                'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', 'INTERRUPTED'
            ) AND totalBytes <= 0 AND estimatedBytes <= 0), 0)
                AS queuedUnknownCount,
            COALESCE(SUM(status = 'COMPLETED' AND outputMissing = 1), 0)
                AS missingCount
        FROM download_tasks
        """,
    )
    fun observeStorageTotals(): Flow<StorageTotals>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = 'COMPLETED'
                THEN sidecarBytes + CASE WHEN outputMissing = 0
                    THEN outputSizeBytes ELSE 0 END ELSE 0 END), 0)
                AS downloadedBytes,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED'
                AND outputMissing = 1 THEN sidecarBytes ELSE 0 END), 0)
                AS missingSidecarBytes,
            COALESCE(SUM(CASE WHEN status IN (
                    'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', 'INTERRUPTED'
                ) THEN MAX(
                    CASE WHEN totalBytes > 0 THEN totalBytes
                        ELSE estimatedBytes END
                    - MAX(downloadedBytes, partialBytes), 0)
                ELSE 0 END), 0) AS queuedEstimateBytes,
            COALESCE(SUM(CASE WHEN status IN (
                    'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED',
                    'INTERRUPTED', 'FAILED'
                ) THEN MAX(downloadedBytes, partialBytes) ELSE 0 END), 0)
                AS partialBytes,
            COALESCE(SUM(status IN (
                'QUEUED', 'RUNNING', 'PROBING', 'SCHEDULED', 'PAUSED', 'INTERRUPTED'
            ) AND totalBytes <= 0 AND estimatedBytes <= 0), 0)
                AS queuedUnknownCount,
            COALESCE(SUM(status = 'COMPLETED' AND outputMissing = 1), 0)
                AS missingCount
        FROM download_tasks
        """,
    )
    suspend fun getStorageTotals(): StorageTotals

    /**
     * Completed rows that can belong to a duplicate group: identified
     * rows with a same-identity sibling, plus unidentified rows whose
     * URL is the only grouping key.
     */
    @Query(
        """
        SELECT download_tasks.id, download_tasks.title, download_tasks.url,
            download_tasks.extractor, download_tasks.mediaId,
            download_tasks.outputSizeBytes, download_tasks.completedAtMillis,
            download_tasks.sidecarBytes, download_tasks.specJson,
            download_tasks.incognito, download_tasks.outputMissing
        FROM download_tasks
        LEFT JOIN (
            SELECT lower(extractor) AS groupedExtractor, mediaId AS groupedMediaId
            FROM download_tasks
            WHERE status = 'COMPLETED' AND outputMissing = 0
                AND extractor <> '' AND mediaId <> ''
            GROUP BY lower(extractor), mediaId
            HAVING COUNT(*) > 1
        ) AS duplicateGroup
            ON duplicateGroup.groupedExtractor = lower(download_tasks.extractor)
            AND duplicateGroup.groupedMediaId = download_tasks.mediaId
        WHERE download_tasks.status = 'COMPLETED'
            AND download_tasks.outputMissing = 0
            AND (
                download_tasks.extractor = ''
                OR download_tasks.mediaId = ''
                OR duplicateGroup.groupedExtractor IS NOT NULL
            )
        ORDER BY download_tasks.sortOrder ASC, download_tasks.createdAtMillis ASC
        """,
    )
    fun observeDuplicateCandidates(): Flow<List<StorageCompletedRow>>

    @Query(
        "SELECT id FROM download_tasks " +
            "WHERE status IN ('FAILED', 'CANCELED') " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeFailedTaskIds(): Flow<List<String>>

    @Query(
        "SELECT id FROM download_tasks " +
            "WHERE status IN ('FAILED', 'CANCELED') AND incognito = 0 " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeVisibleFailedTaskIds(): Flow<List<String>>

    @Query(
        "SELECT id, '' AS title, '' AS url, '' AS extractor, " +
            "'' AS mediaId, outputSizeBytes, completedAtMillis, " +
            "sidecarBytes, '' AS specJson, incognito, outputMissing " +
            "FROM download_tasks WHERE status = 'COMPLETED' " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    fun observeCompletedStorageRows(): Flow<List<StorageCompletedRow>>

    @Query(
        "SELECT id FROM download_tasks WHERE status = 'COMPLETED' " +
            "AND outputMissing = 1 ORDER BY completedAtMillis ASC",
    )
    fun observeMissingTaskIds(): Flow<List<String>>

    /** Oldest-verified completed rows first; bounded by [limit]. */
    @Query(
        "SELECT * FROM download_tasks WHERE status = 'COMPLETED' " +
            "AND (outputUri <> '' OR publishedUris <> '') " +
            "AND outputVerifiedAtMillis < :beforeMillis " +
            "ORDER BY outputVerifiedAtMillis ASC, completedAtMillis ASC " +
            "LIMIT :limit",
    )
    suspend fun getCompletedForVerification(
        beforeMillis: Long,
        limit: Int,
    ): List<DownloadTaskEntity>

    @Query(
        "SELECT * FROM download_tasks WHERE status IN " +
            "('QUEUED', 'SCHEDULED', 'PAUSED', 'INTERRUPTED', 'FAILED') " +
            "AND outputVerifiedAtMillis < :beforeMillis " +
            "ORDER BY outputVerifiedAtMillis ASC LIMIT :limit",
    )
    suspend fun getPartialForVerification(
        beforeMillis: Long,
        limit: Int,
    ): List<DownloadTaskEntity>

    @Query(
        """
        UPDATE download_tasks
        SET outputMissing = :missing, outputSizeBytes = :outputSizeBytes,
            sidecarBytes = :sidecarBytes,
            outputVerifiedAtMillis = :now
        WHERE id = :id AND status = 'COMPLETED'
        """,
    )
    suspend fun updateOutputVerification(
        id: String,
        missing: Boolean,
        outputSizeBytes: Long,
        sidecarBytes: Long,
        now: Long,
    ): Int

    @Query(
        "UPDATE download_tasks SET partialBytes = :partialBytes, " +
            "outputVerifiedAtMillis = :now WHERE id = :id AND status IN " +
            "('QUEUED', 'SCHEDULED', 'PAUSED', 'INTERRUPTED', 'FAILED')",
    )
    suspend fun updatePartialBytes(
        id: String,
        partialBytes: Long,
        now: Long,
    ): Int

    @Query("SELECT id FROM download_tasks WHERE status IN (:statuses)")
    suspend fun getProtectedTaskIds(
        statuses: List<String> = TaskStatuses.names(TaskStatuses.protectedFromCleanup),
    ): List<String>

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

    /**
     * Queued tasks whose constraints are currently satisfied, filtered in
     * SQL so any number of blocked tasks ahead in the queue cannot starve
     * runnable work behind them.
     */
    @Query(
        """
        SELECT * FROM download_tasks
        WHERE status = 'QUEUED'
        AND :hasInternet = 1
        AND :meteredBlocked = 0
        AND (wifiOnly = 0 OR :wifiAvailable = 1)
        AND (chargingOnly = 0 OR :charging = 1)
        ORDER BY sortOrder ASC, createdAtMillis ASC, id ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getRunnableQueued(
        limit: Int,
        hasInternet: Boolean,
        wifiAvailable: Boolean,
        charging: Boolean,
        meteredBlocked: Boolean,
        offset: Int = 0,
    ): List<DownloadTaskEntity>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status = 'QUEUED'")
    suspend fun countQueued(): Int

    @Query(
        """
        SELECT COUNT(*) AS queuedCount,
            COALESCE(MAX(wifiOnly), 0) AS needsWifi,
            COALESCE(MAX(chargingOnly), 0) AS needsCharging
        FROM download_tasks WHERE status IN ('QUEUED', 'SCHEDULED')
        """,
    )
    suspend fun queueConstraintNeeds(): QueueConstraintNeeds

    @Query(
        "SELECT MIN(scheduledAtMillis) FROM download_tasks " +
            "WHERE status = 'SCHEDULED' AND scheduledAtMillis > 0",
    )
    suspend fun nextScheduledAtMillis(): Long?

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN (:statuses)")
    fun observeActiveCount(
        statuses: List<String> = TaskStatuses.names(TaskStatuses.active),
    ): Flow<Int>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status = 'RUNNING'")
    suspend fun runningCount(): Int

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN (:statuses)")
    suspend fun countByStatuses(statuses: List<String>): Int

    @Query(
        "SELECT id FROM download_tasks WHERE status IN (:statuses) " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC",
    )
    suspend fun getIdsByStatuses(statuses: List<String>): List<String>

    @Query("SELECT id FROM download_tasks")
    suspend fun getAllTaskIds(): List<String>

    @Query(
        "SELECT id FROM download_tasks " +
            "WHERE status IN ('COMPLETED', 'CANCELED', 'FAILED') AND incognito = 0",
    )
    suspend fun getHistoryIds(): List<String>

    /**
     * Completed non-incognito rows that may still need a title or a
     * local thumbnail backfilled from their published file. Host-only
     * titles are recognized in code; this query bounds the scan.
     */
    @Query(
        "SELECT * FROM download_tasks WHERE status = 'COMPLETED' " +
            "AND incognito = 0 AND outputUri <> '' " +
            "AND (localThumbnailPath = '' OR title = '' " +
            "OR title = 'Untitled' " +
            "OR (title LIKE '%.%' AND title NOT LIKE '% %')) " +
            "ORDER BY updatedAtMillis DESC, id ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun getMetadataBackfillCandidates(
        limit: Int,
        offset: Int,
    ): List<DownloadTaskEntity>

    @Query(
        """
        SELECT id FROM download_tasks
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
    suspend fun getTrimHistoryIds(limit: Int): List<String>

    @Query(
        "SELECT id FROM download_tasks WHERE incognito = 1 " +
            "AND status IN ('COMPLETED', 'CANCELED', 'FAILED')",
    )
    suspend fun getTerminalIncognitoIds(): List<String>

    @Query(
        """
        UPDATE download_tasks
        SET phase = :phase, progressPercent = :progressPercent,
            downloadedBytes = :downloadedBytes, totalBytes = :totalBytes,
            speedBytesPerSecond = :speedBytesPerSecond,
            etaSeconds = :etaSeconds, updatedAtMillis = :now,
            partialBytes = MAX(partialBytes, :downloadedBytes)
        WHERE id = :id AND status = 'RUNNING'
        """,
    )
    suspend fun updateProgress(
        id: String,
        phase: String,
        progressPercent: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSecond: Long,
        etaSeconds: Long,
        now: Long,
    ): Int

    @Query(
        """
        SELECT * FROM download_tasks
        WHERE extractor = :extractor AND mediaId = :mediaId AND specHash = :specHash
        AND status IN (:statuses)
        LIMIT 1
        """,
    )
    suspend fun findDuplicate(
        extractor: String,
        mediaId: String,
        specHash: String,
        statuses: List<String> = TaskStatuses.names(TaskStatuses.queue),
    ): DownloadTaskEntity?

    /** ABORT: a duplicate id or active identity is a caller bug or a
     * dedupe race the caller must resolve, never a silent overwrite. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(task: DownloadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(tasks: List<DownloadTaskEntity>)

    @Update
    suspend fun update(task: DownloadTaskEntity)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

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

    /**
     * One keyset page of rows that may need privacy re-encoding or
     * incognito scrubbing, in id order. Pass the last id of the
     * previous page as [afterId]; an empty page ends the scan.
     */
    @Query(
        "SELECT * FROM download_tasks WHERE id > :afterId AND " +
            "(incognito = 1 OR " + SPEC_SECRET_MARKERS + ") " +
            "ORDER BY id ASC LIMIT :limit",
    )
    suspend fun getPrivacyMigrationPage(
        afterId: String,
        limit: Int,
    ): List<DownloadTaskEntity>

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
    suspend fun markActiveInterrupted(now: Long): Int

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

    /**
     * Releases tasks parked by a network failure ahead of their retry
     * time when connectivity returns. Only SCHEDULED rows whose last
     * error was a network error qualify — a user-paused task is PAUSED
     * and is never touched — and at most [limit] oldest rows move.
     */
    @Query(
        """
        UPDATE download_tasks
        SET status = 'QUEUED', scheduledAtMillis = 0, updatedAtMillis = :now
        WHERE id IN (
            SELECT id FROM download_tasks
            WHERE status = 'SCHEDULED' AND errorKind = 'NETWORK'
            AND scheduledAtMillis <= :horizonMillis
            ORDER BY scheduledAtMillis ASC, sortOrder ASC
            LIMIT :limit
        )
        """,
    )
    suspend fun releaseNetworkScheduled(
        now: Long,
        limit: Int,
        horizonMillis: Long = Long.MAX_VALUE,
    ): Int

    @Query(
        """
        UPDATE download_tasks
        SET status = 'QUEUED', phase = 'QUEUED', processId = '', updatedAtMillis = :now
        WHERE status = 'INTERRUPTED'
        """,
    )
    suspend fun requeueInterrupted(now: Long): Int

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM download_tasks")
    suspend fun maxSortOrder(): Long

    /**
     * Rows queue integrity repair may judge: everything unfinished,
     * plus finished rows still holding an active identity. Callers
     * page with [offset] until a short page, so rows past the first
     * page are repaired in the same pass instead of starving behind
     * healthy rows that sort earlier.
     */
    @Query(
        "SELECT id, status, phase, processId, scheduledAtMillis, " +
            "sortOrder, createdAtMillis, updatedAtMillis, extractor, " +
            "mediaId, specHash, incognito, activeKey, progressPercent, " +
            "downloadedBytes, totalBytes, speedBytesPerSecond, " +
            "etaSeconds, attemptCount FROM download_tasks WHERE " +
            "status NOT IN ('COMPLETED', 'CANCELED', 'FAILED') " +
            "OR activeKey IS NOT NULL " +
            "ORDER BY sortOrder ASC, createdAtMillis ASC, id ASC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun getQueueIntegrityCandidates(
        limit: Int = 500,
        offset: Int = 0,
    ): List<QueueIntegrityCandidateRow>

    /**
     * Applies one integrity repair only while the row still holds
     * the status and update stamp the repair was planned from, so a
     * task that started, finished, or was edited in the meantime is
     * never overwritten. The active identity trigger recomputes the
     * key from the repaired status.
     */
    @Query(
        """
        UPDATE download_tasks
        SET status = :status, phase = :phase, processId = :processId,
            scheduledAtMillis = :scheduledAtMillis, sortOrder = :sortOrder,
            progressPercent = :progressPercent,
            downloadedBytes = :downloadedBytes, totalBytes = :totalBytes,
            speedBytesPerSecond = :speedBytesPerSecond,
            etaSeconds = :etaSeconds, attemptCount = :attemptCount,
            updatedAtMillis = :now
        WHERE id = :id AND status = :expectedStatus
            AND updatedAtMillis = :expectedUpdatedAtMillis
        """,
    )
    suspend fun repairTaskState(
        id: String,
        expectedStatus: String,
        status: String,
        phase: String,
        processId: String,
        scheduledAtMillis: Long,
        sortOrder: Long,
        progressPercent: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSecond: Long,
        etaSeconds: Long,
        attemptCount: Int,
        now: Long,
        expectedUpdatedAtMillis: Long,
    ): Int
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

    /** Logs whose task row is gone; the cascade should prevent these. */
    @Query(
        "DELETE FROM task_logs WHERE taskId NOT IN " +
            "(SELECT id FROM download_tasks)",
    )
    suspend fun deleteOrphanLogs(): Int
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

    /** Explicit upsert: saving a profile replaces its own row only. */
    @Upsert
    suspend fun insert(profile: CookieProfileEntity)

    @Update
    suspend fun update(profile: CookieProfileEntity)

    @Query("UPDATE cookie_profiles SET isDefaultForSite = 0 WHERE siteKey = :siteKey")
    suspend fun clearDefaultForSite(siteKey: String)

    @Query(
        "UPDATE cookie_profiles SET isDefaultForSite = :isDefault, " +
            "updatedAtMillis = :now WHERE id = :id",
    )
    suspend fun setDefaultFlag(id: String, isDefault: Boolean, now: Long): Int

    /**
     * Atomically switches the default profile for a site: observers never
     * see zero or two defaults for a site that has one.
     */
    @Transaction
    suspend fun saveAsDefault(profile: CookieProfileEntity) {
        if (profile.isDefaultForSite) {
            clearDefaultForSiteIdentity(profile.siteKey)
        }
        insert(profile)
    }

    @Transaction
    suspend fun setDefault(id: String, siteKey: String, isDefault: Boolean, now: Long) {
        if (isDefault) {
            clearDefaultForSiteIdentity(siteKey)
        }
        setDefaultFlag(id, isDefault, now)
    }

    /**
     * Compare-and-set payload write for cookie read-back. Applies only
     * when [expectedVersion] is still current, so a stale materialized
     * file cannot overwrite a newer profile. Returns rows changed.
     */
    @Query(
        """
        UPDATE cookie_profiles
        SET encryptedPayloadBase64 = :payload,
            initializationVectorBase64 = :iv,
            cookieCount = :cookieCount,
            earliestExpiryMillis = :earliestExpiryMillis,
            version = version + 1,
            updatedAtMillis = :now,
            lastValidatedAtMillis = :now
        WHERE id = :id AND version = :expectedVersion
        """,
    )
    suspend fun updatePayloadIfVersion(
        id: String,
        expectedVersion: Long,
        payload: String,
        iv: String,
        cookieCount: Int,
        earliestExpiryMillis: Long,
        now: Long,
    ): Int

    /** Targeted status update; never rewrites the payload columns. */
    @Query(
        "UPDATE cookie_profiles SET status = :status, updatedAtMillis = :now, " +
            "lastValidatedAtMillis = :now WHERE id = :id",
    )
    suspend fun updateStatus(id: String, status: String, now: Long): Int

    @Query("DELETE FROM cookie_profiles WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cookie_profiles")
    suspend fun clearAll()
}

/**
 * Clears the default flag for a whole site identity: the canonical
 * site key plus any alias keys profiles saved before
 * canonicalization may still carry, so a site never keeps two
 * defaults under different names.
 */
private suspend fun CookieProfileDao.clearDefaultForSiteIdentity(siteKey: String) {
    val canonical = Urls.siteKey(
        "https://" + siteKey.trim().removePrefix("."),
    )
    (listOf(canonical) + Urls.legacySiteKeys(canonical))
        .filter { it.isNotBlank() }
        .distinct()
        .forEach { clearDefaultForSite(it) }
}

@Dao
interface CommandTemplateDao {
    @Query("SELECT * FROM command_templates ORDER BY name ASC")
    fun observeAll(): Flow<List<CommandTemplateEntity>>

    @Query("SELECT * FROM command_templates WHERE id = :id")
    suspend fun getById(id: String): CommandTemplateEntity?

    @Upsert
    suspend fun insert(template: CommandTemplateEntity)

    @Query("DELETE FROM command_templates WHERE id = :id")
    suspend fun deleteById(id: String)

    /** Deletes only while the stored row is still the one that was read. */
    @Query(
        "DELETE FROM command_templates WHERE id = :id AND name = :name " +
            "AND arguments = :arguments AND optionsJson = :optionsJson",
    )
    suspend fun deleteIfUnchanged(
        id: String,
        name: String,
        arguments: String,
        optionsJson: String,
    ): Int

    @Query("SELECT * FROM command_templates")
    suspend fun getAll(): List<CommandTemplateEntity>

    @Query(
        "SELECT * FROM command_templates WHERE id > :afterId AND (" +
            "(arguments <> '' AND " +
            "substr(arguments, 1, length(:protectedPrefix)) <> :protectedPrefix) OR " +
            OPTIONS_SECRET_MARKERS + ") ORDER BY id ASC LIMIT :limit",
    )
    suspend fun getPrivacyMigrationPage(
        afterId: String,
        limit: Int,
        protectedPrefix: String = SecretProtection.PREFIX,
    ): List<CommandTemplateEntity>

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

    // Sources another run currently claims are excluded here, not just
    // at claim time: otherwise they fill the per-run limit and starve
    // claimable sources behind them until the next periodic run.
    @Query(
        "SELECT * FROM observed_sources WHERE enabled = 1 " +
            "AND nextCheckAtMillis <= :now " +
            "AND claimExpiresAtMillis <= :now " +
            "ORDER BY nextCheckAtMillis ASC LIMIT :limit",
    )
    suspend fun getDue(
        now: Long,
        limit: Int = LoadCaps.MAX_OBSERVED_SOURCES_PER_RUN,
    ): List<ObservedSourceEntity>

    @Upsert
    suspend fun insert(source: ObservedSourceEntity)

    @Update
    suspend fun update(source: ObservedSourceEntity)

    /**
     * Claims a due source for one worker run. Only one claim wins; the
     * lease expiry lets a later run recover a crashed claim.
     */
    @Query(
        """
        UPDATE observed_sources
        SET claimOwner = :owner, claimExpiresAtMillis = :expiresAtMillis
        WHERE id = :id AND enabled = 1 AND nextCheckAtMillis <= :now
        AND claimExpiresAtMillis <= :now
        """,
    )
    suspend fun claimDue(id: String, owner: String, now: Long, expiresAtMillis: Long): Int

    /**
     * Finishes a claimed check with targeted columns only, so edits the
     * user made during the probe (label, URL, options, enabled) survive.
     * Applies only while [owner] still holds the claim.
     */
    @Query(
        """
        UPDATE observed_sources
        SET lastCheckedAtMillis = :lastCheckedAtMillis,
            nextCheckAtMillis = :nextCheckAtMillis,
            lastError = :lastError,
            claimOwner = '',
            claimExpiresAtMillis = 0
        WHERE id = :id AND claimOwner = :owner
        """,
    )
    suspend fun finishClaim(
        id: String,
        owner: String,
        lastCheckedAtMillis: Long,
        nextCheckAtMillis: Long,
        lastError: String,
    ): Int

    /** Extends a live claim lease; only the current owner can renew. */
    @Query(
        "UPDATE observed_sources SET claimExpiresAtMillis = :expiresAtMillis " +
            "WHERE id = :id AND claimOwner = :owner AND claimExpiresAtMillis > :now",
    )
    suspend fun extendClaim(
        id: String,
        owner: String,
        now: Long,
        expiresAtMillis: Long,
    ): Int

    /** Releases a claim without recording a check (cancellation). */
    @Query(
        "UPDATE observed_sources SET claimOwner = '', claimExpiresAtMillis = 0 " +
            "WHERE id = :id AND claimOwner = :owner",
    )
    suspend fun releaseClaim(id: String, owner: String): Int

    @Query("DELETE FROM observed_sources WHERE id = :id")
    suspend fun deleteById(id: String)

    /**
     * Deletes only while every user-visible field is still the one
     * that was read; worker bookkeeping columns are not compared.
     */
    @Query(
        "DELETE FROM observed_sources WHERE id = :id AND label = :label " +
            "AND url = :url AND optionsJson = :optionsJson " +
            "AND destinationUri = :destinationUri AND enabled = :enabled " +
            "AND intervalMinutes = :intervalMinutes " +
            "AND wifiOnly = :wifiOnly AND chargingOnly = :chargingOnly",
    )
    suspend fun deleteIfUnchanged(
        id: String,
        label: String,
        url: String,
        optionsJson: String,
        destinationUri: String,
        enabled: Boolean,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
    ): Int

    @Query("SELECT * FROM observed_sources")
    suspend fun getAll(): List<ObservedSourceEntity>

    @Query(
        "SELECT * FROM observed_sources WHERE id > :afterId AND (" +
            OPTIONS_SECRET_MARKERS + ") ORDER BY id ASC LIMIT :limit",
    )
    suspend fun getPrivacyMigrationPage(
        afterId: String,
        limit: Int,
    ): List<ObservedSourceEntity>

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

    /** IGNORE: the first recorded download wins; re-recording is a no-op. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: DownloadArchiveEntity)

    @Query("SELECT COUNT(*) FROM download_archive")
    suspend fun count(): Int

    @Query("DELETE FROM download_archive")
    suspend fun clearAll()
}

/** Current Room schema version; migrations below reach exactly this. */
const val CASSANDRA_DATABASE_VERSION = 5

@Database(
    entities = [
        DownloadTaskEntity::class,
        TaskLogEntity::class,
        CookieProfileEntity::class,
        CommandTemplateEntity::class,
        ObservedSourceEntity::class,
        DownloadArchiveEntity::class,
    ],
    version = CASSANDRA_DATABASE_VERSION,
    exportSchema = true,
)
@TypeConverters(TaskEnumConverters::class)
abstract class CassandraDatabase : RoomDatabase() {
    abstract fun downloadTasks(): DownloadTaskDao
    abstract fun taskLogs(): TaskLogDao
    abstract fun cookieProfiles(): CookieProfileDao
    abstract fun commandTemplates(): CommandTemplateDao
    abstract fun observedSources(): ObservedSourceDao
    abstract fun downloadArchive(): DownloadArchiveDao
}

private const val ACTIVE_KEY_SQL =
    "CASE WHEN incognito = 0 AND extractor <> '' AND mediaId <> '' " +
        "AND specHash <> '' AND status NOT IN ('COMPLETED', 'CANCELED', 'FAILED') " +
        "THEN extractor || '|' || mediaId || '|' || specHash ELSE NULL END"

/**
 * Legacy v1 databases can hold duplicate active rows for one identity:
 * the v2 backfill keys only the earliest, so a later duplicate kept a
 * null key and any later status update recomputed the same key as the
 * earliest row, violating the unique index. Cancel later duplicates
 * explicitly; no update path can revive them into the collision.
 */
private const val ACTIVE_KEY_DEDUPE_SQL =
    "UPDATE download_tasks SET status = 'CANCELED', phase = 'QUEUED', " +
        "processId = '' " +
        "WHERE status NOT IN ('COMPLETED', 'CANCELED', 'FAILED') " +
        "AND incognito = 0 AND extractor <> '' AND mediaId <> '' AND specHash <> '' " +
        "AND EXISTS (" +
        "SELECT 1 FROM download_tasks AS earlier " +
        "WHERE earlier.extractor = download_tasks.extractor " +
        "AND earlier.mediaId = download_tasks.mediaId " +
        "AND earlier.specHash = download_tasks.specHash " +
        "AND earlier.incognito = 0 AND earlier.extractor <> '' " +
        "AND earlier.mediaId <> '' AND earlier.specHash <> '' " +
        "AND earlier.status NOT IN ('COMPLETED', 'CANCELED', 'FAILED') " +
        "AND (earlier.createdAtMillis < download_tasks.createdAtMillis " +
        "OR (earlier.createdAtMillis = download_tasks.createdAtMillis " +
        "AND earlier.id < download_tasks.id)))"

/**
 * Keeps `activeKey` correct for every write path, including raw status
 * updates that bypass the Kotlin helper. Triggers are not part of Room's
 * schema identity, so they are (re)created on open for both fresh and
 * migrated databases.
 */
fun createActiveKeyTriggers(db: SupportSQLiteDatabase) {
    db.execSQL(ACTIVE_KEY_DEDUPE_SQL)
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS download_tasks_active_key_insert " +
            "AFTER INSERT ON download_tasks BEGIN " +
            "UPDATE download_tasks SET activeKey = $ACTIVE_KEY_SQL WHERE id = NEW.id " +
            "AND activeKey IS NOT ($ACTIVE_KEY_SQL); END",
    )
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS download_tasks_active_key_update " +
            "AFTER UPDATE OF status, extractor, mediaId, specHash, incognito " +
            "ON download_tasks BEGIN " +
            "UPDATE download_tasks SET activeKey = $ACTIVE_KEY_SQL WHERE id = NEW.id " +
            "AND activeKey IS NOT ($ACTIVE_KEY_SQL); END",
    )
}

private val activeKeyCallback = object : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) = createActiveKeyTriggers(db)
    override fun onOpen(db: SupportSQLiteDatabase) = createActiveKeyTriggers(db)
}

/**
 * v1 to v2: foreign-key cascade for task logs (orphan logs dropped),
 * unique active identity for dedupe, cookie payload versioning, and
 * observed-source claim leases. No user data is discarded besides logs
 * whose task no longer exists.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN activeKey TEXT")
        // Backfill the earliest active task per identity; later duplicates
        // keep a null key so the unique index can be created without
        // deleting or failing their rows.
        db.execSQL(
            "UPDATE download_tasks SET activeKey = $ACTIVE_KEY_SQL " +
                "WHERE ($ACTIVE_KEY_SQL) IS NOT NULL AND NOT EXISTS (" +
                "SELECT 1 FROM download_tasks AS earlier " +
                "WHERE earlier.extractor = download_tasks.extractor " +
                "AND earlier.mediaId = download_tasks.mediaId " +
                "AND earlier.specHash = download_tasks.specHash " +
                "AND earlier.incognito = 0 AND earlier.extractor <> '' " +
                "AND earlier.mediaId <> '' AND earlier.specHash <> '' " +
                "AND earlier.status NOT IN ('COMPLETED', 'CANCELED', 'FAILED') " +
                "AND (earlier.createdAtMillis < download_tasks.createdAtMillis " +
                "OR (earlier.createdAtMillis = download_tasks.createdAtMillis " +
                "AND earlier.id < download_tasks.id)))",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS index_download_tasks_activeKey " +
                "ON download_tasks (activeKey)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS task_logs_new (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "taskId TEXT NOT NULL, level TEXT NOT NULL, " +
                "message TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, " +
                "FOREIGN KEY(taskId) REFERENCES download_tasks(id) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "INSERT INTO task_logs_new (id, taskId, level, message, createdAtMillis) " +
                "SELECT id, taskId, level, message, createdAtMillis FROM task_logs " +
                "WHERE taskId IN (SELECT id FROM download_tasks)",
        )
        db.execSQL("DROP TABLE task_logs")
        db.execSQL("ALTER TABLE task_logs_new RENAME TO task_logs")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_task_logs_taskId_createdAtMillis " +
                "ON task_logs (taskId, createdAtMillis)",
        )
        db.execSQL(
            "ALTER TABLE cookie_profiles ADD COLUMN version INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "ALTER TABLE observed_sources ADD COLUMN claimOwner TEXT NOT NULL DEFAULT ''",
        )
        db.execSQL(
            "ALTER TABLE observed_sources ADD COLUMN " +
                "claimExpiresAtMillis INTEGER NOT NULL DEFAULT 0",
        )
        createActiveKeyTriggers(db)
    }
}

/** v2 to v3: record every published file URI on the task row. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN publishedUris TEXT NOT NULL DEFAULT ''",
        )
    }
}

/** v3 to v4: local thumbnail frame captured from the finished file. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN localThumbnailPath TEXT NOT NULL DEFAULT ''",
        )
    }
}

/** v4 to v5: storage accounting columns. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN " +
                "estimatedBytes INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN " +
                "sidecarBytes INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN " +
                "partialBytes INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN " +
                "outputMissing INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "ALTER TABLE download_tasks ADD COLUMN " +
                "outputVerifiedAtMillis INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "UPDATE download_tasks SET partialBytes = downloadedBytes " +
                "WHERE status IN ('PAUSED', 'INTERRUPTED', 'RUNNING')",
        )
    }
}

/**
 * Records database metadata before Room opens (and therefore
 * migrates) an older database: source and target schema versions,
 * file size, and modification time, in app-private storage. The
 * header is read directly because opening the database would start
 * the migration being guarded, and the database file itself is not
 * copied because a live WAL would make a plain copy inconsistent.
 * One snapshot is kept per source version; failures never block
 * opening the database.
 */
internal fun snapshotDatabaseMetadataBeforeMigration(
    context: Context,
    databaseName: String = "cassandra.db",
) {
    runCatching {
        val databaseFile = context.getDatabasePath(databaseName)
        if (!databaseFile.isFile) return
        val header = ByteArray(64)
        var read = 0
        databaseFile.inputStream().use { input ->
            while (read < header.size) {
                val count = input.read(header, read, header.size - read)
                if (count < 0) break
                read += count
            }
        }
        if (read < header.size) return
        val sourceVersion = sqliteUserVersion(header) ?: return
        val snapshotDir = File(context.filesDir, "migration-metadata")
        val snapshotFile = File(
            snapshotDir,
            "pre-migration-v$sourceVersion.json",
        )
        if (!shouldSnapshotBeforeMigration(
                payloadVersion = sourceVersion,
                existingSnapshotVersion = if (snapshotFile.isFile) {
                    sourceVersion
                } else {
                    null
                },
                currentVersion = CASSANDRA_DATABASE_VERSION,
            )
        ) {
            return
        }
        snapshotDir.mkdirs()
        val walFile = File(databaseFile.path + "-wal")
        snapshotFile.writeText(
            "{" +
                "\"database\":\"$databaseName\"," +
                "\"sourceVersion\":$sourceVersion," +
                "\"targetVersion\":$CASSANDRA_DATABASE_VERSION," +
                "\"fileBytes\":${databaseFile.length()}," +
                "\"walBytes\":${if (walFile.isFile) walFile.length() else 0}," +
                "\"lastModifiedMillis\":${databaseFile.lastModified()}," +
                "\"capturedAtMillis\":${System.currentTimeMillis()}" +
                "}",
        )
    }
}

/** Production database: migrations registered, no destructive fallback. */
fun cassandraDatabase(context: Context): CassandraDatabase {
    snapshotDatabaseMetadataBeforeMigration(context.applicationContext)
    return Room.databaseBuilder(
        context.applicationContext,
        CassandraDatabase::class.java,
        "cassandra.db",
    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
        .addCallback(activeKeyCallback)
        .build()
}

/** In-memory database with the same triggers as production, for tests. */
fun cassandraInMemoryDatabase(context: Context): CassandraDatabase =
    Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
        .addCallback(activeKeyCallback)
        .allowMainThreadQueries()
        .build()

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
        localThumbnailPath = "",
        extractor = "",
        mediaId = "",
        parentId = null,
        specJson = newSpecJson,
        outputName = if (terminal) "" else outputName,
    )
}
