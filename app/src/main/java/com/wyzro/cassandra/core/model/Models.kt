package com.wyzro.cassandra.core.model

import com.wyzro.cassandra.core.security.CustomArgumentsSecretSerializer
import com.wyzro.cassandra.core.security.CustomCommandSecretSerializer
import com.wyzro.cassandra.core.security.ExtractorArgumentsSecretSerializer
import com.wyzro.cassandra.core.security.HttpHeadersSecretSerializer
import com.wyzro.cassandra.core.security.PoTokenSecretSerializer
import com.wyzro.cassandra.core.security.ProxySecretSerializer
import com.wyzro.cassandra.core.security.RefererSecretSerializer
import com.wyzro.cassandra.core.security.SourceAddressSecretSerializer
import com.wyzro.cassandra.core.security.SponsorBlockApiSecretSerializer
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
data class DownloadOptions(
    val mode: DownloadMode = DownloadMode.VIDEO,
    val preset: QualityPreset = QualityPreset.BEST,
    val formatSelector: String = "",
    val formatSort: String = "",
    val mergeOutputFormat: String = "mp4",
    val remuxVideo: String = "",
    val recodeVideo: String = "",
    val audioFormat: String = "m4a",
    val audioQuality: String = "0",
    val audioMultistreams: Boolean = false,
    val writeSubtitles: Boolean = false,
    val writeAutoSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: String = "en.*",
    val subtitleFormat: String = "srt/best",
    val convertSubtitles: String = "",
    val embedMetadata: Boolean = true,
    val embedThumbnail: Boolean = true,
    val embedChapters: Boolean = true,
    val writeThumbnail: Boolean = false,
    val writeDescription: Boolean = false,
    val writeInfoJson: Boolean = false,
    val sponsorBlockMode: SponsorBlockMode = SponsorBlockMode.OFF,
    val sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo,interaction",
    @Serializable(with = SponsorBlockApiSecretSerializer::class)
    val sponsorBlockApi: String = "",
    val downloadSections: String = "",
    val forceKeyframesAtCuts: Boolean = false,
    val splitChapters: Boolean = false,
    val removeChapters: String = "",
    val filenameTemplate: String = "%(title).180B [%(id)s].%(ext)s",
    val restrictFilenames: Boolean = false,
    val trimFilenames: Int = 0,
    val cookieProfileId: String? = null,
    val useAria2c: Boolean = false,
    val aria2cConnections: Int = 4,
    val concurrentFragments: Int = 4,
    val rateLimit: String = "",
    val throttledRate: String = "",
    @Serializable(with = ProxySecretSerializer::class)
    val proxy: String = "",
    val forceIpv4: Boolean = false,
    val forceIpv6: Boolean = false,
    val socketTimeoutSeconds: Int = 30,
    val retries: Int = 10,
    val fragmentRetries: Int = 10,
    val sleepRequestsSeconds: Int = 0,
    val sleepIntervalSeconds: Int = 0,
    val maxSleepIntervalSeconds: Int = 0,
    val matchFilters: String = "",
    val breakMatchFilters: String = "",
    val downloadArchive: Boolean = false,
    val noOverwrites: Boolean = false,
    val continueDownload: Boolean = true,
    @Serializable(with = CustomArgumentsSecretSerializer::class)
    val customArguments: String = "",
    @Serializable(with = CustomCommandSecretSerializer::class)
    val customCommand: String = "",
    @Serializable(with = ExtractorArgumentsSecretSerializer::class)
    val extractorArguments: String = "",
    @Serializable(with = PoTokenSecretSerializer::class)
    val poToken: String = "",
    val jsRuntime: String = "quickjs",
    val impersonate: String = "",
    val userAgent: String = "",
    @Serializable(with = RefererSecretSerializer::class)
    val referer: String = "",
    @Serializable(with = HttpHeadersSecretSerializer::class)
    val httpHeaders: String = "",
    val geoBypassCountry: String = "",
    val ageLimit: Int = 0,
    val liveFromStart: Boolean = false,
    val waitForVideoSeconds: Int = 0,
    val playlistReverse: Boolean = false,
    val playlistRandom: Boolean = false,
    val playlistItems: String = "",
    val maxDownloads: Int = 0,
    val dateAfter: String = "",
    val dateBefore: String = "",
    val minViews: Long = 0,
    val maxViews: Long = 0,
    val matchTitle: String = "",
    val rejectTitle: String = "",
    val breakOnFilter: Boolean = false,
    val skipPlaylistAfterErrors: Int = 0,
    val lazyPlaylist: Boolean = false,
    val breakOnExisting: Boolean = false,
    val writeLinkFormat: String = "",
    val writeComments: Boolean = false,
    val embedInfoJson: Boolean = false,
    val writePlaylistMetafiles: Boolean = false,
    val forceOverwrites: Boolean = false,
    val windowsFilenames: Boolean = false,
    val noMtime: Boolean = false,
    val keepFragments: Boolean = false,
    val minFileSize: String = "",
    val maxFileSize: String = "",
    val preferFreeFormats: Boolean = false,
    val videoMultistreams: Boolean = false,
    val checkFormatsMode: String = "",
    val formatSortForce: Boolean = false,
    val extractorRetries: Int = 3,
    val fileAccessRetries: Int = 3,
    val retrySleep: String = "",
    val httpChunkSize: String = "",
    val abortOnUnavailableFragments: Boolean = false,
    val noCheckCertificates: Boolean = false,
    @Serializable(with = SourceAddressSecretSerializer::class)
    val sourceAddress: String = "",
    val keepVideo: Boolean = false,
    val convertThumbnails: String = "",
    val fixupPolicy: String = "",
    val sponsorBlockChapterTitle: String = "",
    val markWatchedMode: String = "",
    val hlsUseMpegts: Boolean = false,
    val parseMetadata: String = "",
    val replaceMetadataFields: String = "",
    val replaceMetadataRegex: String = "",
    val replaceMetadataReplacement: String = "",
)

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
