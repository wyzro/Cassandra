package com.wyzro.cassandra

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.EnqueueDownloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickDownloadLogicTest {

    @Test
    fun sharedTextPrefersProcessTextThenTextSubjectData() {
        assertEquals(
            "process",
            sharedTextFrom(" process ", "text", "subject", "data"),
        )
        assertEquals("text", sharedTextFrom(" ", "text", "subject", "data"))
        assertEquals("subject", sharedTextFrom(null, "", "subject", "data"))
        assertEquals(
            "https://a.example/watch",
            sharedTextFrom(null, null, null, "https://a.example/watch"),
        )
        assertEquals("", sharedTextFrom(null, " ", "", null))
    }

    @Test
    fun urlsAreExtractedFromSharedText() {
        assertEquals(
            listOf("https://a.example/watch?v=1"),
            quickDownloadUrls("watch this https://a.example/watch?v=1 now"),
        )
        assertEquals(
            listOf(
                "https://a.example/1",
                "https://b.example/2",
            ),
            quickDownloadUrls("https://a.example/1 and https://b.example/2"),
        )
    }

    @Test
    fun plainTextBecomesSearchAndBlankStaysEmpty() {
        assertEquals(
            listOf("ytsearch5:lofi beats"),
            quickDownloadUrls("lofi beats"),
        )
        assertEquals(
            listOf("ytsearch10:cats"),
            quickDownloadUrls("ytsearch10:cats"),
        )
        assertTrue(quickDownloadUrls("   ").isEmpty())
        assertTrue(quickDownloadUrls("").isEmpty())
    }

    @Test
    fun savedPresetAppliesOverDefaultsAndClearsFormatSelector() {
        val defaults = DownloadOptions(formatSelector = "best[height<=720]")
        val capped = quickDownloadOptions(defaults, "P720")
        assertEquals(QualityPreset.P720, capped.preset)
        assertEquals("", capped.formatSelector)

        val fallback = quickDownloadOptions(defaults, "not-a-preset")
        assertEquals(QualityPreset.BEST, fallback.preset)
        assertEquals("", fallback.formatSelector)
    }

    // Shared social links enqueue as ordinary history-bound tasks:
    // incognito follows the setting only, never the source site.
    @Test
    fun socialSharePlanKeepsHistoryFlags() {
        val urls = quickDownloadUrls(
            "watch https://www.tiktok.com/@user/video/7300 and " +
                "https://www.instagram.com/reel/abc/",
        )
        val plan = EnqueueDownloads.planUrls(
            settings = AppSettings(),
            urls = urls,
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        assertEquals(2, plan.specs.size)
        assertTrue(plan.specs.none { it.incognito })
        assertEquals(
            listOf("tiktok.com", "instagram.com"),
            plan.specs.map { it.title },
        )

        val incognitoPlan = EnqueueDownloads.planUrls(
            settings = AppSettings(incognito = true),
            urls = urls,
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        assertTrue(incognitoPlan.specs.all { it.incognito })
    }
}
