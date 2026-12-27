package com.wyzro.cassandra.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AdvancedDefaultsTest {
    private val defaults = DownloadOptions(
        mode = DownloadMode.AUDIO,
        preset = QualityPreset.P720,
        filenameTemplate = "%(uploader)s/%(title)s.%(ext)s",
        matchFilters = "duration>60",
        retries = 3,
        userAgent = "agent",
        continueDownload = false,
        embedMetadata = false,
    )

    @Test
    fun seedingTakesAdvancedDefaultsAndKeepsFrequentChoices() {
        val seeded = DownloadOptions(
            mode = DownloadMode.VIDEO,
            preset = QualityPreset.P1080,
            metadataTitle = "Title",
            writeSubtitles = true,
            matchFilters = "stale",
            retries = 99,
        ).withAdvancedDefaults(defaults, defaultsWin = true)

        assertEquals(DownloadMode.VIDEO, seeded.mode)
        assertEquals(QualityPreset.P1080, seeded.preset)
        assertEquals("Title", seeded.metadataTitle)
        assertEquals(true, seeded.writeSubtitles)
        assertEquals("duration>60", seeded.matchFilters)
        assertEquals(3, seeded.retries)
        assertEquals("agent", seeded.userAgent)
        assertEquals(false, seeded.continueDownload)
        assertEquals(false, seeded.embedMetadata)
        assertEquals("%(uploader)s/%(title)s.%(ext)s", seeded.filenameTemplate)
    }

    @Test
    fun enqueueMergeKeepsExplicitValuesAndFillsTheRest() {
        val merged = DownloadOptions(
            matchFilters = "duration<30",
            filenameTemplate = "My file.%(ext)s",
            customArguments = "--no-mtime",
        ).withAdvancedDefaults(defaults, defaultsWin = false)

        assertEquals("duration<30", merged.matchFilters)
        assertEquals("My file.%(ext)s", merged.filenameTemplate)
        assertEquals("--no-mtime", merged.customArguments)
        assertEquals(3, merged.retries)
        assertEquals("agent", merged.userAgent)
        assertEquals(false, merged.continueDownload)
    }

    @Test
    fun stockOptionsHaveNoActiveAdvancedDefaults() {
        assertEquals(0, DownloadOptions().activeAdvancedDefaultCount())
        assertEquals(6, defaults.activeAdvancedDefaultCount())
    }
}
