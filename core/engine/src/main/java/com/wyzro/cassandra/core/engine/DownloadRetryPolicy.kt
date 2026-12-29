package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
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

/**
 * Bounded provider fallback for one download: at most [MAX_STAGES]
 * alternate attempts, each strictly after the previous one, never a
 * loop. Stage 1 switches the YouTube player client when extraction
 * was rejected; stage 2 drops a preset format selector that the site
 * no longer offers for a single-file selector inside the same preset
 * quality cap and container. Used stages are recorded on the stored
 * spec (names only) so the bound holds per task across restarts and
 * automatic retries; the variant options themselves are never
 * persisted over the user's stored specification, and it never
 * rewrites user-supplied extractor
 * arguments (which may carry secrets) — the client stage only runs
 * when that field is empty. No fallback runs once media bytes have
 * arrived, because partial files belong to the original format.
 */
object ProviderFallbackPolicy {
    const val MAX_STAGES = 2

    enum class Stage { CLIENT, FORMAT }

    data class Fallback(val stage: Stage, val spec: DownloadSpec)

    private val clientKinds = setOf(
        ErrorKind.EXTRACTOR,
        ErrorKind.FORBIDDEN,
        ErrorKind.BOT_CHECK,
        ErrorKind.PO_TOKEN_REQUIRED,
        ErrorKind.FORMAT_UNAVAILABLE,
    )

    /**
     * The next fallback after [usedStages] already ran for this task,
     * or null when the chain is exhausted or does not apply. Each stage
     * runs at most once and stages are considered in order; a skipped
     * stage does not consume the budget, so a non-YouTube format
     * failure still gets the format stage.
     */
    fun next(
        spec: DownloadSpec,
        classified: ClassifiedError,
        usedStages: Set<Stage>,
        mediaBytesSeen: Boolean,
        stopRequested: Boolean,
    ): Fallback? {
        if (stopRequested || mediaBytesSeen || usedStages.size >= MAX_STAGES) {
            return null
        }
        if (Stage.CLIENT !in usedStages) {
            clientFallback(spec, classified)?.let { return it }
        }
        if (Stage.FORMAT !in usedStages) {
            return formatFallback(spec, classified)
        }
        return null
    }

    private fun clientFallback(
        spec: DownloadSpec,
        classified: ClassifiedError,
    ): Fallback? {
        if (classified.kind !in clientKinds) return null
        if (spec.options.extractorArguments.isNotBlank()) return null
        if (!isYouTube(spec)) return null
        return Fallback(Stage.CLIENT, applyStage(spec, Stage.CLIENT))
    }

    private fun formatFallback(
        spec: DownloadSpec,
        classified: ClassifiedError,
    ): Fallback? {
        if (classified.kind != ErrorKind.FORMAT_UNAVAILABLE) return null
        // An explicit user selector is never replaced; only a preset
        // selector the site stopped offering falls back.
        if (spec.options.formatSelector.isNotBlank()) return null
        val selector = fallbackSelector(spec) ?: return null
        if (CommandBuilder.formatSelector(spec.options) == selector) return null
        return Fallback(Stage.FORMAT, applyStage(spec, Stage.FORMAT))
    }

    /**
     * Re-applies an already-used [stage] to a refreshed spec, so a
     * fresh-format retry keeps the fallback variant in sync with the
     * new media identity instead of running the stale variant.
     */
    fun applyStage(spec: DownloadSpec, stage: Stage): DownloadSpec =
        when (stage) {
            Stage.CLIENT -> if (spec.options.extractorArguments.isBlank()) {
                spec.copy(
                    options = spec.options.copy(
                        extractorArguments =
                            "youtube:player_client=default,android",
                    ),
                )
            } else {
                spec
            }
            Stage.FORMAT -> fallbackSelector(
                spec.copy(options = spec.options.copy(formatSelector = "")),
            )?.let { selector ->
                spec.copy(
                    options = spec.options.copy(formatSelector = selector),
                )
            } ?: spec
        }

