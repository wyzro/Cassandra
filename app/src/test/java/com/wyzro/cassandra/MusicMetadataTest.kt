package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.CommandBuilder
import com.wyzro.cassandra.core.engine.CommandContext
import com.wyzro.cassandra.core.engine.CoverArt
import com.wyzro.cassandra.core.engine.LrclibLyricsProvider
import com.wyzro.cassandra.core.engine.LyricsFetcher
import com.wyzro.cassandra.core.engine.LyricsOvhProvider
import com.wyzro.cassandra.core.engine.LyricsProvider
import com.wyzro.cassandra.core.engine.LyricsQuery
import com.wyzro.cassandra.core.engine.LyricsResult
import com.wyzro.cassandra.core.engine.cleanArtistName
import com.wyzro.cassandra.core.engine.cleanTrackTitle
import com.wyzro.cassandra.core.engine.isSyncedLyrics
import com.wyzro.cassandra.core.engine.parseLrclib
import com.wyzro.cassandra.core.engine.parseLyricsOvh
import com.wyzro.cassandra.core.engine.stripSyncedLyrics
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.LyricsMode
import com.wyzro.cassandra.core.storage.collectPublishFiles
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicMetadataTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun parsesLrclibRecordAndSearchRanking() {
        val record = parseLrclib(
            """
            {"trackName":"Song","artistName":"Artist","duration":200,
             "instrumental":false,"plainLyrics":"first\nsecond",
             "syncedLyrics":"[00:01.00] first\n[00:03.50] second"}
            """.trimIndent(),
            durationSeconds = 200,
        )
        assertNotNull(record)
        assertEquals("first\nsecond", record!!.plain)
        assertEquals("lrclib", record.provider)
        assertTrue(isSyncedLyrics(record.synced))
        assertEquals(record.synced, record.sidecarText)
        assertEquals("first\nsecond", record.embedText)

        val search = parseLrclib(
            """
            [{"duration":400,"plainLyrics":"plain only","syncedLyrics":null},
             {"duration":201,"plainLyrics":"","syncedLyrics":"[00:01.00] synced"},
             {"duration":200,"instrumental":true,"plainLyrics":"x"}]
            """.trimIndent(),
            durationSeconds = 200,
        )
        assertNotNull(search)
        assertEquals("[00:01.00] synced", search!!.synced)
        assertEquals("synced", search.embedText)

        assertNull(parseLrclib("not json"))
        assertNull(parseLrclib("""{"instrumental":true,"plainLyrics":"x"}"""))
        assertNull(parseLrclib("""{"plainLyrics":"","syncedLyrics":null}"""))
    }

    @Test
    fun parsesLyricsOvhAndStripsSyncedText() {
        val result = parseLyricsOvh("""{"lyrics":"one\r\n\r\n\r\ntwo  \n"}""")
        assertNotNull(result)
        assertEquals("one\n\ntwo", result!!.plain)
        assertEquals("lyrics.ovh", result.provider)
        assertNull(parseLyricsOvh("""{"error":"No lyrics found"}"""))
        assertNull(parseLyricsOvh("[]"))

        val stripped = stripSyncedLyrics(
            "[ti:Song]\n[ar:Artist]\n[00:01.00] first line\n" +
                "[00:03.50][00:05.00] second line\n",
        )
        assertEquals("first line\nsecond line", stripped)
        assertFalse(isSyncedLyrics("plain text"))
    }

    @Test
    fun fetcherFallsBackAndFailsSoft() {
        val query = LyricsQuery(title = "Song", artist = "Artist")
        val fetcher = LyricsFetcher(
            listOf(
                LyricsProvider { throw IllegalStateException("down") },
                LyricsProvider { LyricsResult() },
                LyricsProvider { LyricsResult(plain = "found", provider = "test") },
                LyricsProvider { LyricsResult(plain = "later", provider = "test") },
            ),
        )
        assertEquals("found", fetcher.fetch(query)?.plain)
        assertNull(
            LyricsFetcher(listOf(LyricsProvider { null }))
                .fetch(LyricsQuery(title = "")),
        )
    }

    @Test
    fun providersBuildDocumentedKeylessUrls() {
        val requested = mutableListOf<String>()
        val lrclib = LrclibLyricsProvider { url ->
            requested += url
            if ("/api/get?" in url) {
                null
            } else {
                """[{"duration":200,"plainLyrics":"words","syncedLyrics":""}]"""
            }
        }
        val result = lrclib.fetch(
            LyricsQuery(
                title = "My Song",
                artist = "The Artist",
                album = "The Album",
                durationSeconds = 200,
            ),
        )
        assertEquals("words", result?.plain)
        assertEquals(2, requested.size)
        assertTrue(requested[0].startsWith("https://lrclib.net/api/get?"))
        assertTrue("track_name=My+Song" in requested[0])
        assertTrue("album_name=The+Album" in requested[0])
        assertTrue("duration=200" in requested[0])
        assertTrue(requested[1].startsWith("https://lrclib.net/api/search?"))

        val ovhUrls = mutableListOf<String>()
        val ovh = LyricsOvhProvider { url ->
            ovhUrls += url
            """{"lyrics":"words"}"""
        }
        assertEquals(
            "words",
            ovh.fetch(LyricsQuery(title = "My Song", artist = "The Artist"))?.plain,
        )
        assertEquals(
            "https://api.lyrics.ovh/v1/The%20Artist/My%20Song",
            ovhUrls.single(),
        )
        assertNull(ovh.fetch(LyricsQuery(title = "My Song")))
    }

    @Test
    fun queryCleansPackagingAndKeepsOriginalSpec() {
        assertEquals(
            "Summer Song",
            cleanTrackTitle("Summer Song (Official Video) [HD]"),
        )
        assertEquals("Harbor Lights", cleanArtistName("Harbor Lights - Topic"))
        assertEquals("A", cleanArtistName("A feat. B"))

        val spec = DownloadSpec(
            url = "https://example.com/watch",
            title = "Harbor Lights - Summer Song (Official Audio)",
            uploader = "",
            durationSeconds = 222,
            options = DownloadOptions(
                mode = DownloadMode.AUDIO,
                lyricsMode = LyricsMode.BOTH,
                metadataAlbum = "Coast",
            ),
        )
        val query = LyricsQuery.fromSpec(spec)
        assertEquals("Summer Song", query.title)
        assertEquals("Harbor Lights", query.artist)
        assertEquals("Coast", query.album)
        assertEquals(222L, query.durationSeconds)
        // Provenance: lookup hints never rewrite the stored specification.
        assertEquals(
            "Harbor Lights - Summer Song (Official Audio)",
            spec.title,
        )

        val edited = LyricsQuery.fromSpec(
            spec.copy(
                options = spec.options.copy(
                    metadataTitle = "Edited Title",
                    metadataArtist = "Edited Artist",
                ),
            ),
        )
        assertEquals("Edited Title", edited.title)
        assertEquals("Edited Artist", edited.artist)
    }

    @Test
    fun commandEmbedsEditedFieldsAndLyricsWithSafeQuoting() {
        val lyrics = LyricsResult(
            plain = "it's a line\nsecond: 100% %(title)s \\ end",
            synced = "[00:01.00] it's a line",
            provider = "lrclib",
        )
        val spec = DownloadSpec(
            url = "https://example.com/song",
            title = "Original",
            options = DownloadOptions(
                mode = DownloadMode.AUDIO,
                audioFormat = "mp3",
                embedMetadata = false,
                lyricsMode = LyricsMode.BOTH,
                metadataTitle = "It's: Mine",
                metadataArtist = "A & B",
                metadataAlbum = "Alb 'um'",
            ),
        )
        val arguments = CommandBuilder.downloadArguments(
            spec,
            CommandContext(
                outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s",
                lyrics = lyrics,
            ),
        )
        assertTrue(arguments.contains("--embed-metadata"))
        val index = arguments.indexOf("--postprocessor-args")
        assertTrue(index >= 0)
        assertEquals(
            "Metadata:-metadata title='It'\\''s: Mine' " +
                "-metadata artist='A & B' " +
                "-metadata album='Alb '\\''um'\\''' " +
                "-metadata lyrics='it'\\''s a line\n" +
                "second: 100% %(title)s \\ end'",
            arguments[index + 1],
        )
        assertEquals("'a'\\''b'", CommandBuilder.shellQuote("a'b"))
        assertEquals("'plain'", CommandBuilder.shellQuote("plain"))

        // Sidecar-only mode writes no embedded lyrics entry.
        val sidecarOnly = CommandBuilder.downloadArguments(
            spec.copy(
                options = spec.options.copy(
                    lyricsMode = LyricsMode.SIDECAR,
                    metadataTitle = "",
                    metadataArtist = "",
                    metadataAlbum = "",
                ),
            ),
            CommandContext(
                outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s",
                lyrics = lyrics,
            ),
        )
        assertFalse(sidecarOnly.contains("--postprocessor-args"))

        // The fail-soft retry drops the whole music embedding.
        val dropped = CommandBuilder.downloadArguments(
            spec,
            CommandContext(
                outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s",
                lyrics = lyrics,
                includeMusicMetadata = false,
            ),
        )
        assertFalse(dropped.contains("--postprocessor-args"))
        assertFalse(dropped.contains("--embed-metadata"))
    }

    @Test
    fun modelRoundTripsMusicFieldsAndReadsOldJson() {
        val options = DownloadOptions(
            mode = DownloadMode.AUDIO,
            lyricsMode = LyricsMode.BOTH,
            metadataTitle = "Title",
            metadataArtist = "Artist",
            metadataAlbum = "Album",
            coverArtUrl = "https://example.com/cover.jpg",
        )
        val decoded = json.decodeFromString<DownloadOptions>(
            json.encodeToString(options),
        )
        assertEquals(options, decoded)
        assertEquals(LyricsMode.BOTH, decoded.lyricsMode)
        assertEquals(
            options.copy(metadataTitle = "Other"),
            decoded.copy(metadataTitle = "Other"),
        )

        val old = json.decodeFromString<DownloadOptions>(
            """{"mode":"AUDIO","audioFormat":"mp3"}""",
        )
        assertEquals(LyricsMode.OFF, old.lyricsMode)
        assertEquals("", old.metadataTitle)
        assertEquals("", old.coverArtUrl)

        val grouped = json.decodeFromString<DownloadOptions>(
            """{"metadata":{"lyricsMode":"SIDECAR","metadataArtist":"A"}}""",
        )
        assertEquals(LyricsMode.SIDECAR, grouped.lyricsMode)
        assertEquals("A", grouped.metadataArtist)
    }

    @Test
    fun coverValidationSniffingAndEmbedCommand() {
        assertTrue(Urls.isValidCoverArtUrl("https://example.com/cover.jpg"))
        assertTrue(Urls.isValidCoverArtUrl("https://example.com/image?id=1"))
        assertFalse(Urls.isValidCoverArtUrl("http://example.com/cover.jpg"))
        assertFalse(Urls.isValidCoverArtUrl("https://user:pass@example.com/c.jpg"))
        assertFalse(Urls.isValidCoverArtUrl("https://example.com:8443/c.jpg"))
        assertFalse(Urls.isValidCoverArtUrl("not a url"))
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(coverArtUrl = "http://example.com/c.jpg"),
            ),
        )
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(metadataTitle = "x".repeat(301)),
            ),
        )
        assertNull(
            Arguments.validateOptions(
                DownloadOptions(
                    metadataTitle = "Title",
                    coverArtUrl = "https://example.com/c.jpg",
                ),
            ),
        )

        assertEquals(
            "jpg",
            CoverArt.imageExtension(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0),
            ),
        )
        assertEquals(
            "png",
            CoverArt.imageExtension(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0),
            ),
        )
        assertEquals(
            "webp",
            CoverArt.imageExtension(
                "RIFF0000WEBP".toByteArray(Charsets.US_ASCII),
            ),
        )
        assertNull(CoverArt.imageExtension("<html>".toByteArray()))

        val mp3 = CoverArt.embedCommand(
            "ffmpeg",
            File("/tmp/song.mp3"),
            File("/tmp/cover.jpg"),
            File("/tmp/out.mp3"),
        )
        assertNotNull(mp3)
        assertTrue(mp3!!.containsAll(listOf("-map", "0:a", "-map", "1:v")))
        assertTrue(mp3.contains("comment=Cover (front)"))
        val m4a = CoverArt.embedCommand(
            "ffmpeg",
            File("/tmp/song.m4a"),
            File("/tmp/cover.png"),
            File("/tmp/out.m4a"),
        )
        assertTrue(m4a!!.contains("attached_pic"))
        assertNull(
            CoverArt.embedCommand(
                "ffmpeg",
                File("/tmp/song.wav"),
                File("/tmp/cover.png"),
                File("/tmp/out.wav"),
            ),
        )
    }

    @Test
    fun publisherSkipsInternalCoverButKeepsSidecar() {
        val root = Files.createTempDirectory("cassandra-music").toFile()
        try {
            File(root, "song.mp3").writeText("audio")
            File(root, "song.lrc").writeText("[00:01.00] words")
            File(root, ".cassandra-cover.jpg").writeText("image")
            File(root, ".cassandra-cover-out.mp3").writeText("temp")
            val collected = collectPublishFiles(root, emptyList())
                .map { it.name }
                .toSet()
            assertEquals(setOf("song.mp3", "song.lrc"), collected)
        } finally {
            root.deleteRecursively()
        }
    }
}
