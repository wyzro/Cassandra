package com.wyzro.cassandra.core.model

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

/** Task detail for the UI: decoded specification, no storage internals. */
data class TaskDetailUi(
    val id: String,
    val parentId: String? = null,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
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
