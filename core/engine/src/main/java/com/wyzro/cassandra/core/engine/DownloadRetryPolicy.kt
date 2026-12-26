package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.MediaMetadata
import kotlin.math.pow

/**
 * Pure retry decisions for one download attempt: an engine-update
 * retry is considered before a fresh-format
 * retry, a failed engine update does not fall through to a fresh retry, and
 * neither runs once the user asked to pause or cancel.
 */
object DownloadRetryPolicy {
    sealed interface Decision {
        data object EngineUpdate : Decision
        data class Fresh(val retryNumber: Int, val finalRetry: Boolean) : Decision
        data object Fail : Decision
    }

    fun decide(
        classified: ClassifiedError,
        freshRetries: Int,
        engineUpdateRetried: Boolean,
        stopRequested: Boolean,
    ): Decision {
        if (stopRequested) return Decision.Fail
        if (ErrorClassifier.shouldEngineUpdateRetry(classified.kind, engineUpdateRetried)) {
            return Decision.EngineUpdate
        }
        if (ErrorClassifier.shouldFreshRetry(classified.kind, freshRetries)) {
            val retryNumber = freshRetries + 1
            return Decision.Fresh(
                retryNumber = retryNumber,
                finalRetry = retryNumber >= ErrorClassifier.MAX_FRESH_RETRIES,
            )
        }
        return Decision.Fail
    }

    /**
     * One fail-soft retry without the external PO token provider when
     * an attempt that used it failed during extraction, before any
     * media bytes arrived. A bad or unreachable provider must not make
     * a download fail that would have worked without it; once media
     * is flowing the provider clearly worked and no retry is made.
     */
    fun shouldRetryWithoutPotProvider(
        usedPotProvider: Boolean,
        alreadyRetried: Boolean,
        mediaBytesSeen: Boolean,
        stopRequested: Boolean,
        classified: ClassifiedError,
        output: String,
    ): Boolean {
        if (!usedPotProvider || alreadyRetried || mediaBytesSeen ||
            stopRequested
        ) {
            return false
        }
        if (classified.kind in POT_PROVIDER_RETRY_KINDS) return true
        val lower = output.lowercase()
        return "cassandra-http" in lower ||
            "po token provider" in lower ||
            "youtubepot-" in lower
    }

    private val POT_PROVIDER_RETRY_KINDS = setOf(
        ErrorKind.PO_TOKEN_REQUIRED,
        ErrorKind.EXTRACTOR,
        ErrorKind.BOT_CHECK,
        ErrorKind.FORBIDDEN,
    )

    fun shouldAutoRetry(
        classified: ClassifiedError,
        attempt: Int,
        autoRetryEnabled: Boolean,
        maxAutoRetries: Int,
        stopRequested: Boolean,
    ): Boolean = autoRetryEnabled && !stopRequested && ErrorClassifier.shouldAutoRetry(
        kind = classified.kind,
        retryable = classified.retryable,
        attempt = attempt,
        maxAutoRetries = maxAutoRetries,
    )

    fun autoRetryDelayMillis(attempt: Int): Long =
        (15_000 * 2.0.pow((attempt - 1).coerceAtLeast(0))).toLong()
            .coerceAtMost(15 * 60 * 1000)

    /**
     * Rebuilds the spec from a fresh probe for a media-URL-rejected retry.
     * The final retry also switches to the safer fallback format options.
     */
    fun refreshedSpec(
        current: DownloadSpec,
        fresh: MediaMetadata,
        finalRetry: Boolean,
    ): DownloadSpec {
        val selector = current.options.formatSelector
        // Only literal format IDs joined by '+' can be validated
        // against the fresh format list. Expression selectors
        // (bv*/ba/b, [height<=...], fallbacks) are preserved until
        // the final retry instead of being cleared immediately.
        val literalParts = selector.split('+').map { it.trim() }
        val literalSelector = literalParts.all { part ->
            part.matches(Regex("^[A-Za-z0-9_-]+$"))
        }
        val selectorStillValid = selector.isBlank() || !literalSelector ||
            fresh.formats.any { it.formatId == selector } ||
            literalParts.all { part ->
                fresh.formats.any { it.formatId == part }
            }
        return current.copy(
            url = fresh.webpageUrl.ifBlank { current.url },
            title = fresh.title.ifBlank { current.title },
            thumbnailUrl = fresh.thumbnailUrl.ifBlank { current.thumbnailUrl },
            extractor = fresh.extractor.ifBlank { current.extractor },
            mediaId = fresh.id.ifBlank { current.mediaId },
            uploader = fresh.uploader.ifBlank { current.uploader },
            durationSeconds = if (fresh.durationSeconds > 0) {
                fresh.durationSeconds
            } else {
                current.durationSeconds
            },
            options = when {
                finalRetry -> ErrorClassifier.saferFallback(current.options)
                selectorStillValid -> current.options
                else -> current.options.copy(formatSelector = "")
            },
        )
    }
}
