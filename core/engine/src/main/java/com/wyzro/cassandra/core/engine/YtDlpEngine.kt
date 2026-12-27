package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.PotProviderInjection

import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineState

import android.content.Context
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.isProgrammingError
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Blocking library surface behind [YtDlpEngine]. Every call may block the
 * calling thread until the underlying process or update finishes; coroutine
 * cancellation does not interrupt it. Tests substitute a fake gateway to
 * prove gate ordering deterministically.
 */
interface EngineGateway {
    fun initialize()
    fun version(): String?
    fun update(channel: UpdateChannel)
    fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onProgress: (Float, Long, String) -> Unit,
    ): GatewayResponse
    fun destroyProcess(processId: String): Boolean
}

data class GatewayResponse(
    val exitCode: Int,
    val output: String,
    val elapsedMillis: Long,
)

internal const val MAX_RETAINED_OUTPUT_CHARS = 128 * 1024
internal const val MAX_ERROR_OUTPUT_CHARS = 128 * 1024
private const val MAX_CALLBACK_LINE_CHARS = 16 * 1024

private class YoutubeDlGateway(context: Context) : EngineGateway {
    private val appContext = context.applicationContext

    override fun initialize() {
        YoutubeDL.init(appContext)
        FFmpeg.init(appContext)
        Aria2c.init(appContext)
    }

    override fun version(): String? = runCatching { YoutubeDL.version(appContext) }.getOrNull()

    override fun update(channel: UpdateChannel) {
        val libraryChannel = when (channel) {
            UpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
            UpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
        }
        YoutubeDL.updateYoutubeDL(appContext, libraryChannel)
    }

