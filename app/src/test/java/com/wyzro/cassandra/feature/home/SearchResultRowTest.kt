package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.model.PlaylistEntry
import org.junit.Assert.assertEquals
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
    fun supportingOmitsMissingParts() {
        assertEquals("Channel", searchResultSupporting(entry("Channel")))
        assertEquals("0:09", searchResultSupporting(entry(durationSeconds = 9)))
        assertEquals("", searchResultSupporting(entry()))
    }
}
