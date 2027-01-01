package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.EngineProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Structured progress/log writer for one running task.
 *
 * Engine callbacks only offer values to bounded channels; a single writer
 * coroutine per stream applies them. Progress is conflated and throttled to
 * one write per [progressIntervalMillis]; a phase change writes ahead of
 * the throttle once [PHASE_CHANGE_INTERVAL_MILLIS] has passed since the
 * last write attempt, so a state transition after a quiet period lands at
 * once while alternating phases cannot write faster than that bound. A
 * phase change inside the bound stays pending and lands with the throttle.
 * A value identical to the last written one is skipped except for a
 * heartbeat rewrite every [duplicateHeartbeatMillis] since the last
 * successful write, which keeps the row's update time fresh enough for
 * stuck detection without a database write per repeated line.
 * Log lines are buffered with drop-oldest backpressure and
 * written in bounded batches instead of an unbounded launch per line. [closeAndJoin] drains both writers before
 * the caller records a terminal state, so no progress or log write can land
 * after completion, pause, or cancel.
 */
class TaskProgressReporter(
    private val applyProgress: suspend (EngineProgress) -> Unit,
    private val applyLogs: suspend (List<String>) -> Unit,
    private val progressIntervalMillis: Long = PROGRESS_INTERVAL_MILLIS,
    private val duplicateHeartbeatMillis: Long = 60_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logBatchSize: Int = LOG_BATCH_SIZE,
    private val logBatchWindowMillis: Long = LOG_BATCH_WINDOW_MILLIS,
    private val onError: (Throwable) -> Unit = {},
) {
    private val progressChannel = Channel<EngineProgress>(Channel.CONFLATED)
    private val logChannel = Channel<String>(LOG_BUFFER_CAPACITY)
    private var progressJob: Job? = null
    private var logJob: Job? = null

    fun start(scope: CoroutineScope) {
        progressJob = scope.launch {
            // Attempts bound the write cadence, including failed ones, so
            // a failing write cannot retry on every engine line. Only a
            // successful write starts the duplicate heartbeat window.
            var lastWriteAttempt = clock() - progressIntervalMillis
            var lastSuccessfulWrite = clock() - duplicateHeartbeatMillis
            var lastWritten: EngineProgress? = null
            var pending: EngineProgress? = null
            suspend fun flush(progress: EngineProgress) {
                val previous = lastWritten
                if (previous != null && progress.samePersistedValues(previous) &&
                    clock() - lastSuccessfulWrite < duplicateHeartbeatMillis
                ) {
                    return
                }
                val attemptTime = clock()
                lastWriteAttempt = attemptTime
                try {
                    applyProgress(progress)
                    lastWritten = progress
                    lastSuccessfulWrite = attemptTime
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // Report and keep writing later updates instead
                    // of crashing or silently stopping progress.
                    onError(error)
                }
            }
            while (true) {
                val waitMillis = pending?.let {
                    progressIntervalMillis - (clock() - lastWriteAttempt)
                }
                val progress = try {
                    if (waitMillis == null) {
                        progressChannel.receive()
                    } else if (waitMillis <= 0) {
                        null
                    } else {
                        withTimeoutOrNull(waitMillis) { progressChannel.receive() }
                    }
                } catch (_: ClosedReceiveChannelException) {
                    break
                }
                if (progress == null) {
                    // The throttle window elapsed with no newer value:
                    // write the latest one instead of dropping it, so
                    // the UI never sits on a stale percent.
                    pending?.let { flush(it) }
                    pending = null
                } else if (clock() - lastWriteAttempt >= progressIntervalMillis ||
                    (lastWritten != null && progress.phase != lastWritten?.phase &&
                        clock() - lastWriteAttempt >= PHASE_CHANGE_INTERVAL_MILLIS)
                ) {
                    pending = null
                    flush(progress)
                } else {
                    pending = progress
                }
            }
            pending?.let { flush(it) }
        }
        logJob = scope.launch {
            // Batch log lines: at most one insert per window (or per full
            // batch), never one coroutine/insert per engine line.
            while (true) {
                val first = try {
                    logChannel.receive()
                } catch (_: ClosedReceiveChannelException) {
                    break
                }
                val batch = mutableListOf(first)
                val deadline = clock() + logBatchWindowMillis
                while (batch.size < logBatchSize) {
                    val queued = logChannel.tryReceive().getOrNull()
                    if (queued != null) {
                        batch += queued
                        continue
                    }
                    val remaining = deadline - clock()
                    if (remaining <= 0) break
                    val next = try {
                        withTimeoutOrNull(remaining) { logChannel.receive() }
                    } catch (_: ClosedReceiveChannelException) {
                        null
                    } ?: break
                    batch += next
                }
                try {
                    applyLogs(batch)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    onError(error)
                }
            }
        }
    }

    fun onProgress(progress: EngineProgress) {
        progressChannel.trySend(progress)
    }

    fun onLog(line: String) {
        if (logChannel.trySend(line).isFailure) {
            // Buffer full: drop the oldest queued line to keep the newest
            // engine output, which is what error classification shows.
            logChannel.tryReceive()
            logChannel.trySend(line)
        }
    }

    suspend fun closeAndJoin() {
        progressChannel.close()
        logChannel.close()
        progressJob?.join()
        logJob?.join()
    }

    // The message is display text derived from the phase; every field
    // the progress write persists decides whether a repeat is a no-op.
    private fun EngineProgress.samePersistedValues(other: EngineProgress): Boolean =
        phase == other.phase &&
            percent == other.percent &&
            downloadedBytes == other.downloadedBytes &&
            totalBytes == other.totalBytes &&
            speedBytesPerSecond == other.speedBytesPerSecond &&
            etaSeconds == other.etaSeconds

    companion object {
        const val PROGRESS_INTERVAL_MILLIS = 2_000L
        const val PHASE_CHANGE_INTERVAL_MILLIS = 500L
        const val LOG_BUFFER_CAPACITY = 512
        const val LOG_BATCH_SIZE = 50
        const val LOG_BATCH_WINDOW_MILLIS = 250L
        const val LOG_CAP_PER_TASK = 5000
    }
}
