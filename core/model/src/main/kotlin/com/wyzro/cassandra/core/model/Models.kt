package com.wyzro.cassandra.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadMode {
    VIDEO,
    AUDIO,
    SUBTITLES,
    CUSTOM,
}

@Serializable
enum class QualityPreset {
    BEST,
    P2160,
    P1440,
    P1080,
    P720,
    P480,
    P360,
    DATA_SAVER,
    COMPATIBILITY,
    CUSTOM_FORMAT,
}

@Serializable
enum class CropAspect {
    OFF,
    RATIO_16_9,
    RATIO_9_16,
    RATIO_1_1,
    RATIO_4_3,
}

@Serializable
enum class SponsorBlockMode {
    OFF,
    MARK,
    REMOVE,
}

@Serializable
enum class LyricsMode {
    OFF,
    EMBED,
    SIDECAR,
    BOTH,
}

@Serializable
enum class UpdateChannel {
    STABLE,
    NIGHTLY,
}

/** App self-update channel, separate from the engine [UpdateChannel]. */
@Serializable
enum class AppUpdateChannel {
    STABLE,
    BETA,
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED,
}

@Serializable
enum class TaskStatus {
    DRAFT,
    PROBING,
    READY,
    QUEUED,
    SCHEDULED,
    RUNNING,
    PAUSED,
    CANCELING,
    CANCELED,
    COMPLETED,
    FAILED,
    INTERRUPTED,
}

@Serializable
enum class DownloadPhase {
    QUEUED,
    PROBING,
    DOWNLOADING,
    DOWNLOADING_VIDEO,
    DOWNLOADING_AUDIO,
    DOWNLOADING_FRAGMENTS,
    POST_PROCESSING,
    MERGING,
    EXTRACTING_AUDIO,
    EMBEDDING,
    PUBLISHING,
    COMPLETED,
    FAILED,
}

@Serializable
enum class ErrorKind {
    NONE,
    NETWORK,
    RATE_LIMITED,
    FORBIDDEN,
    FORMAT_UNAVAILABLE,
    AUTH_REQUIRED,
    COOKIE_INVALID,
    BOT_CHECK,
    PO_TOKEN_REQUIRED,
    JS_RUNTIME,
    EXTRACTOR,
    STORAGE,
    PERMISSION,
    UNSUPPORTED,
    DRM,
    POST_PROCESSING,
    CANCELED,
    UNKNOWN,
}

@Serializable
data class DownloadSpec(
    val url: String,
    val title: String = "",
    val thumbnailUrl: String = "",
    val extractor: String = "",
    val mediaId: String = "",
    val uploader: String = "",
    val durationSeconds: Long = 0,
    val playlistId: String = "",
    val playlistTitle: String = "",
    val playlistIndex: Int = 0,
    val options: DownloadOptions = DownloadOptions(),
    val destinationUri: String = "",
    val incognito: Boolean = false,
    /** Preview size estimate at enqueue time; 0 when unknown. */
    val estimatedBytes: Long = 0,
    /**
     * Provider-fallback stages already used for this task (stage
     * names only). Persisted so the fallback bound holds across
     * restarts and automatic retries; a manual resume clears it.
     */
    val fallbackStages: List<String> = emptyList(),
)

/**
 * The form of an incognito spec that may be persisted. Identifying metadata
 * is never stored; the URL is kept only while the task can still run or
 * resume and is removed once the task reaches a terminal status.
 */
fun DownloadSpec.scrubbedForIncognito(terminal: Boolean = false): DownloadSpec {
    if (!incognito) return this
    return copy(
        url = if (terminal) "" else url,
        title = "",
        thumbnailUrl = "",
        extractor = "",
        mediaId = "",
        uploader = "",
        playlistId = "",
        playlistTitle = "",
        playlistIndex = 0,
        estimatedBytes = 0,
    )
}

/**
 * The single definition of every task-status grouping. Database queries,
 * queue logic, notifications, and UI must derive their status sets from
 * here instead of repeating string literals, so a new status is classified
 * in exactly one place.
 */
object TaskStatuses {
    /** Finished work; shown in history and eligible for cleanup. */
    val terminal: Set<TaskStatus> = setOf(
        TaskStatus.COMPLETED,
        TaskStatus.CANCELED,
        TaskStatus.FAILED,
    )

