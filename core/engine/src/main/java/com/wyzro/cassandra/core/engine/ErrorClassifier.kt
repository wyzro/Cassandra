package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.redactedMessage
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.serialization.SerializationException

object ErrorClassifier {
    const val MAX_FRESH_RETRIES = 2

    fun shouldFreshRetry(kind: ErrorKind, freshRetries: Int): Boolean =
        (kind == ErrorKind.FORBIDDEN || kind == ErrorKind.FORMAT_UNAVAILABLE) &&
            freshRetries < MAX_FRESH_RETRIES

    fun shouldEngineUpdateRetry(kind: ErrorKind, alreadyRetried: Boolean): Boolean =
        !alreadyRetried &&
            (kind == ErrorKind.JS_RUNTIME || kind == ErrorKind.EXTRACTOR)

    /**
     * Kinds that fail identically on an automatic retry: local
     * deterministic errors (options, cookies, permission, storage) and
     * site decisions that need user or engine action first. Only
     * transient kinds (network, rate limit, bot check, post-processing)
     * are auto-retried, and only when [ClassifiedError.retryable] agrees.
     */
    val deterministicKinds: Set<ErrorKind> = setOf(
        ErrorKind.NONE,
        ErrorKind.FORBIDDEN,
        ErrorKind.FORMAT_UNAVAILABLE,
        ErrorKind.AUTH_REQUIRED,
        ErrorKind.COOKIE_INVALID,
        ErrorKind.PO_TOKEN_REQUIRED,
        ErrorKind.JS_RUNTIME,
        ErrorKind.EXTRACTOR,
        ErrorKind.STORAGE,
        ErrorKind.PERMISSION,
        ErrorKind.UNSUPPORTED,
        ErrorKind.DRM,
        ErrorKind.CANCELED,
        ErrorKind.UNKNOWN,
    )

    fun shouldAutoRetry(
        kind: ErrorKind,
        retryable: Boolean,
        attempt: Int,
        maxAutoRetries: Int,
    ): Boolean =
        retryable &&
            kind !in deterministicKinds &&
            attempt <= maxAutoRetries

    /**
     * Classifies a local (non-engine) failure by type. Deterministic
     * local errors are never auto-retried; the detail is redacted before
     * it can reach a log or the database.
     */
    fun classifyLocal(error: Throwable): ClassifiedError {
        val detail = error.redactedMessage(2000)
        return when (error) {
            is SecurityException -> ClassifiedError(
                kind = ErrorKind.PERMISSION,
                message = "Cassandra does not have permission to write to the selected destination.",
                technicalDetail = detail,
            )
            is GeneralSecurityException -> ClassifiedError(
                kind = ErrorKind.COOKIE_INVALID,
                message = "The saved cookie session could not be read. Sign in again or import fresh cookies.",
                technicalDetail = detail,
                needsCookies = true,
            )
            is IllegalArgumentException -> ClassifiedError(
                kind = ErrorKind.UNSUPPORTED,
                message = "The download options are not valid. Review the options and retry.",
                technicalDetail = detail,
            )
            is SerializationException -> ClassifiedError(
                kind = ErrorKind.UNKNOWN,
                message = "The saved download data could not be read.",
                technicalDetail = detail,
            )
            is FileNotFoundException -> ClassifiedError(
                kind = ErrorKind.STORAGE,
                message = "The selected destination is no longer available.",
                technicalDetail = detail,
            )
            is IOException -> ClassifiedError(
                kind = ErrorKind.STORAGE,
                message = "The download could not be saved to the selected destination.",
                technicalDetail = detail,
            )
            else -> ClassifiedError(
                kind = ErrorKind.UNKNOWN,
                message = "The download failed. Open the task log for details.",
                technicalDetail = detail,
            )
        }
    }

