package com.wyzro.cassandra

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import org.junit.Assert.assertEquals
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
}
