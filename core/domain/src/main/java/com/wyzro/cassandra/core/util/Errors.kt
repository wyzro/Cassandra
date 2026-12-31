package com.wyzro.cassandra.core.util

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/**
 * Error taxonomy shared by workers, the download engine, and feature
 * controllers. Retry and reporting decisions are made from the category,
 * never from message text:
 *
 * - [CANCELLATION] is always rethrown, never recorded as a failure.
 * - [PROGRAMMING] is a bug; it is surfaced (worker failure, crash log),
 *   never masked as a transient error or retried in a loop.
 * - [DETERMINISTIC_LOCAL] will fail identically on retry (bad options,
 *   lost permission, unreadable cookies, corrupt stored data).
 * - [TRANSIENT] may succeed later (network, timeouts).
 * - [UNKNOWN] is treated as non-retryable until classified otherwise.
 */
enum class ErrorCategory {
    CANCELLATION,
    PROGRAMMING,
    DETERMINISTIC_LOCAL,
    TRANSIENT,
    UNKNOWN,
}

fun Throwable.errorCategory(): ErrorCategory = when (this) {
    is CancellationException -> ErrorCategory.CANCELLATION
    is NullPointerException,
    is ClassCastException,
    is IndexOutOfBoundsException,
    is ConcurrentModificationException,
    is NoSuchElementException,
    is ArithmeticException,
    is UninitializedPropertyAccessException,
    is NotImplementedError,
    is LinkageError,
    -> ErrorCategory.PROGRAMMING
    is IllegalArgumentException,
    is SecurityException,
    is GeneralSecurityException,
    is SerializationException,
    -> ErrorCategory.DETERMINISTIC_LOCAL
    is SocketTimeoutException,
    is UnknownHostException,
    is ConnectException,
    -> ErrorCategory.TRANSIENT
    is IOException -> ErrorCategory.TRANSIENT
    else -> ErrorCategory.UNKNOWN
}

fun Throwable.isProgrammingError(): Boolean =
    errorCategory() == ErrorCategory.PROGRAMMING

/** A picked document exceeded its import size limit. */
class DocumentTooLargeException(message: String) :
    IllegalArgumentException(message)

/** Message safe to persist or log: secrets redacted, length bounded. */
fun Throwable.redactedMessage(maxLength: Int = 500): String =
    Redaction.redact(message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName)
        .take(maxLength)

/**
 * [runCatching] for suspending work: cancellation and programming errors
 * are rethrown instead of being captured as ordinary failures.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        if (error.isProgrammingError()) throw error
        Result.failure(error)
    }
