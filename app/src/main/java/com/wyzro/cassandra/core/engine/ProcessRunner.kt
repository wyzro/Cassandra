package com.wyzro.cassandra.core.engine

import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal data class ProcessOutcome(
    val exitCode: Int?,
    val outputTail: String,
    val timedOut: Boolean,
)

/**
 * Runs a short-lived helper process with a hard deadline. Output is
 * drained concurrently into a bounded tail, so a chatty or hung process
 * can neither block on a full pipe nor grow memory without limit.
 * On API 24-25 there is no destroyForcibly, so a process ignoring
 * SIGTERM can outlive the deadline; the outcome still reports the
 * timeout with a null exit code.
 */
internal object ProcessRunner {
    private const val DEFAULT_MAX_OUTPUT_BYTES = 64 * 1024
    private const val POLL_MILLIS = 50L
    private const val DESTROY_GRACE_MILLIS = 2_000L

    fun run(
        command: List<String>,
        timeoutMillis: Long,
        maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    ): ProcessOutcome {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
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
            if (exitCode == null && Build.VERSION.SDK_INT >= 26) {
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
