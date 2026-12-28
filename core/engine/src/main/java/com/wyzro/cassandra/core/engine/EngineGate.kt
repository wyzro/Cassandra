package com.wyzro.cassandra.core.engine

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fair read/write gate for the yt-dlp binary.
 *
 * Executions hold a shared permit for the whole blocking process. An engine
 * update holds the exclusive permit, so it can neither start while a process
 * is running nor be overtaken by executions that arrive after it queued.
 * Permits are released only by their owner after the blocking library call
 * has actually returned; a coroutine timeout or cancellation never releases
 * a permit early.
 */
class EngineGate {
    enum class Kind { SHARED, EXCLUSIVE }

    private class Waiter(val kind: Kind) {
        val granted = CompletableDeferred<Unit>()
    }

    private val mutex = Mutex()
    private val waiters = ArrayDeque<Waiter>()
    private var activeShared = 0
    private var exclusiveActive = false
    private var closedCause: Throwable? = null

    inner class Permit internal constructor(private val kind: Kind) {
        private val released = AtomicBoolean(false)

        suspend fun release() {
            if (!released.compareAndSet(false, true)) return
            withContext(NonCancellable) {
                mutex.withLock {
                    when (kind) {
                        Kind.SHARED -> activeShared -= 1
                        Kind.EXCLUSIVE -> exclusiveActive = false
                    }
                    grantNextLocked()
                }
            }
        }
    }

    /**
     * Fails every queued waiter and rejects new arrivals until [reopen].
     * Active permits are untouched: a stuck exclusive holder keeps its
     * permit until its blocking call actually returns.
     */
    suspend fun failWaiters(cause: Throwable) {
        mutex.withLock {
            closedCause = cause
            val queued = waiters.toList()
            waiters.clear()
            queued.forEach { it.granted.completeExceptionally(cause) }
        }
    }

    suspend fun reopen() {
        mutex.withLock {
            closedCause = null
            grantNextLocked()
        }
    }

    suspend fun acquireShared(): Permit = acquire(Kind.SHARED)

    suspend fun acquireExclusive(): Permit = acquire(Kind.EXCLUSIVE)

    /**
     * Exclusive permit within [timeoutMillis], or null on timeout.
     * The grant is recorded under the mutex before the waiter wakes,
     * so a grant landing exactly at the deadline is returned here
     * instead of being discarded by an outer timeout wrapper, which
     * would leak the permit. External cancellation still propagates
     * and hands a concurrently granted permit back.
     */
    suspend fun acquireExclusiveOrNull(timeoutMillis: Long): Permit? {
        val waiter = mutex.withLock {
            closedCause?.let { throw it }
            if (canGrantImmediatelyLocked(Kind.EXCLUSIVE)) {
                markActiveLocked(Kind.EXCLUSIVE)
                return Permit(Kind.EXCLUSIVE)
            }
            Waiter(Kind.EXCLUSIVE).also { waiters.addLast(it) }
        }
        val granted = try {
            withTimeoutOrNull(timeoutMillis.coerceAtLeast(1)) {
                waiter.granted.await()
                true
            }
        } catch (error: CancellationException) {
            // External cancellation (the timeout returns null
            // instead of throwing): hand a concurrently granted
            // permit back so it cannot leak, then propagate.
            withContext(NonCancellable) {
                mutex.withLock {
                    if (waiter.granted.isCompleted &&
                        waiter.granted.getCompletionExceptionOrNull() == null
                    ) {
                        exclusiveActive = false
                    } else {
                        waiters.remove(waiter)
                    }
                    grantNextLocked()
                }
            }
            throw error
        }
        if (granted == true) return Permit(Kind.EXCLUSIVE)
        // Timeout: if the grant landed concurrently, ownership is
        // already recorded; return the permit rather than leaking it.
        return withContext(NonCancellable) {
            mutex.withLock {
                if (waiter.granted.isCompleted &&
                    waiter.granted.getCompletionExceptionOrNull() == null
                ) {
                    Permit(Kind.EXCLUSIVE)
                } else {
                    waiters.remove(waiter)
                    grantNextLocked()
                    null
                }
            }
        }
    }

    private suspend fun acquire(kind: Kind): Permit {
        val waiter = mutex.withLock {
            closedCause?.let { throw it }
            if (canGrantImmediatelyLocked(kind)) {
                markActiveLocked(kind)
                return Permit(kind)
            }
            Waiter(kind).also { waiters.addLast(it) }
        }
        try {
            waiter.granted.await()
        } catch (error: CancellationException) {
            // The permit may have been granted concurrently with the
            // cancellation. Ownership was already recorded under the mutex,
            // so hand it back instead of leaking it.
            withContext(NonCancellable) {
                mutex.withLock {
                    if (waiter.granted.isCompleted &&
                        waiter.granted.getCompletionExceptionOrNull() == null
                    ) {
                        when (kind) {
                            Kind.SHARED -> activeShared -= 1
                            Kind.EXCLUSIVE -> exclusiveActive = false
                        }
                    } else {
                        waiters.remove(waiter)
                    }
                    grantNextLocked()
                }
            }
            throw error
        }
        return Permit(kind)
    }

    private fun canGrantImmediatelyLocked(kind: Kind): Boolean {
        if (waiters.isNotEmpty()) return false
        return when (kind) {
            Kind.SHARED -> !exclusiveActive
            Kind.EXCLUSIVE -> activeShared == 0 && !exclusiveActive
        }
    }

    private fun markActiveLocked(kind: Kind) {
        when (kind) {
            Kind.SHARED -> activeShared += 1
            Kind.EXCLUSIVE -> exclusiveActive = true
        }
    }

    private fun grantNextLocked() {
        if (exclusiveActive) return
        val head = waiters.firstOrNull() ?: return
        when (head.kind) {
            Kind.EXCLUSIVE -> {
                if (activeShared > 0) return
                waiters.removeFirst()
                exclusiveActive = true
                head.granted.complete(Unit)
            }
            Kind.SHARED -> {
                while (waiters.firstOrNull()?.kind == Kind.SHARED) {
                    val next = waiters.removeFirst()
                    activeShared += 1
                    next.granted.complete(Unit)
                }
            }
        }
    }
}
