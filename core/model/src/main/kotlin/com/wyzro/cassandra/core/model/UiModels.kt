package com.wyzro.cassandra.core.model

import java.io.File
import kotlinx.serialization.Serializable

/**
 * Lightweight task projection for lists, badges, and notifications. It
 * deliberately excludes the stored specification and process/temp internals
 * so progress ticks never drag every specification through the UI.
 */
data class TaskSummary(
    val id: String,
    val parentId: String? = null,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
    val localThumbnailPath: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val status: TaskStatus,
    val phase: DownloadPhase,
    val progressPercent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val outputUri: String = "",
    val outputName: String = "",
    val outputMimeType: String = "",
    val outputSizeBytes: Long = 0,
    val sidecarBytes: Long = 0,
    val estimatedBytes: Long = 0,
    val partialBytes: Long = 0,
    val outputMissing: Boolean = false,
    val downloadMode: String = "",
    val formatKey: String = "",
    val errorKind: ErrorKind = ErrorKind.NONE,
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

/**
 * Aggregate state for the ongoing notification: exact counts and byte
 * totals over every shown task, plus the primary task the notification
 * acts on. No task list is materialized to build it.
 */
data class ActiveNotificationState(
    val shownCount: Int = 0,
    val activeCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val runningCount: Int = 0,
    val runningDownloadedBytes: Long = 0,
    val runningTotalBytes: Long = 0,
    val runningUnknownTotalCount: Int = 0,
    val runningProgressPercent: Float = 0f,
    val primaryId: String? = null,
    val primaryTitle: String? = null,
    val primaryStatus: String? = null,
    val primaryPhase: String? = null,
    val primaryIncognito: Boolean? = null,
    val primaryDownloadedBytes: Long? = null,
    val primaryTotalBytes: Long? = null,
) {
    companion object {
        fun from(tasks: List<TaskSummary>): ActiveNotificationState {
            val shown = tasks.filter { it.status in TaskStatuses.notification }
            val primary = shown.firstOrNull { it.status == TaskStatus.RUNNING }
                ?: shown.firstOrNull { it.status != TaskStatus.PAUSED }
                ?: shown.firstOrNull()
            val running = shown.filter {
                it.status == TaskStatus.RUNNING || it.status == TaskStatus.PAUSED
            }
            return ActiveNotificationState(
                shownCount = shown.size,
                activeCount = shown.count {
                    it.status in setOf(
                        TaskStatus.QUEUED,
                        TaskStatus.RUNNING,
                        TaskStatus.PROBING,
                        TaskStatus.CANCELING,
                    )
                },
                queuedCount = shown.count { it.status == TaskStatus.QUEUED },
                pausedCount = shown.count { it.status == TaskStatus.PAUSED },
                speedBytesPerSecond = shown.sumOf { it.speedBytesPerSecond },
                etaSeconds = shown.maxOfOrNull { it.etaSeconds } ?: 0L,
                runningCount = running.size,
                runningDownloadedBytes = running.sumOf {
                    it.downloadedBytes.coerceAtMost(it.totalBytes)
                },
                runningTotalBytes = running.sumOf { it.totalBytes },
                runningUnknownTotalCount = running.count { it.totalBytes <= 0 },
                runningProgressPercent =
                    running.maxOfOrNull { it.progressPercent } ?: 0f,
                primaryId = primary?.id,
                primaryTitle = primary?.title,
                primaryStatus = primary?.status?.name,
                primaryPhase = primary?.phase?.name,
                primaryIncognito = primary?.incognito,
                primaryDownloadedBytes = primary?.downloadedBytes,
                primaryTotalBytes = primary?.totalBytes,
            )
        }
    }
}

/** Exact queue/history counts, independent of capped list projections. */
data class TaskListCounts(
    val queue: Int = 0,
    val history: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    /** Exact saved bytes for visible (non-incognito) history. */
    val historySavedBytes: Long = 0,
)

/** Exact storage byte totals over every task. */
data class StorageTotals(
    val downloadedBytes: Long = 0,
    val queuedEstimateBytes: Long = 0,
    /** Bytes already on disk for paused or running downloads. */
    val partialBytes: Long = 0,
    /** Queued tasks whose size is neither known nor estimated. */
    val queuedUnknownCount: Int = 0,
    /** Completed tasks whose published file no longer exists. */
    val missingCount: Int = 0,
    /** Sidecars left behind by missing primary files. */
    val missingSidecarBytes: Long = 0,
)

/** Completed-task fields storage accounting needs, nothing more. */
data class StorageCompletedRow(
    val id: String,
    val title: String = "",
    val url: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val outputSizeBytes: Long = 0,
    val completedAtMillis: Long = 0,
    val sidecarBytes: Long = 0,
    val specJson: String = "",
    val incognito: Boolean = false,
    val outputMissing: Boolean = false,
)

/**
 * Storage projection: exact totals plus only the rows duplicate,
 * retention, and cleanup actions can act on.
 */
data class StorageProjection(
    val totals: StorageTotals = StorageTotals(),
    val duplicateCandidates: List<StorageCompletedRow> = emptyList(),
    val failedIds: List<String> = emptyList(),
    val completedRows: List<StorageCompletedRow> = emptyList(),
    val missingIds: List<String> = emptyList(),
    val visibleFailedIds: List<String> = emptyList(),
)

/** Task detail for the UI: decoded specification, no storage internals. */
data class TaskDetailUi(
    val id: String,
    val parentId: String? = null,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
    val localThumbnailPath: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val spec: DownloadSpec? = null,
    val status: TaskStatus,
    val phase: DownloadPhase,
    val progressPercent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val attemptCount: Int = 0,
    val outputUri: String = "",
    val outputName: String = "",
    val outputMimeType: String = "",
    val outputSizeBytes: Long = 0,
    val errorKind: ErrorKind = ErrorKind.NONE,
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

data class TaskLogUi(
    val id: Long = 0,
    val taskId: String,
    val level: String,
    val message: String,
    val createdAtMillis: Long,
)

/** Cookie profile as shown in the UI; encrypted payload never leaves data. */
data class CookieProfileUi(
    val id: String,
    val label: String,
    val siteKey: String,
    val cookieCount: Int = 0,
    val earliestExpiryMillis: Long = 0,
    val status: String = "unknown",
    val captureMode: String = "snapshot",
    val isDefaultForSite: Boolean = false,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastValidatedAtMillis: Long = 0,
)

/** Template with decrypted arguments and decoded options for the UI. */
data class TemplateUi(
    val id: String,
    val name: String,
    val arguments: String,
    val options: DownloadOptions? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Observed source with decoded options for the UI. */
data class ObservedSourceUi(
    val id: String,
    val label: String,
    val url: String,
    val options: DownloadOptions? = null,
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

/** One SponsorBlock segment, in seconds from the start of the video. */
data class SponsorSegment(
    val startSeconds: Double,
    val endSeconds: Double,
    val category: String,
    val actionType: String = "skip",
)

/** Community replacement title and thumbnail for a video, when trusted. */
data class DeArrowBranding(
    val title: String? = null,
    val thumbnailUrl: String? = null,
)

enum class PotPingResult {
    OK,
    INVALID_URL,
    UNREACHABLE,
    BAD_RESPONSE,
}

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    /** When this release was published; 0 when unknown. */
    val publishedAtMillis: Long = 0,
    /** When the installed version was published; 0 when unknown. */
    val installedPublishedAtMillis: Long = 0,
)

enum class UpdateErrorKind {
    NETWORK,
    HTTP,
    INVALID_ASSET,
    NO_ASSET,
    CHECKSUM,
    PACKAGE,
    BUSY,
}

class UpdateException(
    val kind: UpdateErrorKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

@Serializable
data class CookieRecord(
    val domain: String,
    val includeSubdomains: Boolean = true,
    val path: String = "/",
    val secure: Boolean = true,
    val expiresAtSeconds: Long = 0,
    val name: String,
    val value: String,
    val httpOnly: Boolean = false,
)

data class CookieImportPreview(
    val records: List<CookieRecord>,
    val domains: List<String>,
    val earliestExpiryMillis: Long,
)

enum class EngineState {
    NOT_INITIALIZED,
    INITIALIZING,
    READY,
    UPDATING,
    UPDATE_STUCK,
    FAILED,
}

enum class EngineFreshnessStatus {
    CURRENT,
    UPDATED,
    FAILED,
}

data class EngineFreshnessResult(
    val status: EngineFreshnessStatus,
    val versionBefore: String,
    val versionAfter: String,
    val message: String,
) {
    val canRetryAfterEngineUpdate: Boolean
        get() = status != EngineFreshnessStatus.FAILED
}

class EngineCanceledException : Exception("Download canceled.")

/**
 * A probe exceeded its total deadline and its process was destroyed.
 * Distinct from user cancellation so callers can report a timeout
 * instead of silently returning to idle.
 */
class EngineTimeoutException(
    val deadlineMillis: Long = 0,
) : Exception(
    if (deadlineMillis > 0) {
        "The request timed out after ${deadlineMillis / 1_000} seconds."
    } else {
        "The request timed out."
    },
)

class EngineExecutionException(
    val output: String,
    val exitCode: Int = 1,
    cause: Throwable? = null,
) : Exception(output.lineSequence().lastOrNull { it.isNotBlank() } ?: "Download engine failed.", cause)

/** Provider plugin location and address passed to the engine. */
data class PotProviderInjection(
    val pluginDir: File,
    val baseUrl: String,
) {
    override fun toString(): String = "PotProviderInjection(pluginDir=$pluginDir)"
}
