package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import kotlin.math.pow

/**
 * Pure retry decisions for one download attempt, preserving the 1.7.2
 * semantics: an engine-update retry is considered before a fresh-format
 * retry, a failed engine update does not fall through to a fresh retry, and
 * neither runs once the user asked to pause or cancel.
 */
internal object DownloadRetryPolicy {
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
        val selectorStillValid = selector.isBlank() ||
            fresh.formats.any { it.formatId == selector } ||
            selector.split('+').all { part ->
                fresh.formats.any { it.formatId == part.trim() }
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