    override fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onProgress: (Float, Long, String) -> Unit,
    ): GatewayResponse {
        val startedAt = System.currentTimeMillis()
        val request = YoutubeDLRequest(url).apply {
            addCommands(arguments)
        }
        try {
            val response = YoutubeDL.execute(request, processId) { progress, etaSeconds, line ->
                onProgress(progress, etaSeconds, line)
            }
            val output = listOf(response.out.orEmpty(), response.err.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString("\n")
            return GatewayResponse(
                exitCode = response.exitCode,
                output = output,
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
            throw EngineExecutionException(
                output.takeLast(MAX_ERROR_OUTPUT_CHARS),
                cause = error,
            )
        }
    }

    override fun destroyProcess(processId: String): Boolean {
        return runCatching { YoutubeDL.destroyProcessById(processId) }.getOrDefault(false)
    }
}

class YtDlpEngine constructor(
    private val probeParser: ProbeParser,
    private val gateway: EngineGateway,
    private val appContext: Context? = null,
) {
    constructor(context: Context, probeParser: ProbeParser) : this(
        probeParser,
        YoutubeDlGateway(context),
        context.applicationContext,
    )

    /**
     * External PO token provider injection for one execution, resolved
     * from the settings snapshot and the live engine version. Null
     * whenever the provider must not be used; see [PotProviderPolicy].
     */
    fun potProviderInjection(
        settings: AppSettings,
        url: String,
        extractor: String,
        options: DownloadOptions,
        incognito: Boolean,
    ): PotProviderInjection? {
        val context = appContext ?: return null
        return resolvePotProviderInjection(
            context = context,
            settings = settings,
            url = url,
            extractor = extractor,
            options = options,
            incognito = incognito,
            engineVersion = version(),
        )
    }

    private val initMutex = Mutex()
    private val gate = EngineGate()

    // Owns blocking update calls whose caller timed out or was canceled.
    // The exclusive permit is transferred to that job and released only when
    // the library thread actually returns.
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastFailedVersion: String = ""
    private var lastFailedAtMillis: Long = 0
    private val _state = MutableStateFlow(EngineState.NOT_INITIALIZED)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    suspend fun initialize() {
        if (_state.value == EngineState.READY ||
            _state.value == EngineState.UPDATING ||
            _state.value == EngineState.UPDATE_STUCK
        ) return
        initMutex.withLock {
            if (_state.value == EngineState.READY ||
                _state.value == EngineState.UPDATING ||
                _state.value == EngineState.UPDATE_STUCK
            ) return
            _state.value = EngineState.INITIALIZING
            try {
                withContext(Dispatchers.IO) { gateway.initialize() }
                _state.value = EngineState.READY
            } catch (error: CancellationException) {
                _state.value = EngineState.NOT_INITIALIZED
                throw error
            } catch (error: Exception) {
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
        potProvider: PotProviderInjection? = null,
        onLog: ((String) -> Unit)? = null,
    ): MediaMetadata {
        initialize()
        val arguments = CommandBuilder.probeArguments(
            flatPlaylist = flatPlaylist,
            cookieFile = cookieFile,
            options = options,
            potProvider = potProvider,
        )
        val result = execute(
            url,
            arguments,
            processId,
            onLog?.let { log ->
                { line: String ->
                    if (!line.trimStart().startsWith("{")) log(line)
                }
            },
            null,
            retainFullOutput = true,
        )
        return probeParser.parse(result.output, flatPlaylist)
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

    fun cancel(processId: String): Boolean = gateway.destroyProcess(processId)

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
        stuckGraceMillis: Long = UPDATE_STUCK_GRACE_MILLIS,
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
        if (_state.value == EngineState.UPDATE_STUCK) {
            return stuckResult(versionBefore)
        }
        val permit = try {
            gate.acquireExclusive()
        } catch (error: EngineExecutionException) {
            if (_state.value == EngineState.UPDATE_STUCK) {
                return stuckResult(versionBefore)
            }
            throw error
        }
        var permitTransferred = false
        try {
            val currentVersion = version()
            if (!force && !isStale(currentVersion, nowMillis)) {
                return EngineFreshnessResult(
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
                return EngineFreshnessResult(
                    status = EngineFreshnessStatus.FAILED,
                    versionBefore = versionBefore,
                    versionAfter = currentVersion,
                    message = "yt-dlp update failed recently; active version is still $currentVersion.",
                )
            }
            _state.value = EngineState.UPDATING
            // The blocking library update runs in an engine-owned job so a
            // caller timeout or cancellation cannot release the exclusive
            // permit while the library thread is still replacing the binary.
            val updateJob = updateScope.async { gateway.update(channel) }
            val outcome = try {
                withTimeoutOrNull(timeoutMillis) { updateJob.await() }
            } catch (error: CancellationException) {
                permitTransferred = true
                releasePermitWhenUpdateFinishes(
                    updateJob,
                    permit,
                    stuckAfterMillis = timeoutMillis,
                    graceMillis = stuckGraceMillis,
                )
                throw error
            }
            if (outcome == null && !updateJob.isCompleted) {
                permitTransferred = true
                _state.value = EngineState.UPDATE_STUCK
                releasePermitWhenUpdateFinishes(
                    updateJob,
                    permit,
                    stuckAfterMillis = 0,
                    graceMillis = stuckGraceMillis,
                )
                return stuckResult(versionBefore)
            }
            // Surface a library failure that landed exactly at the timeout.
            updateJob.await()
            val versionAfter = version()
            return when {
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
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.isProgrammingError()) throw error
            return failedUpdate(
                versionBefore,
                version(),
                "yt-dlp update failed (${error.message ?: error.javaClass.simpleName}); " +
                    "active version is still ${version()}.",
                nowMillis,
            )
        } finally {
            if (!permitTransferred) {
                if (_state.value == EngineState.UPDATING) {
                    _state.value = EngineState.READY
                }
                permit.release()
            }
        }
    }

    private fun stuckResult(versionBefore: String): EngineFreshnessResult =
        EngineFreshnessResult(
            status = EngineFreshnessStatus.FAILED,
            versionBefore = versionBefore,
            versionAfter = version(),
            message = "yt-dlp update is stuck; restart Cassandra to recover " +
                "the engine. Active version is still ${version()}.",
        )

    private fun releasePermitWhenUpdateFinishes(
        updateJob: kotlinx.coroutines.Deferred<*>,
        permit: EngineGate.Permit,
        stuckAfterMillis: Long,
        graceMillis: Long,
    ) {
        updateScope.launch {
            val finished = withTimeoutOrNull(stuckAfterMillis) {
                runCatching { updateJob.await() }
                true
            }
            if (finished == null && !updateJob.isCompleted) {
                _state.value = EngineState.UPDATE_STUCK
                val finishedInGrace = withTimeoutOrNull(graceMillis) {
                    runCatching { updateJob.await() }
                    true
                }
                if (finishedInGrace == null && !updateJob.isCompleted) {
                    gate.failWaiters(
                        EngineExecutionException(
                            "The download engine update is stuck. " +
                                "Restart Cassandra and retry.",
                        ),
                    )
                    runCatching { updateJob.await() }
                }
            }
            gate.reopen()
            if (_state.value == EngineState.UPDATING ||
                _state.value == EngineState.UPDATE_STUCK
            ) {
                _state.value = EngineState.READY
            }
            permit.release()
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
        return gateway.version()
            ?.trim()
            ?.removePrefix("v")
            ?.takeIf { it.isNotBlank() }
            ?: BUNDLED_YTDLP_VERSION
    }

    private suspend fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onLine: ((String) -> Unit)?,
        onLibraryProgress: ((Float, Long, String) -> Unit)?,
        retainFullOutput: Boolean = false,
    ): EngineResult {
        if (_state.value == EngineState.UPDATE_STUCK) {
            throw EngineExecutionException(
                "The download engine update is stuck. Restart Cassandra and retry.",
            )
        }
        // Shared permit is held for the whole process so an engine update
        // can never replace the binary while yt-dlp is running.
        val permit = gate.acquireShared()
        try {
            currentCoroutineContext().ensureActive()
            return coroutineScope {
                // Coroutine cancellation cannot interrupt the blocking
                // library call, and a completion handler would only run
                // after it returns. A watcher coroutine is canceled
                // immediately with the parent and destroys the process by
                // id so the blocking call can actually end. It starts
                // UNDISPATCHED so it is parked in awaitCancellation
                // before the blocking call starts; a dispatched watcher
                // could lose the race against an immediate cancel and
                // never destroy the process.
                val finished = AtomicBoolean(false)
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!finished.get()) gateway.destroyProcess(processId)
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        val seenLines = mutableSetOf<String>()
                        try {
                            val response = gateway.execute(
                                url,
                                arguments,
                                processId,
                            ) { progress, etaSeconds, rawLine ->
                                val line = rawLine.take(MAX_CALLBACK_LINE_CHARS)
                                if (line.isNotBlank() && seenLines.add(line)) {
                                    onLine?.invoke(line)
                                }
                                onLibraryProgress?.invoke(progress, etaSeconds, line)
                            }
                            // The library callback only surfaces progress
                            // lines; the full stdout/stderr arrives with
                            // the response. Emit every line not already
                            // streamed so the task log is complete,
                            // including the tail on failure.
                            response.output.lineSequence().forEach { raw ->
                                val line = raw.take(MAX_CALLBACK_LINE_CHARS)
                                if (line.isNotBlank() && seenLines.add(line)) {
                                    onLine?.invoke(line)
                                }
                            }
                            if (!isActive) {
                                throw CancellationException("Engine execution was canceled.")
                            }
                            if (response.exitCode != 0) {
                                // The real exit code drives classification;
                                // a non-zero exit is a failure even when
                                // partial output was produced.
                                throw EngineExecutionException(
                                    response.output.takeLast(MAX_ERROR_OUTPUT_CHARS),
                                    exitCode = response.exitCode,
                                )
                            }
                            EngineResult(
                                exitCode = response.exitCode,
                                // Paths are parsed from the full output
                                // first; only a bounded tail is retained.
                                output = if (retainFullOutput) {
                                    response.output
                                } else {
                                    response.output.takeLast(
                                        MAX_RETAINED_OUTPUT_CHARS,
                                    )
                                },
                                outputPaths = parseOutputPaths(response.output),
                                elapsedMillis = response.elapsedMillis,
                            )
                        } catch (error: EngineCanceledException) {
                            // External pause/cancel destroys the process while
                            // this coroutine stays active; coroutine
                            // cancellation must surface as
                            // CancellationException instead.
                            if (!isActive) {
                                throw CancellationException("Engine execution was canceled.")
                            }
                            throw error
                        }
                    }
                } finally {
                    finished.set(true)
                    watcher.cancel()
                }
            }
        } finally {
            withContext(NonCancellable) { permit.release() }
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
        private const val UPDATE_STUCK_GRACE_MILLIS = 60_000L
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
