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
