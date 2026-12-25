package com.wyzro.cassandra.core.model

import kotlinx.serialization.Serializable
import java.io.File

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
