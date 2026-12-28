package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.EnqueueDownloads
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMetadataTest {
    @Test
    fun youtubeMusicFlatEntryDerivesThumbnailAndEnrichesAuthor() = runTest {
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"search","title":"search","extractor":"youtube:music:search_url",
             "entries":[{"_type":"url","id":"iLOq3u5LH0U","title":"Tarot",
             "url":"https://music.youtube.com/watch?v=iLOq3u5LH0U",
             "ie_key":"Youtube"}]}
            """.trimIndent(),
        )
        val entry = metadata.playlistEntries.single()
        assertEquals("Tarot", entry.title)
        assertEquals("", entry.uploader)
        assertEquals(
            "https://i.ytimg.com/vi/iLOq3u5LH0U/hqdefault.jpg",
            entry.thumbnailUrl,
        )
        val enriched = SearchMetadataEnricher.enrich(
            SearchSource.YOUTUBE_MUSIC,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            """{"title":"Tarot","author_name":"Feast - Topic",
               "thumbnail_url":"https://i.ytimg.com/vi/iLOq3u5LH0U/hqdefault.jpg"}"""
        }.single()
        assertEquals("Feast - Topic", enriched.uploader)
        assertTrue(enriched.thumbnailUrl.isNotBlank())
        val spec = EnqueueDownloads.planMetadata(
            settings = AppSettings(),
            url = enriched.url,
            metadata = metadata,
            selectedEntries = listOf(enriched),
            options = DownloadOptions(),
        ).specs.single()
        assertEquals("Tarot", spec.title)
        assertEquals(enriched.thumbnailUrl, spec.thumbnailUrl)
        assertEquals("Feast - Topic", spec.uploader)
    }

    @Test
    fun bilibiliFlatEntryEnrichesTitleAuthorThumbnailDuration() = runTest {
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"ani","title":"ani","extractor":"BiliBiliSearch",
             "entries":[{"_type":"url","id":"123456",
             "url":"https://www.bilibili.com/video/BV1n44y1Q7sc",
             "ie_key":"BiliBili"}]}
            """.trimIndent(),
        )
        val entry = metadata.playlistEntries.single()
        assertEquals("Untitled", entry.title)
        val enriched = SearchMetadataEnricher.enrich(
            SearchSource.BILIBILI,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            """{"code":0,"data":{"title":"Ani song",
               "pic":"http://i0.hdslb.com/bfs/archive/cover.jpg",
               "duration":214,"owner":{"name":"Uploader"}}}"""
        }.single()
        assertEquals("Ani song", enriched.title)
        assertEquals("Uploader", enriched.uploader)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover.jpg", enriched.thumbnailUrl)
        assertEquals(214, enriched.durationSeconds)
    }

    @Test
    fun youtubeAndSoundCloudEntriesKeepAuthorAndThumbnail() = runTest {
        val youtube = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"s","title":"s","extractor":"youtube:search","entries":[
             {"id":"w8pjAV8u2OE","title":".Feast - Tarot","uploader":".Feast",
              "channel":".Feast","duration":307,
              "url":"https://www.youtube.com/watch?v=w8pjAV8u2OE",
              "thumbnails":[{"url":"https://i.ytimg.com/vi/w8pjAV8u2OE/hq720.jpg",
              "width":720,"height":404}]}]}
            """.trimIndent(),
        ).playlistEntries.single()
        assertEquals(".Feast", youtube.uploader)
        assertEquals(307, youtube.durationSeconds)
        assertTrue(youtube.thumbnailUrl.contains("hq720"))
        val soundCloud = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"s","title":"s","extractor":"soundcloud:search","entries":[
             {"id":"1","title":".Feast - Tarot","uploader":"YusupKakuu",
              "duration":289.054,"url":"https://soundcloud.com/x/tarot",
              "thumbnails":[{"url":"https://i1.sndcdn.com/artworks-x-t500x500.jpg",
              "width":500,"height":500}]}]}
            """.trimIndent(),
        ).playlistEntries.single()
        assertEquals("YusupKakuu", soundCloud.uploader)
        assertEquals(289, soundCloud.durationSeconds)
        assertTrue(soundCloud.thumbnailUrl.contains("sndcdn"))
        var fetched = false
        val unchanged = SearchMetadataEnricher.enrich(
            SearchSource.YOUTUBE,
            listOf(youtube),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            fetched = true
            null
        }
        assertEquals(listOf(youtube), unchanged)
        assertEquals(false, fetched)
    }

    @Test
    fun socialProbeTitleAndThumbnailCarryIntoSpec() {
        val tiktok = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"7300000000000000000","title":"dance #fyp",
             "description":"dance #fyp","uploader":"creator",
             "channel":"Creator","creator":"Creator","duration":18,
             "extractor":"TikTok",
             "thumbnail":"https://p16-sign.tiktokcdn.com/cover.jpg",
             "webpage_url":"https://www.tiktok.com/@creator/video/7300000000000000000"}
            """.trimIndent(),
        )
        assertEquals("dance #fyp", tiktok.title)
        assertEquals("creator", tiktok.uploader)
        assertTrue(tiktok.thumbnailUrl.contains("tiktokcdn"))
        val spec = EnqueueDownloads.planMetadata(
            settings = AppSettings(),
            url = tiktok.webpageUrl,
            metadata = tiktok,
            selectedEntries = emptyList(),
            options = DownloadOptions(),
        ).specs.single()
        assertEquals("dance #fyp", spec.title)
        assertEquals(tiktok.thumbnailUrl, spec.thumbnailUrl)
        assertEquals("TikTok", spec.extractor)

        val instagram = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"ABC123","title":"Video by creator",
             "description":"caption line\nmore","uploader":"Creator Name",
             "channel":"creator","duration":8.7,"extractor":"Instagram",
             "thumbnail":"https://scontent.cdninstagram.com/cover.jpg",
             "webpage_url":"https://www.instagram.com/reel/ABC123/"}
            """.trimIndent(),
        )
        assertEquals("Video by creator", instagram.title)
        assertEquals("Creator Name", instagram.uploader)
        assertTrue(instagram.thumbnailUrl.contains("cdninstagram"))

        val descriptionOnly = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"x","description":"first line\nsecond","extractor":"TikTok",
             "uploader":"creator","thumbnail":"https://example.com/c.jpg"}
            """.trimIndent(),
        )
        assertEquals("first line", descriptionOnly.title)
    }

    @Test
    fun entryAuthorFallbacks() {
        val entry: PlaylistEntry = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"s","title":"s","entries":[
             {"id":"a","fulltitle":"Full","artist":"Artist",
              "url":"https://example.com/a"}]}
            """.trimIndent(),
        ).playlistEntries.single()
        assertEquals("Full", entry.title)
        assertEquals("Artist", entry.uploader)
    }

    @Test
    fun enrichmentRetriesUntilSuccessAndCaches() = runTest {
        val entry = PlaylistEntry(
            id = "retryVideo1",
            title = "Song",
            url = "https://music.youtube.com/watch?v=retryVideo1",
            thumbnailUrl = "https://i.ytimg.com/vi/retryVideo1/hqdefault.jpg",
        )
        var attempts = 0
        val enriched = SearchMetadataEnricher.enrich(
            SearchSource.YOUTUBE_MUSIC,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            attempts++
            if (attempts < 3) {
                null
            } else {
                """{"author_name":"Artist","thumbnail_url":"https://example.com/c.jpg"}"""
            }
        }.single()
        assertEquals(3, attempts)
        assertEquals("Artist", enriched.uploader)
        val cached = SearchMetadataEnricher.enrich(
            SearchSource.YOUTUBE_MUSIC,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            attempts++
            null
        }.single()
        assertEquals(3, attempts)
        assertEquals("Artist", cached.uploader)
    }

    @Test
    fun enrichmentFailureIsBoundedAndKeepsEntry() = runTest {
        val entry = PlaylistEntry(
            id = "BVfailcase1",
            title = "Untitled",
            url = "https://www.bilibili.com/video/BVfailcase1",
        )
        var attempts = 0
        val result = SearchMetadataEnricher.enrich(
            SearchSource.BILIBILI,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            attempts++
            null
        }.single()
        assertEquals(3, attempts)
        assertEquals(entry, result)
    }

    @Test
    fun youtubeMetadataProviderFailureFallsBackToOfficialThumbnail() = runTest {
        // Primary provider (oEmbed) fails on every bounded attempt and
        // the entry has no thumbnail; the official image CDN fallback
        // supplies it without another request.
        val entry = PlaylistEntry(
            id = "dQw4w9WgXcQ",
            title = "Song",
            url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
        )
        var attempts = 0
        val result = SearchMetadataEnricher.enrich(
            SearchSource.YOUTUBE_MUSIC,
            listOf(entry),
            dispatcher = StandardTestDispatcher(testScheduler),
        ) { _, _ ->
            attempts++
            null
        }.single()
        assertEquals(3, attempts)
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            result.thumbnailUrl,
        )
        assertEquals("Song", result.title)
    }

    @Test
    fun officialThumbnailRejectsImplausibleVideoIds() {
        assertEquals(
            "https://i.ytimg.com/vi/abc-DEF_123/hqdefault.jpg",
            SearchMetadataEnricher.officialYouTubeThumbnail("abc-DEF_123"),
        )
        assertEquals(null, SearchMetadataEnricher.officialYouTubeThumbnail("../etc"))
        assertEquals(null, SearchMetadataEnricher.officialYouTubeThumbnail("a/b"))
        assertEquals(null, SearchMetadataEnricher.officialYouTubeThumbnail(""))
        assertEquals(
            null,
            SearchMetadataEnricher.officialYouTubeThumbnail("x".repeat(21)),
        )
    }

    @Test
    fun genericProviderEntriesTolerateNullAndMissingFields() {
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"search","title":"search","extractor":"generic:search","entries":[
             {"id":"v1","title":"Vimeo clip","url":"https://vimeo.com/123",
              "uploader":null,"duration":null,"thumbnail":null,"thumbnails":[]},
             {"id":"x1","fulltitle":"Post video","webpage_url":"https://x.com/u/status/1",
              "creator":"Creator","duration":"42",
              "thumbnails":[{"url":"https://pbs.twimg.com/thumb.jpg","width":320,"height":180}]},
             {"title":"No link and no id"},
             null,
             {"id":"r1","url":"https://www.reddit.com/r/videos/comments/abc",
              "description":"Reddit title\nbody","channel":"subreddit"}]}
            """.trimIndent(),
        )
        assertEquals(3, metadata.playlistEntries.size)
        val vimeo = metadata.playlistEntries[0]
        assertEquals("Vimeo clip", vimeo.title)
        assertEquals("", vimeo.uploader)
        assertEquals("", vimeo.thumbnailUrl)
        assertEquals(0, vimeo.durationSeconds)
        val post = metadata.playlistEntries[1]
        assertEquals("Post video", post.title)
        assertEquals("Creator", post.uploader)
        assertEquals(42, post.durationSeconds)
        assertTrue(post.thumbnailUrl.contains("twimg"))
        val reddit = metadata.playlistEntries[2]
        assertEquals("Reddit title", reddit.title)
        assertEquals("subreddit", reddit.uploader)
    }

    @Test
    fun liveAndAvailabilityFieldsParse() {
        val metadata = ProbeParser(Json { ignoreUnknownKeys = true }).parse(
            """
            {"id":"live1","title":"Stream","extractor":"twitch:stream",
             "is_live":true,"was_live":false,"availability":"public",
             "webpage_url":"https://www.twitch.tv/example","duration":null,
             "formats":[{"format_id":"720p","ext":"mp4","height":720,
              "filesize":null,"filesize_approx":123456}]}
            """.trimIndent(),
        )
        assertTrue(metadata.isLive)
        assertEquals("public", metadata.availability)
        assertEquals(0, metadata.durationSeconds)
        assertEquals(123456, metadata.formats.single().approximateFileSizeBytes)
    }
}
