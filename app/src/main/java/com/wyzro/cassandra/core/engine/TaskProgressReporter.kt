package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.EngineProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/**
 * Structured progress/log writer for one running task.
 *
 * Engine callbacks only offer values to bounded channels; a single writer
 * coroutine per stream applies them. Progress is conflated and throttled to
 * one write per [progressIntervalMillis] (matching the previous callback
 * behavior), log lines are buffered with drop-oldest backpressure and
 * written in bounded batches instead of an unbounded launch per line. [closeAndJoin] drains both writers before
 * the caller records a terminal state, so no progress or log write can land
 * after completion, pause, or cancel.
 */
internal class TaskProgressReporter(
    private val applyProgress: suspend (EngineProgress) -> Unit,
    private val applyLogs: suspend (List<String>) -> Unit,
    private val progressIntervalMillis: Long = 500,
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
            var lastWrite = 0L
            for (progress in progressChannel) {
                val now = clock()
                if (now - lastWrite >= progressIntervalMillis) {
                    lastWrite = now
                    try {
                        applyProgress(progress)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        // Report and keep writing later updates instead
                        // of crashing or silently stopping progress.
                        onError(error)
                    }
                }
            }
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

    companion object {
        const val LOG_BUFFER_CAPACITY = 512
        const val LOG_BATCH_SIZE = 50
        const val LOG_BATCH_WINDOW_MILLIS = 250L
        const val LOG_CAP_PER_TASK = 2000
    }
}
