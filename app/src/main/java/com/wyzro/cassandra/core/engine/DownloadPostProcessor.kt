package com.wyzro.cassandra.core.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.activeIdentityKey
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.LyricsMode
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.redactedMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class MusicPrep(
    val lyrics: LyricsResult? = null,
    val coverFile: File? = null,
)

/** Music metadata, lyrics, cover art, and subtitle burn-in after download. */
internal class DownloadPostProcessor(
    private val appContext: android.content.Context,
    private val lyricsFetcher: LyricsFetcher,
    private val log: suspend (String, String, String, Boolean) -> Unit,
) {
    suspend fun prepareMusic(
        taskId: String,
        spec: DownloadSpec,
        tempDirectory: File,
    ): MusicPrep {
        val options = spec.options
        val wantsLyrics = options.lyricsMode != LyricsMode.OFF &&
            options.mode != DownloadMode.SUBTITLES &&
            options.mode != DownloadMode.CUSTOM
        val wantsCover = options.coverArtUrl.isNotBlank() &&
            options.mode == DownloadMode.AUDIO
        if (spec.incognito || (!wantsLyrics && !wantsCover)) return MusicPrep()
        return withContext(Dispatchers.IO) {
            var lyrics: LyricsResult? = null
            if (wantsLyrics) {
                lyrics = runCatching {
                    lyricsFetcher.fetch(LyricsQuery.fromSpec(spec))
                }.getOrNull()
                if (lyrics != null) {
                    log(
                        taskId,
                        "info",
                        "Lyrics found via ${lyrics.provider}.",
                        spec.incognito,
                    )
                } else {
                    log(
                        taskId,
                        "warning",
                        "Lyrics not found; continuing without them.",
                        spec.incognito,
                    )
                }
            }
            var coverFile: File? = null
            if (wantsCover) {
                coverFile = runCatching {
                    CoverArt.download(options.coverArtUrl, tempDirectory)
                }.getOrNull()
                if (coverFile == null) {
                    log(
                        taskId,
                        "warning",
                        "Cover art could not be fetched; " +
                            "continuing without it.",
                        spec.incognito,
                    )
                }
            }
            MusicPrep(lyrics = lyrics, coverFile = coverFile)
        }
    }

    /**
     * Writes the .lrc sidecar beside the finished media file (so the
     * publisher picks it up with the same base name) and remuxes the
     * custom cover into audio. Failures only log a warning.
     */
    suspend fun applyMusicFiles(
        taskId: String,
        spec: DownloadSpec,
        result: EngineResult,
        music: MusicPrep,
    ) {
        val options = spec.options
        val wantsSidecar = options.lyricsMode == LyricsMode.SIDECAR ||
            options.lyricsMode == LyricsMode.BOTH
        if (!wantsSidecar && music.coverFile == null) return
        withContext(Dispatchers.IO) {
            try {
                val mediaExtensions = setOf(
                    "mp4", "mkv", "webm", "mov", "m4v",
                    "m4a", "mp3", "opus", "ogg", "flac", "wav",
                )
                val primary = result.outputPaths
                    .map { File(it) }
                    .filter {
                        it.isFile && it.length() > 0 &&
                            it.extension.lowercase() in mediaExtensions
                    }
                    .maxByOrNull { it.length() }
                if (primary == null) return@withContext
                if (wantsSidecar) {
                    val sidecarText = music.lyrics?.sidecarText.orEmpty()
                    if (sidecarText.isNotBlank()) {
                        runCatching {
                            File(
                                primary.parentFile,
                                primary.nameWithoutExtension + ".lrc",
                            ).writeText(sidecarText + "\n")
                        }.onFailure {
                            log(
                                taskId,
                                "warning",
                                "Lyrics sidecar could not be written.",
                                spec.incognito,
                            )
                        }
                    }
                }
                val coverFile = music.coverFile
                if (coverFile != null && options.mode == DownloadMode.AUDIO) {
                    val ffmpegPath = File(
                        appContext.applicationInfo.nativeLibraryDir,
                        "libffmpeg.so",
                    ).absolutePath
                    val embedded = runCatching {
                        CoverArt.embed(ffmpegPath, primary, coverFile)
                    }.getOrDefault(false)
                    if (!embedded) {
                        log(
                            taskId,
                            "warning",
                            "Cover art could not be embedded; " +
                                "the audio file is unchanged.",
                            spec.incognito,
                        )
                    }
                }
            } finally {
                music.coverFile?.delete()
            }
        }
    }

    /**
     * Burns the downloaded subtitle track into the video picture
     * before publishing. Failures only log a warning; the original
     * video and subtitle file are published unchanged.
     */
    suspend fun applyBurnSubtitles(
        taskId: String,
        spec: DownloadSpec,
        result: EngineResult,
    ) {
        val options = spec.options
        if (!options.burnSubtitles || options.mode != DownloadMode.VIDEO) return
        withContext(Dispatchers.IO) {
            val picked = BurnSubtitles.pickFiles(result.outputPaths)
            if (picked == null) {
                log(
                    taskId,
                    "warning",
                    "No subtitle track was downloaded, so nothing " +
                        "was burned into the video.",
                    spec.incognito,
                )
                return@withContext
            }
            val (video, subtitle) = picked
            val ffmpegPath = File(
                appContext.applicationInfo.nativeLibraryDir,
                "libffmpeg.so",
            ).absolutePath
            val burned = runCatching {
                BurnSubtitles.burn(ffmpegPath, video, subtitle)
            }.getOrDefault(false)
            if (burned) {
                // The subtitle file was fetched only for burning;
                // drop it unless the user also asked to keep or
                // embed subtitle files.
                if (!options.writeSubtitles && !options.writeAutoSubtitles &&
                    !options.embedSubtitles
                ) {
                    subtitle.delete()
                }
            } else {
                log(
                    taskId,
                    "warning",
                    "Subtitles could not be burned into the video; " +
                        "the original file is unchanged.",
                    spec.incognito,
                )
            }
        }
    }

    /** Returns false when pause/cancel/remove won the race during publish. */
}
