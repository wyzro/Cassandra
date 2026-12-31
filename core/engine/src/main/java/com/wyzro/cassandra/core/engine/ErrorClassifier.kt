package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.EngineTimeoutException
import com.wyzro.cassandra.core.model.ErrorKind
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
            maxAutoRetries > 0 &&
            attempt in 1..maxAutoRetries

    /**
     * Failures that point at the engine build itself rather than the
     * site, the network, or the user's session: extractor and
     * JavaScript-runtime breakage, an extractor that no longer
     * registers, or an unrecognized crash with interpreter signatures.
     * Used to decide whether a just-updated engine is rolled back;
     * site decisions (403, rate limit, bot check, cookies) never are.
     */
    fun isEngineClassFailure(classified: ClassifiedError, output: String): Boolean {
        return when (classified.kind) {
            ErrorKind.EXTRACTOR, ErrorKind.JS_RUNTIME -> true
            ErrorKind.UNKNOWN -> {
                val lower = output.lowercase()
                "traceback (most recent call last)" in lower ||
                    "modulenotfounderror" in lower ||
                    "no module named" in lower ||
                    "importerror" in lower ||
                    "syntaxerror" in lower ||
                    "attributeerror" in lower ||
                    "nameerror" in lower
            }
            else -> false
        }
    }

    /**
     * Classifies a local (non-engine) failure by type. Deterministic
     * local errors are never auto-retried; the detail is redacted before
     * it can reach a log or the database.
     */
    fun classifyLocal(error: Throwable): ClassifiedError {
        val detail = error.redactedMessage(2000)
        return when (error) {
            is EngineTimeoutException -> ClassifiedError(
                kind = ErrorKind.NETWORK,
                message = "The request timed out. Check your connection and retry.",
                technicalDetail = detail,
                retryable = true,
            )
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
                "cookies are invalid" in lower ||
                "invalid cookies" in lower ||
                "invalid cookie" in lower ||
                ("cookies file" in lower &&
                    ("does not exist" in lower || "not found" in lower ||
                        "could not be loaded" in lower)) ||
                ("cookie" in lower && "rotated" in lower) -> ClassifiedError(
                kind = ErrorKind.COOKIE_INVALID,
                message = "The saved cookie session is no longer valid. Sign in again or import fresh cookies.",
                technicalDetail = detail,
                needsCookies = true,
            )
            "http error 401" in lower ||
                "401 unauthorized" in lower ||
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
                    "connection aborted" in lower ||
                    "remote end closed connection" in lower ||
                    "eof occurred" in lower ||
                    "broken pipe" in lower ||
                    "temporary failure in name resolution" in lower ||
                    "failed to resolve" in lower ||
                    "getaddrinfo failed" in lower ||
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
            "http error 429" in lower ||
                "429 too many" in lower ||
                "too many requests" in lower ||
                "rate limit" in lower ||
                "rate-limit" in lower ||
                "rate limited" in lower -> ClassifiedError(
                kind = ErrorKind.RATE_LIMITED,
                message = "The site rate-limited this request. Cassandra can retry later.",
                technicalDetail = detail,
                retryable = true,
            )
            "http error 403" in lower ||
                "403 forbidden" in lower ||
                "forbidden (403" in lower ||
                "status code 403" in lower ||
                "response 403" in lower -> ClassifiedError(
                kind = ErrorKind.FORBIDDEN,
                message = "The media URL was rejected even after re-analyzing. " +
                    "The link may need cookies or a different format.",
                technicalDetail = detail,
                needsCookies = true,
            )
            "requested format is not available" in lower ||
                "format is not available" in lower ||
                "format not available" in lower ||
                "no video formats found" in lower ||
                "no formats found" in lower ||
                "no suitable formats" in lower -> ClassifiedError(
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
                "connection aborted" in lower ||
                "remote end closed connection" in lower ||
                "eof occurred" in lower ||
                "broken pipe" in lower ||
                "temporary failure in name resolution" in lower ||
                "failed to resolve" in lower ||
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
