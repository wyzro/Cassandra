package com.wyzro.cassandra.feature

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.util.isProgrammingError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Launches a fire-and-forget UI action that cannot crash the app on an
 * ordinary failure.
 *
 * A plain [launch] in a supervisor scope sends every uncaught exception
 * to the platform handler, so a storage or network failure inside a
 * button action would kill the process instead of failing that action.
 * Here a non-programming [Exception] is reported through [onFailure]
 * and the scope stays usable for the next action. Cancellation is
 * always rethrown so structured concurrency keeps working, and
 * programming errors (see `isProgrammingError`) still escape: masking
 * a bug as a transient failure would hide it. [Error]s such as
 * [OutOfMemoryError] are not caught either.
 *
 * Reporting must not become a second crash path, so a non-programming
 * exception thrown by [onFailure] itself is dropped.
 */
@Suppress("TooGenericExceptionCaught")
fun CoroutineScope.launchGuarded(
    onFailure: (Throwable) -> Unit = {},
    block: suspend CoroutineScope.() -> Unit,
): Job = launch {
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        if (error.isProgrammingError()) throw error
        try {
            onFailure(error)
        } catch (reportError: Exception) {
            if (reportError.isProgrammingError()) throw reportError
        }
    }
}

/** [launchGuarded] reporting failures as a generic retryable message. */
fun CoroutineScope.launchGuarded(
    messages: MessageSink,
    block: suspend CoroutineScope.() -> Unit,
): Job = launchGuarded(
    onFailure = { messages.showRes(R.string.msg_action_failed) },
    block = block,
)
