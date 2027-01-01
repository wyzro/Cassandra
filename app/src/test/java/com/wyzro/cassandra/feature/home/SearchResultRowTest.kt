package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultRowTest {
    private fun entry(uploader: String = "", durationSeconds: Long = 0) =
        PlaylistEntry(
            id = "abc",
            url = "https://example.com/watch?v=abc",
            title = "Title",
            durationSeconds = durationSeconds,
            uploader = uploader,
        )

    @Test
    fun supportingShowsChannelAndDurationOnly() {
        assertEquals(
            "Channel · 3:25",
            searchResultSupporting(entry("Channel", 205)),
        )
    }

    @Test
    fun targetIsBlankWhenResultHasNoUsableLink() {
        val noLink = PlaylistEntry(id = "", url = "", title = "Title")
        assertTrue(
            searchResultTarget(SearchSource.SOUNDCLOUD, noLink).isBlank(),
        )
        assertTrue(
            searchResultTarget(SearchSource.YOUTUBE, noLink).isBlank(),
        )
        val idWithoutUrl =
            PlaylistEntry(id = "abc", url = "", title = "Title")
        assertTrue(
            searchResultTarget(
                SearchSource.SOUNDCLOUD,
                idWithoutUrl,
            ).isBlank(),
        )
    }

    @Test
    fun targetPrefersDirectLinkOverProviderId() {
        assertEquals(
            "https://example.com/watch?v=abc",
            searchResultTarget(SearchSource.YOUTUBE, entry()),
        )
    }

    @Test
    fun targetFallsBackToProviderId() {
        val idOnly = PlaylistEntry(id = "abc", url = "", title = "Title")
        assertEquals(
            "https://www.youtube.com/watch?v=abc",
            searchResultTarget(SearchSource.YOUTUBE, idOnly),
        )
        assertEquals(
            "https://music.youtube.com/watch?v=abc",
            searchResultTarget(SearchSource.YOUTUBE_MUSIC, idOnly),
        )
    }

    @Test
    fun supportingOmitsMissingParts() {
        assertEquals("Channel", searchResultSupporting(entry("Channel")))
        assertEquals("0:09", searchResultSupporting(entry(durationSeconds = 9)))
        assertEquals("", searchResultSupporting(entry()))
    }
}
