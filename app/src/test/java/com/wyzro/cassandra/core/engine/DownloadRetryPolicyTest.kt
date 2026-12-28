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

    @Test
    fun providerFallbackClientThenFormatBoundedNoLoop() {
        val spec = DownloadSpec(
            url = "https://www.youtube.com/watch?v=abc123",
            extractor = "youtube",
            options = DownloadOptions(
                preset = com.wyzro.cassandra.core.model.QualityPreset.P720,
            ),
        )
        val used = mutableSetOf<ProviderFallbackPolicy.Stage>()

        val client = ProviderFallbackPolicy.next(
            spec,
            classified(ErrorKind.EXTRACTOR),
            used,
            mediaBytesSeen = false,
            stopRequested = false,
        )
        assertEquals(ProviderFallbackPolicy.Stage.CLIENT, client?.stage)
        assertEquals(
            "youtube:player_client=default,android",
            client?.spec?.options?.extractorArguments,
        )
        // The stored specification object is unchanged.
        assertEquals("", spec.options.extractorArguments)
        used += client!!.stage

        val format = ProviderFallbackPolicy.next(
            client.spec,
            classified(ErrorKind.FORMAT_UNAVAILABLE),
            used,
            mediaBytesSeen = false,
            stopRequested = false,
        )
        assertEquals(ProviderFallbackPolicy.Stage.FORMAT, format?.stage)
        // The fallback keeps the P720 cap and MP4 container instead
        // of widening to an uncapped best.
        assertEquals(
            "b[height<=720][ext=mp4]/b[height<=720]/" +
                "bv*[height<=720]+ba/b[height<=720]",
            format?.spec?.options?.formatSelector,
        )
        // The client stage carries into the format stage.
        assertEquals(
            "youtube:player_client=default,android",
            format?.spec?.options?.extractorArguments,
        )
        used += format!!.stage

        // Chain exhausted: no third attempt, whatever the failure.
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                format.spec,
                classified(ErrorKind.FORMAT_UNAVAILABLE),
                used,
                mediaBytesSeen = false,
                stopRequested = false,
            ),
        )
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                format.spec,
                classified(ErrorKind.EXTRACTOR),
                used,
                mediaBytesSeen = false,
                stopRequested = false,
            ),
        )
    }

    @Test
    fun providerFallbackRespectsSecretsMediaAndStop() {
        val withUserArgs = DownloadSpec(
            url = "https://www.youtube.com/watch?v=abc123",
            extractor = "youtube",
            options = DownloadOptions(
                extractorArguments = "youtube:po_token=secret-value",
            ),
        )
        // User extractor arguments may carry secrets and are never
        // rewritten or replaced by the client fallback.
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                withUserArgs,
                classified(ErrorKind.BOT_CHECK),
                emptySet(),
                mediaBytesSeen = false,
                stopRequested = false,
            ),
        )

        val plain = DownloadSpec(
            url = "https://www.youtube.com/watch?v=abc123",
            extractor = "youtube",
        )
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                plain,
                classified(ErrorKind.EXTRACTOR),
                emptySet(),
                mediaBytesSeen = true,
                stopRequested = false,
            ),
        )
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                plain,
                classified(ErrorKind.EXTRACTOR),
                emptySet(),
                mediaBytesSeen = false,
                stopRequested = true,
            ),
        )
        // Network and auth failures are not provider-fallback cases.
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                plain,
                classified(ErrorKind.NETWORK),
                emptySet(),
                mediaBytesSeen = false,
                stopRequested = false,
            ),
        )
        // An explicit user format selector is never replaced.
        val explicitFormat = plain.copy(
            options = DownloadOptions(formatSelector = "137+140"),
        )
        assertEquals(
            null,
            ProviderFallbackPolicy.next(
                explicitFormat,
                classified(ErrorKind.FORMAT_UNAVAILABLE),
                setOf(ProviderFallbackPolicy.Stage.CLIENT),
                mediaBytesSeen = false,
                stopRequested = false,
            ),
        )
        // A non-YouTube format failure still gets the format stage.
        val otherSite = DownloadSpec(
            url = "https://example.test/watch/1",
            extractor = "example",
            options = DownloadOptions(
                preset = com.wyzro.cassandra.core.model.QualityPreset.P480,
            ),
        )
        assertEquals(
            ProviderFallbackPolicy.Stage.FORMAT,
            ProviderFallbackPolicy.next(
                otherSite,
                classified(ErrorKind.FORMAT_UNAVAILABLE),
                emptySet(),
                mediaBytesSeen = false,
                stopRequested = false,
            )?.stage,
        )
    }

    @Test
    fun networkResumePolicyDebouncesAndRequiresInternet() {
        assertFalse(
            NetworkResumePolicy.shouldRelease(
                hasInternet = false,
                validated = true,
                lastReleaseAtMillis = 0,
                nowMillis = 100_000,
            ),
        )
        assertTrue(
            NetworkResumePolicy.shouldRelease(
                hasInternet = true,
                validated = true,
                lastReleaseAtMillis = 0,
                nowMillis = 100_000,
            ),
        )
        assertFalse(
            NetworkResumePolicy.shouldRelease(
                hasInternet = true,
                validated = true,
                lastReleaseAtMillis = 100_000,
                nowMillis = 102_000,
            ),
        )
        assertTrue(
            NetworkResumePolicy.shouldRelease(
                hasInternet = true,
                validated = true,
                lastReleaseAtMillis = 100_000,
                nowMillis = 105_000,
            ),
        )
    }

    @Test
    fun formatFallbackPreservesPresetCapAndContainer() {
        val capped = DownloadSpec(
            url = "https://example.test/watch/1",
            extractor = "example",
            options = DownloadOptions(
                preset = com.wyzro.cassandra.core.model.QualityPreset.P360,
                mergeOutputFormat = "mkv",
            ),
        )
        val fallback = ProviderFallbackPolicy.next(
            capped,
            classified(ErrorKind.FORMAT_UNAVAILABLE),
            emptySet(),
            mediaBytesSeen = false,
            stopRequested = false,
        )
        assertEquals(
            "b[height<=360][ext=mkv]/b[height<=360]/" +
                "bv*[height<=360]+ba/b[height<=360]",
            fallback?.spec?.options?.formatSelector,
        )
        // Recorded stages bound the chain across attempts and
        // re-apply cleanly to a refreshed spec.
        val recorded = capped.copy(fallbackStages = listOf("CLIENT", "FORMAT"))
        assertEquals(
            setOf(
                ProviderFallbackPolicy.Stage.CLIENT,
                ProviderFallbackPolicy.Stage.FORMAT,
            ),
            ProviderFallbackPolicy.recordedStages(recorded),
        )
        val refreshed = capped.copy(url = "https://example.test/watch/2")
        val synced = ProviderFallbackPolicy.applyStage(
            refreshed,
            ProviderFallbackPolicy.Stage.FORMAT,
        )
        assertEquals(refreshed.url, synced.url)
        assertTrue(synced.options.formatSelector.contains("height<=360"))
        // Unvalidated networks never release parked tasks.
        assertFalse(
            NetworkResumePolicy.shouldRelease(
                hasInternet = true,
                validated = false,
                lastReleaseAtMillis = 0,
                nowMillis = 100_000,
            ),
        )
        assertEquals(
            3_000L,
            NetworkResumePolicy.debounceDelayMillis(100_000, 102_000),
        )
    }

}
