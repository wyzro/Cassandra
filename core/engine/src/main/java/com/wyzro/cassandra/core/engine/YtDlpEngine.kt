package com.wyzro.cassandra.core.engine

import android.annotation.SuppressLint
import android.content.Context
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.EngineTimeoutException
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PotProviderInjection
import com.wyzro.cassandra.core.model.ProbeKind
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.probeDeadlineMillis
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
import kotlinx.coroutines.TimeoutCancellationException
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
import kotlinx.coroutines.withTimeout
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

    /**
     * Removes any updated engine binary and restores the version bundled
     * with the app. The library offers no install-a-specific-version or
     * reset call, so this is the only rollback target available.
     */
    fun resetToBundled() {
        throw UnsupportedOperationException("Engine reset is not available.")
    }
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

    @SuppressLint("ApplySharedPref")
    override fun resetToBundled() {
        // The library keeps the updated binary at
        // noBackupFilesDir/<baseName>/<ytdlpDirName>/<ytdlpBin> and only
        // copies the bundled binary there when the file is missing, so
        // deleting the directory and re-running its initializer restores
        // the bundled version. Its recorded version is cleared as well;
        // otherwise version() would keep reporting the removed update.
        val baseDir = File(appContext.noBackupFilesDir, YoutubeDL.baseName)
        val engineDir = File(baseDir, YoutubeDL.ytdlpDirName)
        val canonicalBase = baseDir.canonicalFile
        val canonicalEngine = engineDir.canonicalFile
        check(canonicalEngine.path.startsWith(canonicalBase.path + File.separator)) {
            "Engine directory is outside its expected location."
        }
        if (canonicalEngine.exists()) {
            check(canonicalEngine.deleteRecursively()) {
                "The updated download engine could not be removed."
            }
        }
        YoutubeDL.init_ytdlp(appContext, canonicalEngine)
        appContext.getSharedPreferences(LIBRARY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(LIBRARY_VERSION_KEY)
            .remove(LIBRARY_VERSION_NAME_KEY)
            // commit, not apply: a process death before the async flush
            // would resurrect the removed update's recorded version.
            .commit()
    }

    private companion object {
        // Names used by the library's own version bookkeeping.
        const val LIBRARY_PREFS_NAME = "youtubedl-android"
        const val LIBRARY_VERSION_KEY = "dlpVersion"
        const val LIBRARY_VERSION_NAME_KEY = "dlpVersionName"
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
        if (settings.safeMode) return null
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

    // Last-known-good tracking for engine updates. A version installed by
    // an update stays "pending" until a probe or download succeeds on it;
    // an engine-class failure while it is pending rolls back once to the
    // bundled version (the only rollback target the library allows).
    // Persisted so a process restart cannot lose the pending state.
    private val versionStateLock = Any()
    private var versionStateLoaded = false
    private var pendingVersion: String = ""
    private var knownGoodVersion: String = ""
    private var rolledBackFromVersion: String = ""
    private var rolledBackAtMillis: Long = 0

    private fun loadVersionStateLocked() {
        if (versionStateLoaded) return
        versionStateLoaded = true
        val prefs = appContext?.getSharedPreferences(
            VERSION_STATE_PREFS,
            Context.MODE_PRIVATE,
        ) ?: return
        pendingVersion = prefs.getString(KEY_PENDING_VERSION, "").orEmpty()
        knownGoodVersion = prefs.getString(KEY_KNOWN_GOOD_VERSION, "").orEmpty()
        rolledBackFromVersion = prefs.getString(KEY_ROLLED_BACK_FROM, "").orEmpty()
        rolledBackAtMillis = prefs.getLong(KEY_ROLLED_BACK_AT, 0)
    }

    @SuppressLint("ApplySharedPref")
    private fun persistVersionStateLocked() {
        val prefs = appContext?.getSharedPreferences(
            VERSION_STATE_PREFS,
            Context.MODE_PRIVATE,
        ) ?: return
        prefs.edit()
            .putString(KEY_PENDING_VERSION, pendingVersion)
            .putString(KEY_KNOWN_GOOD_VERSION, knownGoodVersion)
            .putString(KEY_ROLLED_BACK_FROM, rolledBackFromVersion)
            .putLong(KEY_ROLLED_BACK_AT, rolledBackAtMillis)
            // commit, not apply: pending/rollback state must survive a
            // process death right after an update, or a broken engine
            // version would lose its one rollback attempt. Writes are
            // rare (update, first success, rollback), so the disk sync
            // under the lock is acceptable. A failed commit is not
            // surfaced: the in-memory state still governs this process,
            // and failing a successful download over bookkeeping would
            // be worse than the narrow stale-state window.
            .commit()
    }

    /** Version installed by the latest update and not yet proven, if any. */
    fun pendingEngineVersion(): String = synchronized(versionStateLock) {
        loadVersionStateLocked()
        pendingVersion
    }

    /** Version most recently rolled back from, if any. */
    fun rolledBackEngineVersion(): String = synchronized(versionStateLock) {
        loadVersionStateLocked()
        rolledBackFromVersion
    }

    private fun recordPendingVersion(version: String) {
        synchronized(versionStateLock) {
            loadVersionStateLocked()
            if (version.isBlank() || version == knownGoodVersion) return
            pendingVersion = version
            // A fresh install of a previously rolled-back version only
            // happens through an explicit manual update; it earns one
            // new rollback attempt instead of being held forever.
            if (rolledBackFromVersion == version) {
                rolledBackFromVersion = ""
                rolledBackAtMillis = 0
            }
            persistVersionStateLocked()
        }
    }

    private fun recordKnownGoodVersion(version: String) {
        if (version.isBlank()) return
        synchronized(versionStateLock) {
            loadVersionStateLocked()
            if (knownGoodVersion == version && pendingVersion != version) return
            knownGoodVersion = version
            if (pendingVersion == version) pendingVersion = ""
            persistVersionStateLocked()
        }
    }

    private fun rollbackHoldActive(nowMillis: Long): Boolean =
        synchronized(versionStateLock) {
            loadVersionStateLocked()
            rolledBackFromVersion.isNotBlank() &&
                nowMillis - rolledBackAtMillis < ROLLBACK_HOLD_MILLIS
        }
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

    /**
     * Probes one link or listing under a total deadline (see
     * [probeDeadlineMillis]); [timeoutMillis] overrides it for callers
     * such as search that know a shorter budget fits. Expiry destroys
     * the process through the same cancellation watcher downloads use
     * and surfaces as [EngineTimeoutException], never as user
     * cancellation.
     */
    suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File? = null,
        processId: String = "probe-${UUID.randomUUID()}",
        potProvider: PotProviderInjection? = null,
        onLog: ((String) -> Unit)? = null,
        timeoutMillis: Long? = null,
    ): MediaMetadata {
        initialize()
        val arguments = CommandBuilder.probeArguments(
            flatPlaylist = flatPlaylist,
            cookieFile = cookieFile,
            options = options,
            potProvider = potProvider,
        )
        val deadlineMillis = (timeoutMillis ?: probeDeadlineMillis(
            kind = if (flatPlaylist) ProbeKind.PLAYLIST else ProbeKind.SINGLE,
            socketTimeoutSeconds = options.socketTimeoutSeconds,
            sleepRequestsSeconds = options.sleepRequestsSeconds,
        )).coerceIn(1, 1_800_000L)
        val result = try {
            execute(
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
                // The deadline starts once the shared gate permit is
                // held, so queueing behind an engine update does not
                // consume the probe budget or report as a connection
                // problem. Expiry destroys the process through the
                // cancellation watcher; completion still depends on
                // the process actually exiting after destroy.
                deadlineMillis = deadlineMillis,
            )
        } catch (error: TimeoutCancellationException) {
            // A canceled parent (user cancel, worker budget) must stay
            // cancellation; only this probe's own deadline is a timeout.
            if (!currentCoroutineContext().isActive) throw error
            throw EngineTimeoutException(deadlineMillis)
        }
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

    fun toolAvailability(): Map<String, Boolean> {
        val nativeDir = appContext?.applicationInfo?.nativeLibraryDir ?: return emptyMap()
        return mapOf(
            "ffmpeg" to File(nativeDir, "libffmpeg.so").isFile,
            "aria2c" to File(nativeDir, "libaria2c.so").isFile,
        )
    }

    suspend fun update(channel: UpdateChannel): String {
        // A manual update is the user's explicit choice, so it overrides
        // the automatic rollback hold.
        val result = ensureFresh(channel, force = true, overrideRollbackHold = true)
        if (result.status == EngineFreshnessStatus.FAILED) {
            throw IllegalStateException(result.message)
        }
        return result.message
    }

    /**
     * Resets the engine to the version bundled with the app and returns
     * the active version afterwards. Repair path for an updated engine
     * that misbehaves; there is no way to reinstall a specific older
     * updated version.
     */
    suspend fun resetToBundled(): String {
        initialize()
        val permit = gate.acquireExclusive()
        // The blocking reset runs in an engine-owned job: cancelling
        // the caller must not release the exclusive permit while the
        // library thread is still replacing the binary.
        val resetJob = updateScope.async { gateway.resetToBundled() }
        try {
            resetJob.await()
        } catch (error: CancellationException) {
            if (!resetJob.isCompleted) {
                releasePermitWhenUpdateFinishes(
                    resetJob,
                    permit,
                    stuckAfterMillis = CANARY_ROLLBACK_TIMEOUT_MILLIS,
                    graceMillis = UPDATE_STUCK_GRACE_MILLIS,
                )
                throw error
            }
            permit.release()
            throw error
        } catch (error: Exception) {
            permit.release()
            throw error
        }
        permit.release()
        synchronized(versionStateLock) {
            loadVersionStateLocked()
            pendingVersion = ""
            persistVersionStateLocked()
        }
        return version()
    }

    /**
     * Rolls back once when [error] is an engine-class failure on a
     * version installed by the latest update and not yet proven by a
     * successful probe or download. Runs after the shared execution
     * permit is released; the exclusive permit keeps the binary from
     * being replaced under a running process. A rollback that cannot
     * start promptly (other executions still running) is deferred: the
     * pending state is restored and the next engine-class failure
     * retries it.
     */
    private suspend fun rollbackIfPendingFailed(error: EngineExecutionException) {
        val classified = ErrorClassifier.classify(error.output, error.exitCode)
        if (!ErrorClassifier.isEngineClassFailure(classified, error.output)) return
        val activeVersion = version()
        val claimed = synchronized(versionStateLock) {
            loadVersionStateLocked()
            val eligible = pendingVersion.isNotBlank() &&
                pendingVersion == activeVersion &&
                pendingVersion != knownGoodVersion &&
                pendingVersion != BUNDLED_YTDLP_VERSION &&
                rolledBackFromVersion != pendingVersion
            if (!eligible) {
                ""
            } else {
                // Claim before touching the binary so concurrent
                // failures cannot roll back twice.
                val claimedVersion = pendingVersion
                pendingVersion = ""
                persistVersionStateLocked()
                claimedVersion
            }
        }
        if (claimed.isBlank()) return
        fun restorePending() {
            synchronized(versionStateLock) {
                loadVersionStateLocked()
                if (pendingVersion.isBlank()) {
                    pendingVersion = claimed
                    persistVersionStateLocked()
                }
            }
        }
        val permit = try {
            gate.acquireExclusiveOrNull(ROLLBACK_ACQUIRE_TIMEOUT_MILLIS)
        } catch (error: CancellationException) {
            restorePending()
            throw error
        }
        if (permit == null) {
            restorePending()
            return
        }
        try {
            // Once started, the reset finishes even if the caller is
            // canceled; a half-removed engine would break every task.
            val reset = withContext(NonCancellable + Dispatchers.IO) {
                runCatching { gateway.resetToBundled() }
            }
            if (reset.isSuccess) {
                synchronized(versionStateLock) {
                    loadVersionStateLocked()
                    rolledBackFromVersion = claimed
                    rolledBackAtMillis = System.currentTimeMillis()
                    persistVersionStateLocked()
                }
            } else {
                restorePending()
            }
        } finally {
            permit.release()
        }
    }

    suspend fun ensureFresh(
        channel: UpdateChannel,
        force: Boolean = false,
        timeoutMillis: Long = UPDATE_TIMEOUT_MILLIS,
        nowMillis: Long = System.currentTimeMillis(),
        stuckGraceMillis: Long = UPDATE_STUCK_GRACE_MILLIS,
        overrideRollbackHold: Boolean = false,
        canaryTimeoutMillis: Long = CANARY_TIMEOUT_MILLIS,
    ): EngineFreshnessResult {
        initialize()
        val versionBefore = version()
        if (!overrideRollbackHold && rollbackHoldActive(nowMillis)) {
            // The last update was rolled back after an engine-class
            // failure. Automatic checks keep the bundled version instead
            // of reinstalling the version that just failed; a manual
            // update in Settings overrides the hold. CURRENT (not
            // FAILED) so a caller retrying after the failure proceeds on
            // the bundled version.
            return EngineFreshnessResult(
                status = EngineFreshnessStatus.CURRENT,
                versionBefore = versionBefore,
                versionAfter = versionBefore,
                message = "yt-dlp ${rolledBackEngineVersion()} failed after updating and " +
                    "was rolled back. Bundled version $versionBefore is active; " +
                    "update manually in Settings to try again.",
            )
        }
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
        // A canary or rollback job that outlives this call (timeout
        // or cancellation) takes the exclusive permit with it; the
        // permit is released only when that job actually finishes.
        val handoff = PermitHandoff()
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
                    if (versionAfter == versionBefore) {
                        EngineFreshnessResult(
                            status = EngineFreshnessStatus.CURRENT,
                            versionBefore = versionBefore,
                            versionAfter = versionAfter,
                            message = "yt-dlp is already up to date ($versionAfter)",
                        )
                    } else {
                        recordPendingVersion(versionAfter)
                        // A freshly installed version must prove it can
                        // start before any download depends on it. The
                        // canary runs under the exclusive permit, so no
                        // task can race the rollback below.
                        if (runEngineCanary(
                                versionAfter,
                                canaryTimeoutMillis,
                                handoff,
                            )
                        ) {
                            EngineFreshnessResult(
                                status = EngineFreshnessStatus.UPDATED,
                                versionBefore = versionBefore,
                                versionAfter = versionAfter,
                                message = "yt-dlp updated to $versionAfter",
                            )
                        } else {
                            rollbackAfterFailedCanary(
                                versionBefore = versionBefore,
                                badVersion = versionAfter,
                                nowMillis = nowMillis,
                                handoff = handoff,
                            )
                        }
                    }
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
            val detached = handoff.detachedJob
            if (!permitTransferred && detached != null &&
                !detached.isCompleted
            ) {
                // Canary/rollback still running past its timeout or
                // the caller's cancellation: hand the permit to that
                // job instead of freeing the binary under it.
                releasePermitWhenUpdateFinishes(
                    detached,
                    permit,
                    stuckAfterMillis = handoff.stuckAfterMillis,
                    graceMillis = UPDATE_STUCK_GRACE_MILLIS,
                )
            } else if (!permitTransferred) {
                if (_state.value == EngineState.UPDATING) {
                    _state.value = EngineState.READY
                }
                permit.release()
            }
        }
    }

    /** Permit ownership transfer to a job that outlives its caller. */
    private class PermitHandoff {
        var detachedJob: kotlinx.coroutines.Deferred<*>? = null
        var stuckAfterMillis: Long = 0
    }

    /**
     * Bounded start-up check for a just-installed engine: `--version`
     * must exit cleanly and report the installed version. No network,
     * cookies, or user options are involved. A timeout destroys the
     * canary process; the caller still holds the exclusive permit.
     */
    private suspend fun runEngineCanary(
        expectedVersion: String,
        timeoutMillis: Long,
        handoff: PermitHandoff,
    ): Boolean {
        val processId = "canary-${UUID.randomUUID()}"
        val canaryJob = updateScope.async {
            runCatching {
                gateway.execute(
                    EngineCanaryPolicy.CANARY_URL,
                    EngineCanaryPolicy.ARGUMENTS,
                    processId,
                ) { _, _, _ -> }
            }
        }
        val outcome = try {
            withTimeoutOrNull(timeoutMillis.coerceAtLeast(1)) { canaryJob.await() }
        } catch (error: CancellationException) {
            gateway.destroyProcess(processId)
            if (!canaryJob.isCompleted) {
                handoff.detachedJob = canaryJob
                handoff.stuckAfterMillis = CANARY_DESTROY_GRACE_MILLIS
            }
            throw error
        }
        if (outcome == null) {
            gateway.destroyProcess(processId)
            if (!canaryJob.isCompleted) {
                // The destroyed canary may still be unwinding; the
                // rollback below and the permit release must wait
                // for it via the handoff, not race it.
                handoff.detachedJob = canaryJob
                handoff.stuckAfterMillis = CANARY_DESTROY_GRACE_MILLIS
                withContext(NonCancellable) {
                    withTimeoutOrNull(CANARY_DESTROY_GRACE_MILLIS) {
                        runCatching { canaryJob.await() }
                    }
                }
                if (canaryJob.isCompleted) handoff.detachedJob = null
            }
            return false
        }
        val response = outcome.getOrNull() ?: return false
        return EngineCanaryPolicy.isHealthy(
            exitCode = response.exitCode,
            output = response.output,
            expectedVersion = expectedVersion,
        )
    }

    /**
     * Marks [badVersion] as failed and rolls back to the bundled
     * engine. CURRENT (not FAILED) when the rollback lands, so a caller
     * retrying a download proceeds on the bundled version; FAILED only
     * when the bad version is still active. The rollback hold then
     * keeps automatic updates from reinstalling the bad version.
     */
    private suspend fun rollbackAfterFailedCanary(
        versionBefore: String,
        badVersion: String,
        nowMillis: Long,
        handoff: PermitHandoff,
    ): EngineFreshnessResult {
        // A canary process that survived destroy must finish before
        // the binary is replaced under it. If it does not, keep the
        // bad version pending (a later failure retries rollback) and
        // let the handoff hold the permit until it exits.
        val detachedCanary = handoff.detachedJob
        if (detachedCanary != null && !detachedCanary.isCompleted) {
            withContext(NonCancellable) {
                withTimeoutOrNull(CANARY_DESTROY_GRACE_MILLIS) {
                    runCatching { detachedCanary.await() }
                }
            }
            if (!detachedCanary.isCompleted) {
                synchronized(versionStateLock) {
                    loadVersionStateLocked()
                    rolledBackFromVersion = badVersion
                    rolledBackAtMillis = nowMillis
                    persistVersionStateLocked()
                }
                return failedUpdate(
                    versionBefore,
                    version(),
                    "yt-dlp $badVersion failed its start-up check after " +
                        "updating and could not be rolled back yet. " +
                        "Reset the engine in Settings.",
                    nowMillis,
                )
            }
            handoff.detachedJob = null
        }
        val resetJob = updateScope.async { runCatching { gateway.resetToBundled() } }
        val outcome = withContext(NonCancellable) {
            withTimeoutOrNull(CANARY_ROLLBACK_TIMEOUT_MILLIS) { resetJob.await() }
        }
        if (outcome == null) {
            // The reset thread is still running and cannot be
            // interrupted; it takes the exclusive permit with it so
            // no execution starts on a half-replaced binary, and the
            // recorded state reconciles when it lands instead of
            // claiming a rollback that has not happened.
            handoff.detachedJob = resetJob
            handoff.stuckAfterMillis = 0
            updateScope.launch {
                if (resetJob.await().isSuccess) {
                    markVersionRolledBack(badVersion, System.currentTimeMillis())
                }
            }
        }
        val rolledBack = outcome?.isSuccess == true
        if (rolledBack) {
            markVersionRolledBack(badVersion, nowMillis)
        } else {
            // Still active and still pending: a later engine-class
            // failure retries the rollback, and the hold below is
            // recorded so automatic updates do not reinstall it.
            synchronized(versionStateLock) {
                loadVersionStateLocked()
                rolledBackFromVersion = badVersion
                rolledBackAtMillis = nowMillis
                persistVersionStateLocked()
            }
        }
        val activeVersion = version()
        return if (rolledBack) {
            EngineFreshnessResult(
                status = EngineFreshnessStatus.CURRENT,
                versionBefore = versionBefore,
                versionAfter = activeVersion,
                message = "yt-dlp $badVersion failed its start-up check after " +
                    "updating and was rolled back. Bundled version " +
                    "$activeVersion is active.",
            )
        } else {
            failedUpdate(
                versionBefore,
                activeVersion,
                "yt-dlp $badVersion failed its start-up check after updating " +
                    "and could not be rolled back. Reset the engine in Settings.",
                nowMillis,
            )
        }
    }

    private fun markVersionRolledBack(badVersion: String, nowMillis: Long) {
        synchronized(versionStateLock) {
            loadVersionStateLocked()
            if (pendingVersion == badVersion) pendingVersion = ""
            rolledBackFromVersion = badVersion
            rolledBackAtMillis = nowMillis
            persistVersionStateLocked()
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
        deadlineMillis: Long? = null,
    ): EngineResult {
        if (_state.value == EngineState.UPDATE_STUCK) {
            throw EngineExecutionException(
                "The download engine update is stuck. Restart Cassandra and retry.",
            )
        }
        // Shared permit is held for the whole process so an engine update
        // can never replace the binary while yt-dlp is running.
        val permit = gate.acquireShared()
        var failure: EngineExecutionException? = null
        try {
            currentCoroutineContext().ensureActive()
            suspend fun runProcess(): EngineResult = coroutineScope {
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
                        val seenLines = BoundedLineDedupe()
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
            // Probes run under a total deadline that starts here, after
            // the gate permit is held; downloads pass no deadline.
            val result = if (deadlineMillis != null) {
                withTimeout(deadlineMillis) { runProcess() }
            } else {
                runProcess()
            }
            // A successful probe or download proves the active version.
            recordKnownGoodVersion(version())
            return result
        } catch (error: EngineExecutionException) {
            failure = error
            throw error
        } finally {
            withContext(NonCancellable) { permit.release() }
            // Rollback needs the exclusive permit, so it runs only after
            // the shared permit above is released. The original failure
            // still propagates to the caller afterwards.
            failure?.let { rollbackIfPendingFailed(it) }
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
        private const val ROLLBACK_HOLD_MILLIS = 24L * 60 * 60 * 1000
        private const val ROLLBACK_ACQUIRE_TIMEOUT_MILLIS = 30_000L
        private const val CANARY_TIMEOUT_MILLIS = 30_000L
        private const val CANARY_ROLLBACK_TIMEOUT_MILLIS = 30_000L
        private const val CANARY_DESTROY_GRACE_MILLIS = 10_000L
        private const val VERSION_STATE_PREFS = "cassandra-engine-state"
        private const val KEY_PENDING_VERSION = "pending_version"
        private const val KEY_KNOWN_GOOD_VERSION = "known_good_version"
        private const val KEY_ROLLED_BACK_FROM = "rolled_back_from_version"
        private const val KEY_ROLLED_BACK_AT = "rolled_back_at_millis"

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

/**
 * Pure health check for the post-update engine canary. The engine is
 * healthy only when `--version` exits cleanly and reports the version
 * the updater installed (a nightly build may append a build suffix to
 * the same date version). Anything else — a crash signature, a stale
 * version, empty output — fails the canary.
 */
object EngineCanaryPolicy {
    // yt-dlp prints its version and exits before touching the URL; the
    // address is never fetched and carries no user data.
    const val CANARY_URL = "https://example.invalid/"
    val ARGUMENTS: List<String> = listOf("--ignore-config", "--no-colors", "--version")

    private val versionToken = Regex("""\d{4}\.\d{2}\.\d{2}(?:\.\d+)?""")

    fun isHealthy(exitCode: Int, output: String, expectedVersion: String): Boolean {
        if (exitCode != 0) return false
        val expected = expectedVersion.trim().removePrefix("v")
        if (expected.isBlank()) return false
        val reported = versionToken.findAll(output).map { it.value }.toList()
        if (reported.isEmpty()) return false
        return reported.any { candidate ->
            candidate == expected ||
                candidate.startsWith("$expected.") ||
                expected.startsWith("$candidate.")
        }
    }
}

/**
 * Deduplicates streamed engine lines without retaining their text:
 * only a 64-bit hash per line is kept in a primitive table. Past
 * the entry cap lines are emitted without dedupe, so the log stays
 * complete on very long verbose downloads instead of growing heap
 * linearly with unique output; only then can the final output
 * replay duplicate lines that were already streamed.
 */
class BoundedLineDedupe(
    private val maxEntries: Int = MAX_DEDUPE_ENTRIES,
) {
    private var table = LongArray(INITIAL_SLOTS)
    private var size = 0

    /** True when [line] should be emitted (first sighting, or past cap). */
    fun add(line: String): Boolean {
        if (size >= maxEntries) return true
        if (size * 2 >= table.size) grow()
        val hash = lineHash(line)
        var slot = (hash and (table.size - 1).toLong()).toInt()
        while (true) {
            val current = table[slot]
            if (current == EMPTY) {
                table[slot] = hash
                size += 1
                return true
            }
            if (current == hash) return false
            slot = (slot + 1) and (table.size - 1)
        }
    }

    private fun grow() {
        val previous = table
        table = LongArray(previous.size * 2)
        for (hash in previous) {
            if (hash == EMPTY) continue
            var slot = (hash and (table.size - 1).toLong()).toInt()
            while (table[slot] != EMPTY) {
                slot = (slot + 1) and (table.size - 1)
            }
            table[slot] = hash
        }
    }

    private fun lineHash(line: String): Long {
        // FNV-1a 64-bit over UTF-16 code units; never the EMPTY mark.
        var hash = -3750763034362895579L
        for (char in line) {
            hash = hash xor char.code.toLong()
            hash *= 1099511628211L
        }
        return if (hash == EMPTY) hash + 1 else hash
    }

    private companion object {
        const val EMPTY = 0L
        const val INITIAL_SLOTS = 1024
        const val MAX_DEDUPE_ENTRIES = 1_000_000
    }
}