    /** Stages recorded on a stored spec, unknown names ignored. */
    fun recordedStages(spec: DownloadSpec): Set<Stage> =
        spec.fallbackStages.mapNotNull { name ->
            Stage.entries.firstOrNull { it.name == name }
        }.toSet()

    /**
     * Single-file selector that preserves the preset quality cap and
     * the chosen container: a P360 download must never fall back to
     * an uncapped best, and an MP4 merge target prefers MP4 streams.
     * The preset selector usually needs separate video+audio streams
     * to merge; when the site offers none, one combined file inside
     * the same cap is the honest fallback.
     */
    internal fun fallbackSelector(spec: DownloadSpec): String? {
        val options = spec.options
        return when (options.mode) {
            DownloadMode.AUDIO -> {
                val target = options.audioFormat.trim().lowercase()
                if (target.isBlank() || target == "best" ||
                    !target.all { it.isLetterOrDigit() }
                ) {
                    "b"
                } else {
                    "b[ext=$target]/ba/b"
                }
            }
            DownloadMode.VIDEO -> {
                val container = options.mergeOutputFormat.trim().lowercase()
                    .takeIf { it.isNotBlank() && it.all(Char::isLetterOrDigit) }
                val heightCap = when (options.preset) {
                    QualityPreset.P2160 -> 2160
                    QualityPreset.P1440 -> 1440
                    QualityPreset.P1080 -> 1080
                    QualityPreset.P720 -> 720
                    QualityPreset.P480, QualityPreset.DATA_SAVER -> 480
                    QualityPreset.P360 -> 360
                    QualityPreset.BEST, QualityPreset.COMPATIBILITY,
                    QualityPreset.CUSTOM_FORMAT,
                    -> null
                }
                val cap = heightCap?.let { "[height<=$it]" }.orEmpty()
                if (options.preset == QualityPreset.COMPATIBILITY) {
                    "b[ext=mp4]/b"
                } else if (container != null) {
                    "b$cap[ext=$container]/b$cap/bv*$cap+ba/b$cap"
                } else {
                    "b$cap/bv*$cap+ba/b$cap"
                }
            }
            else -> null
        }
    }

    private fun isYouTube(spec: DownloadSpec): Boolean {
        if (spec.extractor.startsWith("youtube", ignoreCase = true)) return true
        val host = runCatching { java.net.URI(spec.url).host }
            .getOrNull()?.lowercase().orEmpty()
        return host == "youtu.be" || host.endsWith(".youtube.com") ||
            host == "youtube.com" || host.endsWith(".youtube-nocookie.com")
    }
}

/**
 * Connectivity-regain resume rules. Only tasks the queue itself parked
 * for a network failure (SCHEDULED with a network error) are released
 * early; a task the user paused is never resumed by a network change.
 * Releases are debounced and capped per event so a flapping network
 * cannot churn the queue; execution stays bounded by the configured
 * download concurrency either way.
 */
object NetworkResumePolicy {
    const val MAX_RELEASE_PER_EVENT = 50
    const val MIN_RELEASE_INTERVAL_MILLIS = 5_000L

    /**
     * Only auto-retry parks are released early. Their delay is at
     * most the network backoff cap, so a schedule further out than
     * this horizon is a manual schedule and is never pulled in.
     */
    const val MAX_EARLY_RELEASE_HORIZON_MILLIS = 30L * 60 * 1000

    fun shouldRelease(
        hasInternet: Boolean,
        validated: Boolean,
        lastReleaseAtMillis: Long,
        nowMillis: Long,
    ): Boolean =
        // INTERNET alone can be a captive portal or a network still
        // coming up; only a validated network proves reachability.
        hasInternet && validated &&
            nowMillis - lastReleaseAtMillis >= MIN_RELEASE_INTERVAL_MILLIS

    /** Milliseconds until a debounced release may run, 0 when due. */
    fun debounceDelayMillis(
        lastReleaseAtMillis: Long,
        nowMillis: Long,
    ): Long = (MIN_RELEASE_INTERVAL_MILLIS -
        (nowMillis - lastReleaseAtMillis)).coerceAtLeast(0)
}
