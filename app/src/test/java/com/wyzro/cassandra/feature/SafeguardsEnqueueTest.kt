package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeguardsEnqueueTest {
    private val advancedDefaults = DownloadOptions(
        customArguments = "--no-mtime",
        useAria2c = true,
        cookieProfileId = "profile-1",
        poToken = "token",
        extractorArguments = "youtube:player_client=web",
        matchFilters = "duration>60",
    )

    @Test
    fun safeModeEnqueueIgnoresAdvancedDefaultsAndAppliesSitePreset() {
        val settings = AppSettings(
            safeMode = true,
            defaultOptions = advancedDefaults,
        )
        val plan = EnqueueDownloads.planUrls(
            settings = settings,
            urls = listOf("https://www.youtube.com/watch?v=1"),
            options = DownloadOptions(
                preset = QualityPreset.BEST,
                customArguments = "--restrict-filenames",
                useAria2c = true,
            ),
            meteredNetwork = false,
        )
        val options = plan.specs.single().options
        assertEquals(QualityPreset.COMPATIBILITY, options.preset)
        assertEquals("mp4", options.mergeOutputFormat)
        assertEquals("", options.customArguments)
        assertEquals("", options.extractorArguments)
        assertEquals("", options.poToken)
        assertNull(options.cookieProfileId)
        assertFalse(options.useAria2c)
        assertEquals("", options.matchFilters)
        // Stored defaults are not modified by planning.
        assertEquals("--no-mtime", settings.defaultOptions.customArguments)
    }

    @Test
    fun safeModeOffKeepsAdvancedDefaults() {
        val settings = AppSettings(defaultOptions = advancedDefaults)
        val plan = EnqueueDownloads.planUrls(
            settings = settings,
            urls = listOf("https://www.youtube.com/watch?v=1"),
            options = DownloadOptions(preset = QualityPreset.BEST),
            meteredNetwork = false,
        )
        val options = plan.specs.single().options
        assertEquals(QualityPreset.BEST, options.preset)
        assertEquals("--no-mtime", options.customArguments)
        assertTrue(options.useAria2c)
        assertEquals("profile-1", options.cookieProfileId)
    }

    @Test
    fun safeModeSoundCloudBecomesMp3Audio() {
        val plan = EnqueueDownloads.planUrls(
            settings = AppSettings(safeMode = true),
            urls = listOf("https://soundcloud.com/artist/track"),
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        val options = plan.specs.single().options
        assertEquals(DownloadMode.AUDIO, options.mode)
        assertEquals("mp3", options.audioFormat)
    }

    @Test
    fun enqueueCapsUrlsAndPlaylistEntries() {
        val urls = (1..LoadCaps.MAX_ENQUEUE_ITEMS + 25)
            .map { "https://example.test/$it" }
        val urlPlan = EnqueueDownloads.planUrls(
            settings = AppSettings(),
            urls = urls,
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        assertEquals(LoadCaps.MAX_ENQUEUE_ITEMS, urlPlan.specs.size)
        assertEquals(25, urlPlan.truncatedCount)

        val entries = (1..LoadCaps.MAX_ENQUEUE_ITEMS + 3).map { index ->
            PlaylistEntry(
                id = "$index",
                url = "https://example.test/$index",
                title = "Item $index",
                index = index,
            )
        }
        val playlistPlan = EnqueueDownloads.planMetadata(
            settings = AppSettings(),
            url = "https://example.test/playlist",
            metadata = MediaMetadata(
                title = "Playlist",
                playlistEntries = entries,
            ),
            selectedEntries = entries,
            options = DownloadOptions(),
        )
        assertEquals(LoadCaps.MAX_ENQUEUE_ITEMS, playlistPlan.specs.size)
        assertEquals(3, playlistPlan.truncatedCount)
    }
}
