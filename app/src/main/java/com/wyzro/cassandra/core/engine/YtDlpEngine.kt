package com.wyzro.cassandra.core.engine

import android.content.Context
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.UpdateChannel
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

enum class EngineState {
    NOT_INITIALIZED,
    INITIALIZING,
    READY,
    UPDATING,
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

class YtDlpEngine(
    context: Context,
    private val probeParser: ProbeParser,
) {
    private val appContext = context.applicationContext
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private var lastFailedVersion: String = ""
    private var lastFailedAtMillis: Long = 0
    private val _state = MutableStateFlow(EngineState.NOT_INITIALIZED)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    suspend fun initialize() {
        if (_state.value == EngineState.READY || _state.value == EngineState.UPDATING) return
        initMutex.withLock {
            if (_state.value == EngineState.READY || _state.value == EngineState.UPDATING) return
            _state.value = EngineState.INITIALIZING
            try {
                withContext(Dispatchers.IO) {
                    YoutubeDL.init(appContext)
                    FFmpeg.init(appContext)
                    Aria2c.init(appContext)
                }
                _state.value = EngineState.READY
            } catch (error: Throwable) {
                _state.value = EngineState.FAILED
                throw error
            }
        }
    }

    suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File? = null,
        processId: String = "probe-${UUID.randomUUID()}",
    ): MediaMetadata {
        initialize()
        val arguments = CommandBuilder.probeArguments(
            flatPlaylist = flatPlaylist,
            cookieFile = cookieFile,
            options = options,
        )
        val result = execute(url, arguments, processId, null, null)
        return probeParser.parse(result.output)
    }

    suspend fun download(
        spec: DownloadSpec,
        processId: String,
        context: CommandContext,
        onProgress: (EngineProgress) -> Unit,
        onLog: (String) -> Unit,
    ): EngineResult {
        initialize()
        val arguments = CommandBuilder.downloadArguments(spec, context)
        var progress = EngineProgress()
        return execute(
            url = spec.url,
            arguments = arguments,
            processId = processId,
            onLine = { line ->
                onLog(line)
                ProgressParser.parse(line, progress)?.let { parsed ->
                    progress = parsed
                    onProgress(parsed)
                }
            },
            onLibraryProgress = { percent, etaSeconds, line ->
                if (percent >= 0f) {
                    progress = progress.copy(
                        percent = percent.coerceIn(0f, 100f),
                        etaSeconds = etaSeconds.coerceAtLeast(0),
                    )
                    onProgress(progress)
                }
                if (line.isNotBlank()) {
                    ProgressParser.parse(line, progress)?.let { parsed ->
                        progress = parsed
                        onProgress(parsed)
                    }
                }
            },
        )
    }

    fun cancel(processId: String): Boolean {
        return runCatching { YoutubeDL.destroyProcessById(processId) }.getOrDefault(false)
    }

    suspend fun update(channel: UpdateChannel): String {
        val result = ensureFresh(channel, force = true)
        if (result.status == EngineFreshnessStatus.FAILED) {
            throw IllegalStateException(result.message)
        }
        return result.message
    }