    /** Work the queue still owes the user; drives the active badge. */
    val active: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
        TaskStatus.SCHEDULED,
        TaskStatus.CANCELING,
    )

    /** Everything shown in the queue tab, including resumable work. */
    val queue: Set<TaskStatus> = active + setOf(
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
    )

    /** Statuses summarized by the ongoing notification. */
    val notification: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
        TaskStatus.CANCELING,
        TaskStatus.PAUSED,
    )

    /** Most recent finished or resumable work on the home screen. */
    val recent: Set<TaskStatus> = setOf(
        TaskStatus.COMPLETED,
        TaskStatus.FAILED,
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
    )

    /** Tasks whose temporary files storage accounting must consider. */
    val storage: Set<TaskStatus> = terminal + setOf(
        TaskStatus.QUEUED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
        TaskStatus.SCHEDULED,
        TaskStatus.PAUSED,
    )

    /** Temporary directories cleanup must never delete. */
    val protectedFromCleanup: Set<TaskStatus> = queue

    val pausable: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.SCHEDULED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
    )

    val resumable: Set<TaskStatus> = setOf(
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
        TaskStatus.SCHEDULED,
        TaskStatus.FAILED,
        TaskStatus.CANCELED,
        TaskStatus.READY,
    )

    val cancelable: Set<TaskStatus> = setOf(
        TaskStatus.QUEUED,
        TaskStatus.SCHEDULED,
        TaskStatus.RUNNING,
        TaskStatus.PROBING,
        TaskStatus.PAUSED,
        TaskStatus.INTERRUPTED,
        TaskStatus.CANCELING,
    )

    /** Non-terminal statuses that hold the unique active identity. */
    val holdsActiveIdentity: Set<TaskStatus> =
        TaskStatus.entries.toSet() - terminal

    fun names(statuses: Set<TaskStatus>): List<String> = statuses.map { it.name }

    fun parse(status: String): TaskStatus? =
        TaskStatus.entries.firstOrNull { it.name == status }

    fun parsePhase(phase: String): DownloadPhase =
        DownloadPhase.entries.firstOrNull { it.name == phase } ?: DownloadPhase.QUEUED

    fun parseErrorKind(kind: String): ErrorKind =
        ErrorKind.entries.firstOrNull { it.name == kind } ?: ErrorKind.UNKNOWN
}

val terminalTaskStatuses: Set<TaskStatus> = TaskStatuses.terminal

/** Why a queued task cannot run yet; shown to the user in the queue. */
enum class QueueBlockReason {
    NO_NETWORK,
    WAITING_FOR_WIFI,
    METERED_NETWORK,
    WAITING_FOR_CHARGING,
    SCHEDULED,
    LOW_BATTERY,
    THERMAL,
    INSUFFICIENT_STORAGE,
    DESTINATION_UNAVAILABLE,
}

@Serializable
data class MediaFormat(
    val formatId: String,
    val extension: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val videoBitrateKbps: Double = 0.0,
    val audioBitrateKbps: Double = 0.0,
    val totalBitrateKbps: Double = 0.0,
    val fileSizeBytes: Long = 0,
    val approximateFileSizeBytes: Long = 0,
    val language: String = "",
    val formatNote: String = "",
    val protocol: String = "",
    val dynamicRange: String = "",
    val audioChannels: Int = 0,
    val sampleRate: Int = 0,
) {
    val isVideo: Boolean get() = videoCodec.isNotBlank() && videoCodec != "none"
    val isAudio: Boolean get() = audioCodec.isNotBlank() && audioCodec != "none"
    val estimatedSizeBytes: Long get() = if (fileSizeBytes > 0) fileSizeBytes else approximateFileSizeBytes
}

@Serializable
data class SubtitleTrack(
    val language: String,
    val name: String = "",
    val formats: List<String> = emptyList(),
    val automatic: Boolean = false,
)

@Serializable
data class Chapter(
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double,
)

@Serializable
data class PlaylistEntry(
    val id: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String = "",
    val durationSeconds: Long = 0,
    val uploader: String = "",
    val index: Int = 0,
)

@Serializable
data class MediaMetadata(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val thumbnailUrl: String = "",
    val uploader: String = "",
    val channel: String = "",
    val extractor: String = "",
    val extractorKey: String = "",
    val webpageUrl: String = "",
    val durationSeconds: Long = 0,
    val uploadDate: String = "",
    val viewCount: Long = 0,
    val likeCount: Long = 0,
    val isLive: Boolean = false,
    val wasLive: Boolean = false,
    val availability: String = "",
    val formats: List<MediaFormat> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    val playlistTitle: String = "",
    val playlistId: String = "",
    val playlistEntries: List<PlaylistEntry> = emptyList(),
    val fetchedAtMillis: Long = 0,
) {
    val isPlaylist: Boolean get() = playlistEntries.isNotEmpty()
}

data class EngineProgress(
    val phase: DownloadPhase = DownloadPhase.DOWNLOADING,
    val percent: Float = 0f,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val etaSeconds: Long = 0,
    val message: String = "",
)

data class EngineResult(
    val exitCode: Int,
    val output: String,
    val outputPaths: List<String>,
    val elapsedMillis: Long,
)

data class ClassifiedError(
    val kind: ErrorKind,
    val message: String,
    val technicalDetail: String = "",
    val retryable: Boolean = false,
    val needsCookies: Boolean = false,
    val needsEngineUpdate: Boolean = false,
)
