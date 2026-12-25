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
        val tail = BoundedTail(maxOutputBytes)
        val drain = Thread { drain(process.inputStream, tail) }
        drain.isDaemon = true
        drain.start()
        val deadline = System.currentTimeMillis() + timeoutMillis
        var exitCode = pollExit(process, deadline)
        val timedOut = exitCode == null
        if (timedOut) {
            process.destroy()
            exitCode = pollExit(
                process,
                System.currentTimeMillis() + DESTROY_GRACE_MILLIS,
            )
            if (exitCode == null && Build.VERSION.SDK_INT >= 26) {
                process.destroyForcibly()
                exitCode = pollExit(
                    process,
                    System.currentTimeMillis() + DESTROY_GRACE_MILLIS,
                )
            }
        }
        drain.join(DESTROY_GRACE_MILLIS)
        return ProcessOutcome(
            exitCode = exitCode,
            outputTail = tail.text(),
            timedOut = timedOut,
        )
    }

    private fun pollExit(process: Process, deadlineMillis: Long): Int? {
        while (true) {
            try {
                return process.exitValue()
            } catch (stillRunning: IllegalThreadStateException) {
                val remaining = deadlineMillis - System.currentTimeMillis()
                if (remaining <= 0) return null
                Thread.sleep(minOf(POLL_MILLIS, remaining))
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
            if (bytes.size() > maxBytes) {
                val kept = bytes.toByteArray()
                bytes.reset()
                bytes.write(kept, kept.size - maxBytes, maxBytes)
            }
        }

        @Synchronized
        fun text(): String = bytes.toString(Charsets.UTF_8.name())
    }
}
