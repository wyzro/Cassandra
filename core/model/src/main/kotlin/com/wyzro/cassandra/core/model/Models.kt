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
enum class SponsorBlockMode {
    OFF,
    MARK,
    REMOVE,
}

@Serializable
enum class UpdateChannel {
    STABLE,
    NIGHTLY,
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
    )
}

val terminalTaskStatuses: Set<TaskStatus> = setOf(
    TaskStatus.COMPLETED,
    TaskStatus.CANCELED,
    TaskStatus.FAILED,
)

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
