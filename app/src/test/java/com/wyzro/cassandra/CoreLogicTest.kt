package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.CommandBuilder
import com.wyzro.cassandra.core.engine.CommandContext
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.ProgressParser
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraBackup
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class CoreLogicTest {
    @Test
    fun extractsAndNormalizesUrls() {
        val urls = Urls.extract(
            "Watch https://www.youtube.com/watch?v=abc, then www.example.co.uk/video).",
        )
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=abc",
                "https://www.example.co.uk/video",
            ),
            urls,
        )
        assertEquals("youtube.com", Urls.siteKey(urls.first()))
        assertEquals("example.co.uk", Urls.siteKey(urls.last()))
        assertTrue(Urls.isSupportedInput("ytsearch5:cassandra"))
        assertTrue(Urls.isSupportedInput("scsearch20:lofi"))
        assertTrue(Urls.isSupportedInput("bilisearch:music"))
        assertTrue(Urls.isSupportedInput("nicosearch10:vocaloid"))
        assertFalse(Urls.isSupportedInput("ytsearching:cassandra"))
        assertFalse(Urls.isSupportedInput("file:///tmp/video.mp4"))
    }

    @Test
    fun buildsSearchQueriesForSupportedSources() {
        assertEquals("ytsearch20:lofi beats", SearchSource.YOUTUBE.query("  lofi beats "))
        assertEquals("scsearch20:lofi", SearchSource.SOUNDCLOUD.query("lofi"))
        assertEquals("bilisearch:music", SearchSource.BILIBILI.query("music", limit = 0))
        assertTrue(SearchSource.isSearchInput("nicosearch:vocaloid"))
        assertFalse(SearchSource.isSearchInput("https://example.com/video"))
    }

    @Test
    fun detectsDuplicatesRetentionAndPresetEstimates() {
        fun task(id: String, size: Long, completed: Long) = DownloadTaskEntity(
            id = id,
            url = "https://www.youtube.com/watch?v=abc",
            title = "Video",
            extractor = "youtube",
            mediaId = "abc",
            specJson = "{}",
            specHash = id,
            status = "COMPLETED",
            phase = "COMPLETED",
            outputSizeBytes = size,
            createdAtMillis = completed,
            updatedAtMillis = completed,
            completedAtMillis = completed,
        )
        val now = 100L * 24 * 60 * 60 * 1000
        val tasks = listOf(task("a", 100, now - 40L * 24 * 60 * 60 * 1000), task("b", 300, now))
        val groups = LibraryInsights.duplicateGroups(tasks)
        assertEquals(1, groups.size)
        assertEquals("b", groups.first().keep.id)
        assertEquals(100L, groups.first().reclaimableBytes)
        assertEquals(1, LibraryInsights.retentionCandidates(tasks, 30, now).size)
        val formats = listOf(
            MediaFormat(
                formatId = "136",
                height = 720,
                videoCodec = "avc1",
                fileSizeBytes = 70_000_000,
            ),
            MediaFormat(
                formatId = "137",
                height = 1080,
                videoCodec = "avc1",
                fileSizeBytes = 130_000_000,
            ),
            MediaFormat(
                formatId = "140",
                audioCodec = "mp4a",
                audioBitrateKbps = 128.0,
                fileSizeBytes = 10_000_000,
            ),
        )
        assertEquals(
            80_000_000L,
            LibraryInsights.estimatePresetBytes(formats, QualityPreset.P720),
        )
    }

    @Test
    fun tokenizesQuotedArgumentsAndBlocksDangerousOptions() {
        assertEquals(
            listOf("--format", "bv*[height<=720]+ba", "--match-title", "hello world"),
            Arguments.tokenize("--format 'bv*[height<=720]+ba' --match-title \"hello world\""),
        )
        assertNotNull(Arguments.validateCustomArguments(listOf("--exec", "rm -rf /")))
        assertNotNull(Arguments.validateCustomArguments(listOf("--output=/tmp/%(title)s.%(ext)s")))
        assertNotNull(Arguments.validateCustomArguments(listOf("file:///tmp/video.mp4")))
        assertNull(Arguments.validateCustomArguments(listOf("--format", "best")))
    }

    @Test
    fun buildsTypedVideoAudioAndSubtitleCommands() {
        val context = CommandContext(
            outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s",
            cookieFile = File("/tmp/cassandra/cookies.txt"),
        )
        val video = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(
                    preset = QualityPreset.P720,
                    writeSubtitles = true,
                    subtitleLanguages = "en,id",
                    sponsorBlockMode = com.wyzro.cassandra.core.model.SponsorBlockMode.REMOVE,
                ),
            ),
            context,
        )
        assertTrue(video.containsAll(listOf("--format", "bv*[height<=720]+ba/b[height<=720]/bv*+ba/b")))
        assertTrue(video.contains("--write-subs"))
        assertTrue(video.containsAll(listOf("--sub-langs", "en,id")))
        assertTrue(video.contains("--sponsorblock-remove"))
        assertTrue(video.containsAll(listOf("--cookies", "/tmp/cassandra/cookies.txt")))
        assertFalse(video.contains("--js-runtimes"))

        val audio = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/audio",
                options = DownloadOptions(
                    mode = DownloadMode.AUDIO,
                    audioFormat = "mp3",
                    audioQuality = "192K",
                ),
            ),
            context,
        )
        assertTrue(audio.contains("--extract-audio"))
        assertTrue(audio.containsAll(listOf("--audio-format", "mp3")))
        assertTrue(audio.containsAll(listOf("--audio-quality", "192K")))

        val subtitles = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(
                    mode = DownloadMode.SUBTITLES,
                    writeAutoSubtitles = true,
                ),
            ),
            context,
        )
        assertTrue(subtitles.contains("--skip-download"))
        assertTrue(subtitles.contains("--write-subs"))
        assertTrue(subtitles.contains("--write-auto-subs"))
    }

    @Test
    fun customCommandKeepsCassandraOutputAndProgressBaseline() {
        val arguments = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(
                    mode = DownloadMode.CUSTOM,
                    customCommand = "--format best {url}",
                ),
            ),
            CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
        )
        assertTrue(arguments.containsAll(listOf("--output", "/tmp/cassandra/%(title)s.%(ext)s")))
        assertTrue(arguments.any { it.startsWith("download:${CommandBuilder.PROGRESS_PREFIX}") })
        assertTrue(arguments.containsAll(listOf("--format", "best")))
        assertFalse(arguments.contains("{url}"))

        try {
            CommandBuilder.downloadArguments(
                DownloadSpec(
                    url = "https://example.com/video",
                    options = DownloadOptions(
                        mode = DownloadMode.CUSTOM,
                        customCommand = "--exec 'echo unsafe'",
                    ),
                ),
                CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
            )
            fail("Dangerous custom command should be rejected")
        } catch (_: IllegalArgumentException) {
            assertTrue(true)
        }
    }

    @Test
    fun parsesSentinelAndPhaseProgress() {
        val progress = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}500|1000|1000|250.0|2|3|10",
            EngineProgress(),
        )
        assertNotNull(progress)
        assertEquals(50f, progress!!.percent, 0.01f)
        assertEquals(500L, progress.downloadedBytes)
        assertEquals(1000L, progress.totalBytes)
        assertEquals(250L, progress.speedBytesPerSecond)
        assertEquals(2L, progress.etaSeconds)

        val merging = ProgressParser.parse("[Merger] Merging formats into file.mp4", progress)
        assertEquals(DownloadPhase.MERGING, merging?.phase)
    }

    @Test
    fun classifiesAndRedactsErrors() {
        val cookieError = ErrorClassifier.classify(
            "ERROR: The provided YouTube account cookies are no longer valid. " +
                "Cookie: SID=secret; po_token=abc123",
            1,
        )
        assertEquals(ErrorKind.COOKIE_INVALID, cookieError.kind)
        assertTrue(cookieError.needsCookies)
        assertFalse(cookieError.technicalDetail.contains("secret"))
        assertFalse(cookieError.technicalDetail.contains("abc123"))

        val drm = ErrorClassifier.classify("This video is DRM protected", 1)
        assertEquals(ErrorKind.DRM, drm.kind)
        assertFalse(drm.retryable)

        val redacted = Redaction.redact(
            "https://user:pass@example.com/video?token=abc&signature=def --proxy http://u:p@host:8080",
        )
        assertFalse(redacted.contains("pass"))
        assertFalse(redacted.contains("abc"))
        assertFalse(redacted.contains("def"))
        assertFalse(redacted.contains("u:p@host"))
    }

    @Test
    fun freshRetryDecisionForRejectedMediaUrl() {
        val classified = ErrorClassifier.classify("ERROR: HTTP Error 403: Forbidden", 1)
        assertEquals(ErrorKind.FORBIDDEN, classified.kind)
        assertTrue(ErrorClassifier.shouldFreshRetry(classified.kind, 0))
        assertTrue(ErrorClassifier.shouldFreshRetry(classified.kind, 1))
        assertFalse(ErrorClassifier.shouldFreshRetry(classified.kind, 2))
        assertTrue(ErrorClassifier.shouldFreshRetry(ErrorKind.FORMAT_UNAVAILABLE, 0))
        assertFalse(ErrorClassifier.shouldFreshRetry(ErrorKind.NETWORK, 0))
        assertFalse(ErrorClassifier.shouldFreshRetry(ErrorKind.AUTH_REQUIRED, 0))
    }

    @Test
    fun parsesAndGeneratesNetscapeCookies() {
        val records = listOf(
            CookieRecord(
                domain = ".youtube.com",
                includeSubdomains = true,
                path = "/",
                secure = true,
                expiresAtSeconds = 1_900_000_000,
                name = "SID",
                value = "secret-value",
                httpOnly = true,
            ),
            CookieRecord(
                domain = "www.youtube.com",
                includeSubdomains = false,
                path = "/watch",
                secure = true,
                expiresAtSeconds = 0,
                name = "PREF",
                value = "tz=Asia/Singapore",
            ),
        )
        val generated = NetscapeCookies.generate(records)
        assertTrue(generated.startsWith("# Netscape HTTP Cookie File"))
        assertTrue(generated.contains("#HttpOnly_.youtube.com\tTRUE\t/\tTRUE"))
        val parsed = NetscapeCookies.parse(generated)
        assertEquals(records, parsed)
        val preview = NetscapeCookies.preview(generated)
        assertEquals(listOf("www.youtube.com", "youtube.com"), preview.domains)
        assertEquals(1_900_000_000_000L, preview.earliestExpiryMillis)
    }

    @Test
    fun parsesSingleAndPlaylistMetadata() {
        val parser = ProbeParser(Json { ignoreUnknownKeys = true })
        val single = parser.parse(
            """
            {
              "id": "abc",
              "title": "Cassandra test",
              "webpage_url": "https://example.com/watch/abc",
              "extractor": "example",
              "duration": 125,
              "thumbnail": "https://example.com/thumb.jpg",
              "formats": [
                {
                  "format_id": "720",
                  "ext": "mp4",
                  "height": 720,
                  "vcodec": "avc1",
                  "acodec": "mp4a",
                  "filesize_approx": 123456
                }
              ],
              "subtitles": {
                "en": [{"ext": "vtt", "name": "English"}]
              },
              "automatic_captions": {
                "id": [{"ext": "srt", "name": "Indonesian"}]
              },
              "chapters": [
                {"title": "Intro", "start_time": 0, "end_time": 10}
              ]
            }
            """.trimIndent(),
        )
        assertEquals("Cassandra test", single.title)
        assertEquals(1, single.formats.size)
        assertEquals(720, single.formats.first().height)
        assertEquals(2, single.subtitles.size)
        assertEquals(1, single.chapters.size)
        assertFalse(single.isPlaylist)

        val playlist = parser.parse(
            """
            {
              "id": "playlist-id",
              "title": "Playlist",
              "extractor": "example",
              "entries": [
                {"id": "one", "title": "One", "webpage_url": "https://example.com/one"},
                {"id": "two", "title": "Two", "url": "https://example.com/two"}
              ]
            }
            """.trimIndent(),
        )
        assertTrue(playlist.isPlaylist)
        assertEquals(2, playlist.playlistEntries.size)
        assertEquals(2, playlist.playlistEntries.last().index)
    }

    @Test
    fun formatsValuesAndSerializesSettingsBackup() {
        assertEquals("1.0 KB", Formatting.bytes(1024))
        assertEquals("1:02:03", Formatting.duration(3723))
        assertEquals("42%", Formatting.percent(42.4f))

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
        val settings = AppSettings(
            destinationLabel = "Movies",
            maxConcurrentDownloads = 3,
            incognito = true,
        )
        val decodedSettings = json.decodeFromString<AppSettings>(json.encodeToString(settings))
        assertEquals(settings, decodedSettings)

        val backup = CassandraBackup(
            exportedAtMillis = 123,
            settings = settings,
        )
        val decodedBackup = json.decodeFromString<CassandraBackup>(json.encodeToString(backup))
        assertEquals(backup, decodedBackup)
    }

    @Test
    fun destinationForUsesFolderByTypeWithFallback() {
        val settings = AppSettings(
            destinationUri = "content://default",
            videoDestinationUri = "content://video",
            audioDestinationUri = "content://audio",
        )
        assertEquals("content://video", settings.destinationFor(DownloadMode.VIDEO))
        assertEquals("content://audio", settings.destinationFor(DownloadMode.AUDIO))
        assertEquals("content://default", settings.destinationFor(DownloadMode.SUBTITLES))
        assertEquals("content://default", settings.destinationFor(DownloadMode.CUSTOM))
        val fallback = AppSettings(destinationUri = "content://default")
        assertEquals("content://default", fallback.destinationFor(DownloadMode.VIDEO))
        assertEquals("content://default", fallback.destinationFor(DownloadMode.AUDIO))
    }
}
