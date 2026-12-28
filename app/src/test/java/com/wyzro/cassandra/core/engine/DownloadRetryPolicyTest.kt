package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRetryPolicyTest {
    private fun classified(kind: ErrorKind, retryable: Boolean = false) =
        ClassifiedError(kind = kind, message = "m", retryable = retryable)

    @Test
    fun engineUpdateRetryTakesPrecedenceAndRunsOnce() {
        assertEquals(
            DownloadRetryPolicy.Decision.EngineUpdate,
            DownloadRetryPolicy.decide(
                classified(ErrorKind.EXTRACTOR),
                freshRetries = 0,
                engineUpdateRetried = false,
                stopRequested = false,
            ),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.EngineUpdate,
            DownloadRetryPolicy.decide(
                classified(ErrorKind.JS_RUNTIME),
                freshRetries = 0,
                engineUpdateRetried = false,
                stopRequested = false,
            ),
        )
        // Already retried after an engine update: no second update retry,
        // and extractor errors are not fresh-retryable either.
        assertEquals(
            DownloadRetryPolicy.Decision.Fail,
            DownloadRetryPolicy.decide(
                classified(ErrorKind.EXTRACTOR),
                freshRetries = 0,
                engineUpdateRetried = true,
                stopRequested = false,
            ),
        )
    }

    @Test
    fun freshRetryCountsUpToTheLimit() {
        assertEquals(
            DownloadRetryPolicy.Decision.Fresh(retryNumber = 1, finalRetry = false),
            DownloadRetryPolicy.decide(
                classified(ErrorKind.FORBIDDEN),
                freshRetries = 0,
                engineUpdateRetried = false,
                stopRequested = false,
            ),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.Fresh(
                retryNumber = ErrorClassifier.MAX_FRESH_RETRIES,
                finalRetry = true,
            ),
            DownloadRetryPolicy.decide(
                classified(ErrorKind.FORMAT_UNAVAILABLE),
                freshRetries = ErrorClassifier.MAX_FRESH_RETRIES - 1,
                engineUpdateRetried = false,
                stopRequested = false,
            ),
        )
        assertEquals(
            DownloadRetryPolicy.Decision.Fail,
            DownloadRetryPolicy.decide(
                classified(ErrorKind.FORBIDDEN),
                freshRetries = ErrorClassifier.MAX_FRESH_RETRIES,
                engineUpdateRetried = false,
                stopRequested = false,
            ),
        )
    }

    @Test
    fun stopRequestBlocksEveryRetry() {
        for (kind in listOf(ErrorKind.EXTRACTOR, ErrorKind.FORBIDDEN, ErrorKind.NETWORK)) {
            assertEquals(
                DownloadRetryPolicy.Decision.Fail,
                DownloadRetryPolicy.decide(
                    classified(kind, retryable = true),
                    freshRetries = 0,
                    engineUpdateRetried = false,
                    stopRequested = true,
                ),
            )
        }
    }

    @Test
    fun autoRetryDelayDoublesAndCaps() {
        assertEquals(15_000L, DownloadRetryPolicy.autoRetryDelayMillis(1))
        assertEquals(30_000L, DownloadRetryPolicy.autoRetryDelayMillis(2))
        assertEquals(60_000L, DownloadRetryPolicy.autoRetryDelayMillis(3))
        assertEquals(15L * 60 * 1000, DownloadRetryPolicy.autoRetryDelayMillis(30))
    }

    @Test
    fun autoRetryRespectsSettingsAndStopRequest() {
        val network = classified(ErrorKind.NETWORK, retryable = true)
        assertTrue(
            DownloadRetryPolicy.shouldAutoRetry(
                network,
                attempt = 1,
                autoRetryEnabled = true,
                maxAutoRetries = 3,
                stopRequested = false,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldAutoRetry(
                network,
                attempt = 1,
                autoRetryEnabled = false,
                maxAutoRetries = 3,
                stopRequested = false,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldAutoRetry(
                network,
                attempt = 1,
                autoRetryEnabled = true,
                maxAutoRetries = 3,
                stopRequested = true,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldAutoRetry(
                network,
                attempt = 4,
                autoRetryEnabled = true,
                maxAutoRetries = 3,
                stopRequested = false,
            ),
        )
    }

    @Test
    fun classifierRecognizesBoundedFailureSignatures() {
        fun kind(output: String) = ErrorClassifier.classify(output, 1).kind
        assertEquals(ErrorKind.FORBIDDEN, kind("ERROR: HTTP Error 403: Forbidden"))
        assertEquals(ErrorKind.FORBIDDEN, kind("ERROR: status code 403 from server"))
        assertEquals(ErrorKind.AUTH_REQUIRED, kind("ERROR: HTTP Error 401: Unauthorized"))
        assertEquals(
            ErrorKind.FORMAT_UNAVAILABLE,
            kind("ERROR: No suitable formats found for this video"),
        )
        assertEquals(
            ErrorKind.FORMAT_UNAVAILABLE,
            kind("ERROR: requested format not available"),
        )
        assertEquals(ErrorKind.NETWORK, kind("ERROR: Connection aborted."))
        assertEquals(
            ErrorKind.NETWORK,
            kind("ERROR: Failed to resolve host, getaddrinfo failed"),
        )
        assertEquals(ErrorKind.NETWORK, kind("ERROR: HTTP Error 503: Service Unavailable"))
        assertEquals(ErrorKind.RATE_LIMITED, kind("ERROR: rate-limited, slow down"))
        assertEquals(ErrorKind.RATE_LIMITED, kind("ERROR: HTTP Error 429: Too Many Requests"))
        assertEquals(
            ErrorKind.COOKIE_INVALID,
            kind("ERROR: The cookies file does not exist"),
        )
        assertEquals(ErrorKind.COOKIE_INVALID, kind("ERROR: cookies are invalid"))
        // Transient kinds stay auto-retryable; site decisions do not.
        assertTrue(ErrorClassifier.classify("Connection aborted", 1).retryable)
        assertTrue(ErrorClassifier.classify("HTTP Error 429", 1).retryable)
        assertFalse(ErrorClassifier.classify("HTTP Error 403: Forbidden", 1).retryable)
        assertFalse(ErrorClassifier.classify("cookies are invalid", 1).retryable)
    }

    @Test
    fun engineClassFailureExcludesSiteDecisions() {
        fun engineClass(output: String): Boolean {
            val classified = ErrorClassifier.classify(output, 1)
            return ErrorClassifier.isEngineClassFailure(classified, output)
        }
        assertTrue(engineClass("ERROR: Unable to extract player response"))
        assertTrue(engineClass("ERROR: n challenge solving failed"))
        assertFalse(engineClass("ERROR: Unsupported URL: https://example.test/x"))
        assertTrue(engineClass("Traceback (most recent call last):\nImportError: x"))
        assertFalse(engineClass("ERROR: HTTP Error 403: Forbidden"))
        assertFalse(engineClass("ERROR: HTTP Error 429: Too Many Requests"))
        assertFalse(engineClass("ERROR: Connection timed out"))
        assertFalse(engineClass("ERROR: cookies are no longer valid"))
        assertFalse(engineClass("ERROR: requested format is not available"))
        assertFalse(engineClass("ERROR: something unexpected happened"))
    }

    @Test
    fun rateLimitBackoffStartsLongerAndCaps() {
        assertEquals(
            60_000L,
            DownloadRetryPolicy.autoRetryDelayMillis(1, ErrorKind.RATE_LIMITED),
        )
        assertEquals(
            120_000L,
            DownloadRetryPolicy.autoRetryDelayMillis(2, ErrorKind.BOT_CHECK),
        )
        assertEquals(
            30L * 60 * 1000,
            DownloadRetryPolicy.autoRetryDelayMillis(30, ErrorKind.RATE_LIMITED),
        )
        assertEquals(
            15_000L,
            DownloadRetryPolicy.autoRetryDelayMillis(1, ErrorKind.NETWORK),
        )
    }

    @Test
    fun autoRetryBoundsAreStrict() {
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.NETWORK, true, 0, 3))
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.NETWORK, true, 1, 0))
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.NETWORK, true, 1, -1))
        assertTrue(ErrorClassifier.shouldAutoRetry(ErrorKind.NETWORK, true, 3, 3))
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.NETWORK, true, 4, 3))
    }

    @Test
    fun rollbackRetryRunsOnceAndRespectsStop() {
        assertTrue(
            DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                rolledBackVersionBefore = "",
                rolledBackVersionAfter = "2999.01.01",
                alreadyRetried = false,
                stopRequested = false,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                rolledBackVersionBefore = "2999.01.01",
                rolledBackVersionAfter = "2999.01.01",
                alreadyRetried = false,
                stopRequested = false,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                rolledBackVersionBefore = "",
                rolledBackVersionAfter = "2999.01.01",
                alreadyRetried = true,
                stopRequested = false,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                rolledBackVersionBefore = "",
                rolledBackVersionAfter = "2999.01.01",
                alreadyRetried = false,
                stopRequested = true,
            ),
        )
        assertFalse(
            DownloadRetryPolicy.shouldRetryAfterEngineRollback(
                rolledBackVersionBefore = "",
                rolledBackVersionAfter = "",
                alreadyRetried = false,
                stopRequested = false,
            ),
        )
    }

    @Test
    fun resumeIntegrityOnlyRemovesEmptyState() {
        assertEquals(
            ResumeIntegrity.Action.DELETE,
            ResumeIntegrity.actionFor("video.mp4.part", 0),
        )
        assertEquals(
            ResumeIntegrity.Action.DELETE,
            ResumeIntegrity.actionFor("video.mp4.ytdl", 0),
        )
        assertEquals(
            ResumeIntegrity.Action.KEEP,
            ResumeIntegrity.actionFor("video.mp4.part", 1),
        )
        assertEquals(
            ResumeIntegrity.Action.KEEP,
            ResumeIntegrity.actionFor("video.mp4.ytdl", 128),
        )
        assertEquals(
            ResumeIntegrity.Action.KEEP,
            ResumeIntegrity.actionFor("video.mp4", 0),
        )
        assertEquals(
            ResumeIntegrity.Action.KEEP,
            ResumeIntegrity.actionFor("cover.jpg", 0),
        )
    }

    @Test
    fun refreshedSpecKeepsSelectorOnNonFinalRetries() {
        val spec = DownloadSpec(
            url = "https://example.test/old",
            title = "Old",
            options = DownloadOptions(formatSelector = "137+140"),
        )
        val fresh = MediaMetadata(
            id = "abc",
            title = "New",
            webpageUrl = "https://example.test/new",
            extractor = "example",
            formats = listOf(MediaFormat(formatId = "137"), MediaFormat(formatId = "140")),
        )
        val kept = DownloadRetryPolicy.refreshedSpec(spec, fresh)
        assertEquals("https://example.test/new", kept.url)
        assertEquals("New", kept.title)
        assertEquals("137+140", kept.options.formatSelector)

        // Even a selector missing from the fresh list is preserved
        // until the final retry, so a resumed download continues in
        // the format its partial files belong to.
        val keptAfterReprobe = DownloadRetryPolicy.refreshedSpec(
            spec,
            fresh.copy(formats = listOf(MediaFormat(formatId = "18"))),
        )
        assertEquals("137+140", keptAfterReprobe.options.formatSelector)
    }

    @Test
    fun refreshedSpecKeepsExpressionSelector() {
        val selector = "bv*[height<=720]+ba/b[height<=720]"
        val spec = DownloadSpec(
            url = "https://example.test/old",
            options = DownloadOptions(formatSelector = selector),
        )
        val fresh = MediaMetadata(
            id = "abc",
            title = "New",
            webpageUrl = "https://example.test/new",
            extractor = "example",
            formats = listOf(MediaFormat(formatId = "18")),
        )
        val kept = DownloadRetryPolicy.refreshedSpec(spec, fresh)
        assertEquals(selector, kept.options.formatSelector)
    }

    @Test
    fun refreshedSpecNeverDowngradesUserFormat() {
        val spec = DownloadSpec(
            url = "https://example.test/old",
            options = DownloadOptions(formatSelector = "137+140", useAria2c = true),
        )
        val refreshed = DownloadRetryPolicy.refreshedSpec(
            spec,
            MediaMetadata(formats = listOf(MediaFormat(formatId = "137"))),
        )
        assertEquals("137+140", refreshed.options.formatSelector)
        assertTrue(refreshed.options.useAria2c)
    }
}
