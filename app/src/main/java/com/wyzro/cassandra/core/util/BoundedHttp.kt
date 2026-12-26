package com.wyzro.cassandra.core.util

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Bounded HTTP response body reads. Callers own connection setup,
 * redirect policy, and status handling; this only caps how much of a
 * body is ever held in memory.
 */
internal object BoundedHttp {
    /**
     * Reads [input] fully, or returns null when it exceeds [maxBytes],
     * when [maxMillis] elapses before the body ends, or when the body
     * is empty and [rejectEmpty] is set. [beforeRead] runs before every
     * read and [onBytes] after every chunk, so callers can enforce
     * cancellation and progress deadlines while bytes arrive; either
     * may throw to abort the read.
     */
    fun readBounded(
        input: InputStream,
        maxBytes: Long,
        maxMillis: Long? = null,
        rejectEmpty: Boolean = false,
        beforeRead: () -> Unit = {},
        onBytes: (Int) -> Unit = {},
    ): ByteArray? {
        val deadlineNanos = maxMillis?.let {
            System.nanoTime() + it * 1_000_000L
        }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            if (deadlineNanos != null && System.nanoTime() > deadlineNanos) {
                return null
            }
            beforeRead()
            val read = input.read(buffer)
            if (read <= 0) break
            onBytes(read)
            if (output.size().toLong() + read > maxBytes) return null
            output.write(buffer, 0, read)
        }
        val bytes = output.toByteArray()
        return if (rejectEmpty && bytes.isEmpty()) null else bytes
    }
}