    suspend fun ensureFresh(
        channel: UpdateChannel,
        force: Boolean = false,
        timeoutMillis: Long = UPDATE_TIMEOUT_MILLIS,
        nowMillis: Long = System.currentTimeMillis(),
    ): EngineFreshnessResult {
        initialize()
        val versionBefore = version()
        if (!force && !isStale(versionBefore, nowMillis)) {
            return EngineFreshnessResult(
                status = EngineFreshnessStatus.CURRENT,
                versionBefore = versionBefore,
                versionAfter = versionBefore,
                message = "yt-dlp is up to date ($versionBefore)",
            )
        }
        return updateMutex.withLock {
            val currentVersion = version()
            if (!force && !isStale(currentVersion, nowMillis)) {
                return@withLock EngineFreshnessResult(
                    status = EngineFreshnessStatus.CURRENT,
                    versionBefore = versionBefore,
                    versionAfter = currentVersion,
                    message = "yt-dlp is up to date ($currentVersion)",
                )
            }
            if (!shouldAttemptUpdate(
                    version = currentVersion,
                    force = force,
                    lastFailedVersion = lastFailedVersion,
                    lastFailedAtMillis = lastFailedAtMillis,
                    nowMillis = nowMillis,
                )
            ) {
                return@withLock EngineFreshnessResult(
                    status = EngineFreshnessStatus.FAILED,
                    versionBefore = versionBefore,
                    versionAfter = currentVersion,
                    message = "yt-dlp update failed recently; active version is still $currentVersion.",
                )
            }
            _state.value = EngineState.UPDATING
            try {
                val status = withTimeoutOrNull(timeoutMillis) {
                    withContext(Dispatchers.IO) {
                        val libraryChannel = when (channel) {
                            UpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
                            UpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
                        }
                        YoutubeDL.updateYoutubeDL(appContext, libraryChannel)
                    }
                }
                val versionAfter = version()
                when {
                    status == null -> failedUpdate(
                        versionBefore,
                        versionAfter,
                        "yt-dlp update timed out; active version is still $versionAfter.",
                        nowMillis,
                    )
                    isStale(versionAfter, nowMillis) -> failedUpdate(
                        versionBefore,
                        versionAfter,
                        "yt-dlp updater finished but active version is still $versionAfter. " +
                            "Check the connection and update the engine in Settings.",
                        nowMillis,
                    )
                    else -> {
                        lastFailedVersion = ""
                        lastFailedAtMillis = 0
                        EngineFreshnessResult(
                            status = if (versionAfter == versionBefore) {
                                EngineFreshnessStatus.CURRENT
                            } else {
                                EngineFreshnessStatus.UPDATED
                            },
                            versionBefore = versionBefore,
                            versionAfter = versionAfter,
                            message = if (versionAfter == versionBefore) {
                                "yt-dlp is already up to date ($versionAfter)"
                            } else {
                                "yt-dlp updated to $versionAfter"
                            },
                        )
                    }
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                failedUpdate(
                    versionBefore,
                    version(),
                    "yt-dlp update failed (${error.message ?: error.javaClass.simpleName}); " +
                        "active version is still ${version()}.",
                    nowMillis,
                )
            } finally {
                if (_state.value == EngineState.UPDATING) {
                    _state.value = EngineState.READY
                }
            }
        }
    }

    private fun failedUpdate(
        versionBefore: String,
        versionAfter: String,
        message: String,
        nowMillis: Long,
    ): EngineFreshnessResult {
        lastFailedVersion = versionAfter
        lastFailedAtMillis = nowMillis
        return EngineFreshnessResult(
            status = EngineFreshnessStatus.FAILED,
            versionBefore = versionBefore,
            versionAfter = versionAfter,
            message = message,
        )
    }

    fun version(): String {
        return runCatching { YoutubeDL.version(appContext) }
            .getOrNull()
            ?.trim()
            ?.removePrefix("v")
            ?.takeIf { it.isNotBlank() }
            ?: BUNDLED_YTDLP_VERSION
    }

    fun versionName(): String {
        return runCatching { YoutubeDL.versionName(appContext) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: BUNDLED_YTDLP_VERSION
    }

    private suspend fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onLine: ((String) -> Unit)?,
        onLibraryProgress: ((Float, Long, String) -> Unit)?,
    ): EngineResult {
        // Never execute yt-dlp while its binary is being replaced.
        updateMutex.withLock { }
        return withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val request = YoutubeDLRequest(url).apply {
            addCommands(arguments)
        }
        try {
            val response = YoutubeDL.execute(request, processId) { progress, etaSeconds, line ->
                if (line.isNotBlank()) onLine?.invoke(line)
                onLibraryProgress?.invoke(progress, etaSeconds, line)
            }
            val output = listOf(response.out.orEmpty(), response.err.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString("\n")
            EngineResult(
                exitCode = response.exitCode,
                output = output,
                outputPaths = parseOutputPaths(output),
                elapsedMillis = response.elapsedTime.takeIf { it > 0 }
                    ?: (System.currentTimeMillis() - startedAt),
            )
        } catch (error: YoutubeDL.CanceledException) {
            throw EngineCanceledException()
        } catch (error: YoutubeDLException) {
            val output = error.message.orEmpty()
            if (output.contains("canceled", ignoreCase = true) ||
                output.contains("cancelled", ignoreCase = true)
            ) {
                throw EngineCanceledException()
            }
            throw EngineExecutionException(output, cause = error)
        }
        }
    }

    private fun parseOutputPaths(output: String): List<String> {
        return output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith(CommandBuilder.FILE_PREFIX) }
            .map { it.removePrefix(CommandBuilder.FILE_PREFIX).trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }

    companion object {
        const val BUNDLED_YTDLP_VERSION = "2025.11.12"
        private const val STALE_AFTER_MILLIS = 60L * 24 * 60 * 60 * 1000
        private const val UPDATE_TIMEOUT_MILLIS = 120_000L
        private const val UPDATE_FAILURE_COOLDOWN_MILLIS = 15L * 60 * 1000

        fun shouldAttemptUpdate(
            version: String,
            force: Boolean,
            lastFailedVersion: String,
            lastFailedAtMillis: Long,
            nowMillis: Long,
        ): Boolean {
            if (force) return true
            if (!isStale(version, nowMillis)) return false
            return version != lastFailedVersion ||
                nowMillis - lastFailedAtMillis >= UPDATE_FAILURE_COOLDOWN_MILLIS
        }

        fun isStale(version: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
            val parts = version.trim().split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
            if (parts.size < 3) return false
            val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(parts[0], parts[1] - 1, parts[2])
            }
            return nowMillis - calendar.timeInMillis > STALE_AFTER_MILLIS
        }
    }
}
