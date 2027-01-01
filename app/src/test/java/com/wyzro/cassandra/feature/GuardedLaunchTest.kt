package com.wyzro.cassandra.feature

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardedLaunchTest {
    private fun scopeWith(
        uncaught: MutableList<Throwable>,
    ): CoroutineScope = CoroutineScope(
        SupervisorJob() + CoroutineExceptionHandler { _, error ->
            uncaught += error
        },
    )

    @Test
    fun ordinaryFailureIsReportedAndScopeStaysUsable() = runBlocking {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = scopeWith(uncaught)
        val failures = CopyOnWriteArrayList<Throwable>()

        val failed = scope.launchGuarded(onFailure = { failures += it }) {
            throw IOException("disk full")
        }
        failed.join()

        assertFalse(failed.isCancelled)
        assertEquals(listOf("disk full"), failures.map { it.message })
        assertTrue(uncaught.isEmpty())

        // The next action on the same scope still runs.
        var ran = false
        scope.launchGuarded { ran = true }.join()
        assertTrue(ran)
    }

    @Test
    fun successPathIsUnchanged() = runBlocking {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = scopeWith(uncaught)
        var failures = 0
        var result = 0

        val job = scope.launchGuarded(onFailure = { failures += 1 }) {
            result = 42
        }
        job.join()

        assertEquals(42, result)
        assertEquals(0, failures)
        assertFalse(job.isCancelled)
        assertTrue(uncaught.isEmpty())
    }

    @Test
    fun cancellationStillCancelsAndIsNotReported() = runBlocking {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = scopeWith(uncaught)
        var failures = 0

        val thrown = scope.launchGuarded(onFailure = { failures += 1 }) {
            throw CancellationException("cancelled by caller")
        }
        thrown.join()
        assertTrue(thrown.isCancelled)

        val delayed = scope.launchGuarded(onFailure = { failures += 1 }) {
            delay(60_000)
        }
        delayed.cancel()
        delayed.join()
        assertTrue(delayed.isCancelled)

        assertEquals(0, failures)
        assertTrue(uncaught.isEmpty())
    }

    @Test
    fun programmingErrorStillEscapes() = runBlocking {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = scopeWith(uncaught)
        var failures = 0

        val job = scope.launchGuarded(onFailure = { failures += 1 }) {
            throw NullPointerException("bug")
        }
        job.join()

        assertEquals(0, failures)
        assertEquals(listOf("bug"), uncaught.map { it.message })
    }

    @Test
    fun failureReportingCannotCrashTheAction() = runBlocking {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val scope = scopeWith(uncaught)

        val job = scope.launchGuarded(
            onFailure = { throw IOException("message sink unavailable") },
        ) {
            throw IOException("disk full")
        }
        job.join()

        assertFalse(job.isCancelled)
        assertTrue(uncaught.isEmpty())

        // A plain launch on the same scope is unaffected either way.
        var ran = false
        scope.launch { ran = true }.join()
        assertTrue(ran)
    }
}
