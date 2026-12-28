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
        autoRetryDelayMillis(attempt, ErrorKind.NETWORK)

    /**
     * Bounded exponential backoff. Rate-limit and bot-check failures
     * start from a longer base and cap higher: retrying those quickly
     * only extends the site's penalty window.
     */
    fun autoRetryDelayMillis(attempt: Int, kind: ErrorKind): Long {
        val (baseMillis, capMillis) = when (kind) {
            ErrorKind.RATE_LIMITED, ErrorKind.BOT_CHECK ->
                60_000L to 30L * 60 * 1000
            else -> 15_000L to 15L * 60 * 1000
        }
        return (baseMillis * 2.0.pow((attempt - 1).coerceAtLeast(0))).toLong()
            .coerceAtMost(capMillis)
    }

    /**
     * One retry on the bundled engine after a just-updated version was
     * rolled back during the failed attempt. Covers engine-class kinds
     * the engine-update retry does not (for example an extractor that
     * stopped registering), without ever looping: the rollback itself
     * happens at most once per updated version.
     */
    fun shouldRetryAfterEngineRollback(
        rolledBackVersionBefore: String,
        rolledBackVersionAfter: String,
        alreadyRetried: Boolean,
        stopRequested: Boolean,
    ): Boolean =
        !alreadyRetried &&
            !stopRequested &&
            rolledBackVersionAfter.isNotBlank() &&
            rolledBackVersionAfter != rolledBackVersionBefore

    /**
     * Rebuilds the spec from a fresh probe for a media-URL-rejected retry.
     * The final retry also switches to the safer fallback format options.
     */
    fun refreshedSpec(
        current: DownloadSpec,
        fresh: MediaMetadata,
    ): DownloadSpec {
        // The chosen selector is never cleared here: a resume after
        // process death often re-probes a changed format list, and
        // dropping the selector would silently continue the download
        // in a different (usually smaller) format than the partial
        // files on disk belong to. Only the final retry falls back.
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
            // Never silently change the user's chosen format: if it
            // is genuinely unavailable the retry fails and the user
            // picks another format instead of getting a downgrade.
            options = current.options,
        )
    }
}

/**
 * Resume safeguards for partial files left in a task directory. Only
 * provably useless state is removed: an empty partial carries no bytes
 * to resume, and an empty resume-state file is corrupt. A non-empty
 * partial is always kept; without a checksum there is no honest way to
 * judge its contents, and the engine verifies the resumed range with
 * the server.
 */
object ResumeIntegrity {
    enum class Action { KEEP, DELETE }

    fun actionFor(fileName: String, sizeBytes: Long): Action {
        if (sizeBytes > 0) return Action.KEEP
        val lower = fileName.lowercase()
        return if (lower.endsWith(".part") || lower.endsWith(".ytdl") ||
            lower.endsWith(".aria2") || ".part-" in lower) {
            Action.DELETE
        } else {
            Action.KEEP
        }
    }
}
