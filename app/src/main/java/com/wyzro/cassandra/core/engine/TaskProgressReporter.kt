package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.EngineProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Structured progress/log writer for one running task.
 *
 * Engine callbacks only offer values to bounded channels; a single writer
 * coroutine per stream applies them. Progress is conflated and throttled to
 * one write per [progressIntervalMillis] (matching the previous callback
 * behavior), log lines are buffered with drop-oldest backpressure instead of
 * an unbounded launch per line. [closeAndJoin] drains both writers before
 * the caller records a terminal state, so no progress or log write can land
 * after completion, pause, or cancel.
 */
internal class TaskProgressReporter(
    private val applyProgress: suspend (EngineProgress) -> Unit,
    private val applyLog: suspend (String) -> Unit,
    private val progressIntervalMillis: Long = 500,
    private val clock: () -> Long = System::currentTimeMillis,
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
                    applyProgress(progress)
                }
            }
        }
        logJob = scope.launch {
            for (line in logChannel) {
                applyLog(line)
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

    private companion object {
        const val LOG_BUFFER_CAPACITY = 512
    }
}