    fun saferFallback(options: DownloadOptions): DownloadOptions {
        val selector = when (options.mode) {
            DownloadMode.VIDEO -> when (options.preset) {
                QualityPreset.P2160 -> progressiveSelector(2160)
                QualityPreset.P1440 -> progressiveSelector(1440)
                QualityPreset.P1080 -> progressiveSelector(1080)
                QualityPreset.P720 -> progressiveSelector(720)
                QualityPreset.P480, QualityPreset.DATA_SAVER -> progressiveSelector(480)
                QualityPreset.P360 -> progressiveSelector(360)
                QualityPreset.BEST,
                QualityPreset.COMPATIBILITY,
                QualityPreset.CUSTOM_FORMAT,
                -> "b/bv*+ba"
            }
            DownloadMode.AUDIO -> "ba/b"
            DownloadMode.SUBTITLES, DownloadMode.CUSTOM -> options.formatSelector
        }
        return options.copy(
            formatSelector = selector,
            useAria2c = false,
            concurrentFragments = 1,
        )
    }

    private fun progressiveSelector(height: Int): String =
        "b[height<=$height]/bv*[height<=$height]+ba/b[height<=$height]"

    fun classify(output: String, exitCode: Int): ClassifiedError {
        val sample = boundedSample(output)
        // Redact before cutting: cutting first could leave the tail of a
        // secret whose keyword fell outside the retained window.
        val detail = Redaction.redact(sample.trim()).takeLast(6000)
        if (exitCode == 0) {
            return ClassifiedError(
                kind = ErrorKind.NONE,
                message = "",
                technicalDetail = detail,
            )
        }
        val lower = sample.lowercase()
        return when {
            "update is stuck" in lower -> ClassifiedError(
                kind = ErrorKind.UNKNOWN,
                message = "The download engine update is stuck. " +
                    "Restart Cassandra, then resume this download.",
                technicalDetail = detail,
            )
            "drm" in lower && ("protected" in lower || "not supported" in lower) -> ClassifiedError(
                kind = ErrorKind.DRM,
                message = "This media is DRM protected and cannot be downloaded.",
                technicalDetail = detail,
            )
            "cookies are no longer valid" in lower ||
                "cookies have expired" in lower ||
                "invalid cookies" in lower ||
                ("cookie" in lower && "rotated" in lower) -> ClassifiedError(
                kind = ErrorKind.COOKIE_INVALID,
                message = "The saved cookie session is no longer valid. Sign in again or import fresh cookies.",
                technicalDetail = detail,
                needsCookies = true,
            )
            "sign in to confirm" in lower ||
                "login required" in lower ||
                "please log in" in lower ||
                "members-only" in lower ||
                "private video" in lower ||
                "age-restricted" in lower ||
                "confirm your age" in lower -> ClassifiedError(
                kind = ErrorKind.AUTH_REQUIRED,
                message = "This media requires an account session. Add a cookie profile and retry.",
                technicalDetail = detail,
                needsCookies = true,
            )
            "po token" in lower || "po_token" in lower || "proof of origin" in lower -> ClassifiedError(
                kind = ErrorKind.PO_TOKEN_REQUIRED,
                message = "The site requires a PO token for this request. " +
                    "Add a valid token in advanced options or update the engine.",
                technicalDetail = detail,
                needsEngineUpdate = true,
            )
            "not a bot" in lower ||
                "bot check" in lower ||
                "captcha" in lower ||
                "unusual traffic" in lower -> ClassifiedError(
                kind = ErrorKind.BOT_CHECK,
                message = "The site is challenging automated access. " +
                    "Try again later, use cookies, or update the engine.",
                technicalDetail = detail,
                retryable = true,
                needsCookies = true,
                needsEngineUpdate = true,
            )
            // Strong transient network signatures win over the broad
            // JS/post-processing substring matches below: a timeout
            // that merely mentions ffmpeg or the challenge solver is
            // still a network failure worth backing off for.
            "signature solving failed" !in lower &&
                "n challenge solving failed" !in lower &&
                ("timed out" in lower || "timeout" in lower ||
                    "connection reset" in lower ||
                    "connection refused" in lower ||
                    "temporary failure in name resolution" in lower ||
                    "network is unreachable" in lower ||
                    "failed to establish a new connection" in lower ||
                    "name or service not known" in lower) -> ClassifiedError(
                kind = ErrorKind.NETWORK,
                message = "A network error interrupted the download. Cassandra can retry it.",
                technicalDetail = detail,
                retryable = true,
            )
            "found 0 n function" in lower ||
                "n challenge solving failed" in lower ||
                "signature solving failed" in lower ||
                "only images are available" in lower ||
                ("error solving" in lower && "challenge" in lower) ||
                "javascript runtime" in lower ||
                "js runtime" in lower ||
                ("quickjs" in lower &&
                    ("not found" in lower || "failed" in lower || "error" in lower)) ||
                "challenge solver" in lower -> ClassifiedError(
                kind = ErrorKind.JS_RUNTIME,
                message = "The JavaScript challenge solver failed. Update the download engine and retry.",
                technicalDetail = detail,
                needsEngineUpdate = true,
            )
            "http error 429" in lower || "too many requests" in lower || "rate limit" in lower -> ClassifiedError(
                kind = ErrorKind.RATE_LIMITED,
                message = "The site rate-limited this request. Cassandra can retry later.",
                technicalDetail = detail,
                retryable = true,
            )
            "http error 403" in lower || "403 forbidden" in lower -> ClassifiedError(
                kind = ErrorKind.FORBIDDEN,
                message = "The media URL was rejected even after re-analyzing. " +
                    "The link may need cookies or a different format.",
                technicalDetail = detail,
                needsCookies = true,
            )
            "requested format is not available" in lower ||
                "format is not available" in lower ||
                "no video formats found" in lower -> ClassifiedError(
                kind = ErrorKind.FORMAT_UNAVAILABLE,
                message = "The selected format is no longer available. Choose another format.",
                technicalDetail = detail,
            )
            "no space left" in lower || "disk full" in lower || "storage is full" in lower -> ClassifiedError(
                kind = ErrorKind.STORAGE,
                message = "There is not enough storage space to finish this download.",
                technicalDetail = detail,
            )
            "permission denied" in lower || "operation not permitted" in lower -> ClassifiedError(
                kind = ErrorKind.PERMISSION,
                message = "Cassandra does not have permission to write to the selected destination.",
                technicalDetail = detail,
            )
            "unsupported url" in lower || "no suitable extractor" in lower -> ClassifiedError(
                kind = ErrorKind.UNSUPPORTED,
                message = "This link is not supported by the current download engine.",
                technicalDetail = detail,
                needsEngineUpdate = true,
            )
            "unable to extract" in lower ||
                "failed to extract" in lower ||
                ("signature" in lower && "failed" in lower) ||
                ("player" in lower && "failed" in lower) -> ClassifiedError(
                kind = ErrorKind.EXTRACTOR,
                message = "The site extractor failed. Updating the download engine may fix it.",
                technicalDetail = detail,
                needsEngineUpdate = true,
            )
            ("ffmpeg" in lower && ("error" in lower || "failed" in lower)) ||
                ("postprocessing" in lower && "failed" in lower) ||
                "conversion failed" in lower -> ClassifiedError(
                kind = ErrorKind.POST_PROCESSING,
                message = "Downloaded streams could not be processed into the selected format.",
                technicalDetail = detail,
                retryable = true,
            )
            "timed out" in lower ||
                "timeout" in lower ||
                "connection reset" in lower ||
                "temporary failure in name resolution" in lower ||
                "network is unreachable" in lower ||
                "http error 5" in lower -> ClassifiedError(
                kind = ErrorKind.NETWORK,
                message = "A network error interrupted the download. Cassandra can retry it.",
                technicalDetail = detail,
                retryable = true,
            )
            else -> ClassifiedError(
                // Unrecognized failures (bad custom arguments, extractor
                // changes, local errors) are deterministic until proven
                // transient; auto-retrying them only loops.
                kind = ErrorKind.UNKNOWN,
                message = "The download failed. Open the task log for details.",
                technicalDetail = detail,
                retryable = false,
            )
        }
    }

    private fun boundedSample(output: String): String {
        if (output.length <= MAX_SCAN_CHARS) return output
        return output.take(HEAD_SCAN_CHARS) +
            "\n" +
            output.takeLast(MAX_SCAN_CHARS - HEAD_SCAN_CHARS)
    }

    private const val MAX_SCAN_CHARS = 128 * 1024
    private const val HEAD_SCAN_CHARS = 32 * 1024
    private const val DETAIL_SCAN_CHARS = 16 * 1024
}
