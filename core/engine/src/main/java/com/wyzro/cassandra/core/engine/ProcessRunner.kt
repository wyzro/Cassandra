package com.wyzro.cassandra.core.engine

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class ProcessOutcome(
    val exitCode: Int?,
    val outputTail: String,
    val timedOut: Boolean,
)

/**
 * Runs a short-lived helper process with a hard deadline. Output is
 * drained concurrently into a bounded tail, so a chatty or hung process
 * can neither block on a full pipe nor grow memory without limit.
 * A process ignoring SIGTERM is forcibly destroyed after the grace
 * period; if it still has not exited, the outcome reports the timeout
 * with a null exit code.
 */
object ProcessRunner {
    private const val DEFAULT_MAX_OUTPUT_BYTES = 64 * 1024
    private const val POLL_MILLIS = 50L
    private const val DESTROY_GRACE_MILLIS = 2_000L

    fun run(
        command: List<String>,
        timeoutMillis: Long,
        maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    ): ProcessOutcome = runToCompletion(command, timeoutMillis, maxOutputBytes) {}

    /**
     * [run] for coroutine callers: canceling the caller destroys the
     * helper process instead of waiting out its deadline, so pausing a
     * task during a long subtitle burn or cover embed takes effect
     * promptly. Cancellation is rethrown after the process is gone.
     */
    suspend fun runCancellable(
        command: List<String>,
        timeoutMillis: Long,
        maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    ): ProcessOutcome = coroutineScope {
        val running = AtomicReference<Process?>()
        val canceled = AtomicBoolean(false)
        val outcome = async(Dispatchers.IO) {
            runToCompletion(command, timeoutMillis, maxOutputBytes) { process ->
                running.set(process)
                // Cancellation may land before the process exists;
                // destroy it as soon as it starts in that case.
                if (canceled.get()) process.destroy()
            }
        }
        try {
            outcome.await()
        } catch (error: CancellationException) {
            canceled.set(true)
            running.get()?.destroy()
            withContext(NonCancellable) {
                if (withTimeoutOrNull(DESTROY_GRACE_MILLIS) {
                        outcome.await()
                    } == null
                ) {
                    running.get()?.destroyForcibly()
                    withTimeoutOrNull(DESTROY_GRACE_MILLIS) { outcome.await() }
                }
            }
            throw error
        }
    }

    private fun runToCompletion(
        command: List<String>,
        timeoutMillis: Long,
        maxOutputBytes: Int,
        onProcessStarted: (Process) -> Unit,
    ): ProcessOutcome {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        onProcessStarted(process)
        runCatching { process.outputStream.close() }
        val tail = BoundedTail(maxOutputBytes)
        val drain = Thread { drain(process.inputStream, tail) }
        drain.isDaemon = true
        drain.start()
        var interrupted = false
        var exitCode: Int? = null
        try {
            exitCode = pollExit(process, deadlineNanos(timeoutMillis))
        } catch (error: InterruptedException) {
            interrupted = true
        }
        val timedOut = exitCode == null
        if (timedOut) {
            process.destroy()
            exitCode = pollExitQuietly(process, DESTROY_GRACE_MILLIS)
            if (exitCode == null) {
                process.destroyForcibly()
                exitCode = pollExitQuietly(process, DESTROY_GRACE_MILLIS)
            }
        }
        try {
            drain.join(DESTROY_GRACE_MILLIS)
        } catch (error: InterruptedException) {
            interrupted = true
        }
        if (interrupted) Thread.currentThread().interrupt()
        return ProcessOutcome(
            exitCode = exitCode,
            outputTail = tail.text(),
            timedOut = timedOut,
        )
    }

    private fun deadlineNanos(timeoutMillis: Long): Long =
        System.nanoTime() + timeoutMillis * 1_000_000L

    private fun pollExitQuietly(process: Process, timeoutMillis: Long): Int? =
        try {
            pollExit(process, deadlineNanos(timeoutMillis))
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            runCatching { process.exitValue() }.getOrNull()
        }

    private fun pollExit(process: Process, deadlineNanos: Long): Int? {
        while (true) {
            try {
                return process.exitValue()
            } catch (stillRunning: IllegalThreadStateException) {
                val remainingMillis =
                    (deadlineNanos - System.nanoTime()) / 1_000_000L
                if (remainingMillis <= 0) return null
                Thread.sleep(minOf(POLL_MILLIS, remainingMillis))
            }
        }
    }

    private fun drain(input: InputStream, tail: BoundedTail) {
        val buffer = ByteArray(8 * 1024)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) tail.append(buffer, read)
            }
        } catch (ignored: Exception) {
            // The process was destroyed; the retained tail is enough.
        }
    }

    internal class BoundedTail(private val maxBytes: Int) {
        private val bytes = ByteArrayOutputStream()

        @Synchronized
        fun append(source: ByteArray, length: Int) {
            if (maxBytes <= 0) return
            if (length >= maxBytes) {
                bytes.reset()
                bytes.write(source, length - maxBytes, maxBytes)
                return
            }
            bytes.write(source, 0, length)
            if (bytes.size() > maxBytes * 2) {
                val kept = bytes.toByteArray()
                bytes.reset()
                bytes.write(kept, kept.size - maxBytes, maxBytes)
            }
        }

        @Synchronized
        fun text(): String {
            val all = bytes.toByteArray()
            val kept = if (all.size > maxBytes) {
                all.copyOfRange(all.size - maxBytes, all.size)
            } else {
                all
            }
            return String(kept, Charsets.UTF_8)
        }
    }
}
