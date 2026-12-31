package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.toSummary
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineProgress
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.StorageTotals
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.SelectionActions
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.downloads.StorageInsights
import com.wyzro.cassandra.feature.downloads.StorageProjectionCache
import java.io.File
import java.io.Reader
import java.io.StringReader
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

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
        // Short and embed hosts share the youtube.com cookie profile.
        listOf(
            "https://youtu.be/cmGMlzXlbUQ",
            "https://www.youtu.be/cmGMlzXlbUQ",
            "https://music.youtube.com/watch?v=abc",
            "https://m.youtube.com/watch?v=abc",
            "https://www.youtube-nocookie.com/embed/abc",
            "https://youtube-nocookie.com/embed/abc",
        ).forEach { assertEquals(it, "youtube.com", Urls.siteKey(it)) }
        // Lookalikes never inherit the YouTube profile.
        assertEquals(
            "example.test",
            Urls.siteKey("https://youtu.be.example.test/abc"),
        )
        assertEquals(
            "notyoutube.com",
            Urls.siteKey("https://notyoutube.com/watch"),
        )
        assertEquals(
            "example.test",
            Urls.siteKey("https://youtube.com.example.test/watch"),
        )
        assertEquals("youtube.com", Urls.siteKey("ytsearch20:MrBeast"))
        assertEquals("soundcloud.com", Urls.siteKey("scsearch20:lofi"))
        assertEquals("youtube.com", Urls.siteKey("https://youtu.be./abc"))
        assertTrue(Urls.isSupportedInput("ytsearch5:cassandra"))
        assertTrue(Urls.isSupportedInput("scsearch20:lofi"))
        assertTrue(Urls.isSupportedInput("bilisearch:music"))
        assertTrue(Urls.isSupportedInput("nicosearch10:vocaloid"))
        assertFalse(Urls.isSupportedInput("ytsearching:cassandra"))
        assertFalse(Urls.isSupportedInput("file:///tmp/video.mp4"))
    }

    @Test
    fun siteKeyCanonicalizesAliasHosts() {
        val aliases = mapOf(
            "facebook.com" to listOf(
                "https://fb.watch/abc",
                "https://www.fb.watch/abc",
                "https://fb.watch./abc",
                "https://m.facebook.com/watch",
                "https://www.facebook.com/watch",
            ),
            "x.com" to listOf(
                "https://twitter.com/user/status/1",
                "https://mobile.twitter.com/user/status/1",
                "https://www.twitter.com/user",
                "https://mobile.x.com/user/status/1",
                "https://x.com/user/status/1",
            ),
            "bilibili.com" to listOf(
                "https://b23.tv/abc",
                "https://www.b23.tv/abc",
                "https://www.bilibili.com/video/abc",
                "https://m.bilibili.com/video/abc",
            ),
            "nicovideo.jp" to listOf(
                "https://nico.ms/sm1",
                "https://www.nico.ms/sm1",
                "https://www.nicovideo.jp/watch/sm1",
            ),
            "reddit.com" to listOf(
                "https://redd.it/abc",
                "https://www.redd.it/abc",
                "https://old.reddit.com/r/example",
                "https://www.reddit.com/r/example",
            ),
            "dailymotion.com" to listOf(
                "https://dai.ly/abc",
                "https://www.dai.ly/abc",
                "https://www.dailymotion.com/video/abc",
            ),
            "pinterest.com" to listOf(
                "https://pin.it/abc",
                "https://www.pin.it/abc",
                "https://www.pinterest.com/pin/1",
            ),
            "threads.com" to listOf(
                "https://threads.net/@user/post/1",
                "https://www.threads.net/@user",
                "https://threads.com/@user/post/1",
                "https://www.threads.com/@user",
            ),
            // Subdomains of the main host already share its identity.
            "soundcloud.com" to listOf("https://on.soundcloud.com/abc"),
            "twitch.tv" to listOf("https://clips.twitch.tv/abc"),
            "tiktok.com" to listOf(
                "https://vm.tiktok.com/abc",
                "https://vt.tiktok.com/abc",
                "https://m.tiktok.com/v/1",
            ),
            "instagram.com" to listOf(
                "https://m.instagram.com/reel/abc",
                "https://www.instagram.com/reel/abc",
            ),
            "vimeo.com" to listOf("https://player.vimeo.com/video/1"),
        )
        aliases.forEach { (canonical, urls) ->
            urls.forEach { url ->
                assertEquals(url, canonical, Urls.siteKey(url))
            }
        }
        // Threads and Instagram are separate sites.
        assertFalse(Urls.sameSite("threads.net", "instagram.com"))
        assertFalse(Urls.sameSite("threads.com", "m.instagram.com"))
        // Lookalike hosts never inherit an alias identity.
        listOf(
            "https://fb.watch.example.test/abc" to "example.test",
            "https://facebook.com.example.test/watch" to "example.test",
            "https://notfacebook.com/watch" to "notfacebook.com",
            "https://twitter.com.example.test/user" to "example.test",
            "https://x.com.example.test/user" to "example.test",
            "https://b23.tv.example.test/abc" to "example.test",
            "https://fakeb23.tv/abc" to "fakeb23.tv",
            "https://nico.ms.example.test/sm1" to "example.test",
            "https://redd.it.example.test/abc" to "example.test",
            "https://dai.ly.example.test/abc" to "example.test",
            "https://pin.it.example.test/abc" to "example.test",
            "https://threads.net.example.test/@user" to "example.test",
            "https://threads.com.example.test/@user" to "example.test",
            "https://notthreads.net/@user" to "notthreads.net",
        ).forEach { (url, expected) ->
            assertEquals(url, expected, Urls.siteKey(url))
        }
        // Stored alias keys are reported for legacy default handling.
        assertEquals(listOf("fb.watch"), Urls.legacySiteKeys("facebook.com"))
        assertEquals(listOf("twitter.com"), Urls.legacySiteKeys("x.com"))
        assertEquals(listOf("b23.tv"), Urls.legacySiteKeys("bilibili.com"))
        assertEquals(listOf("nico.ms"), Urls.legacySiteKeys("nicovideo.jp"))
        assertEquals(listOf("redd.it"), Urls.legacySiteKeys("reddit.com"))
        assertEquals(listOf("dai.ly"), Urls.legacySiteKeys("dailymotion.com"))
        assertEquals(listOf("pin.it"), Urls.legacySiteKeys("pinterest.com"))
        assertEquals(listOf("threads.net"), Urls.legacySiteKeys("threads.com"))
        assertEquals(
            listOf("youtu.be", "youtube-nocookie.com"),
            Urls.legacySiteKeys("youtube.com"),
        )
        assertTrue(Urls.legacySiteKeys("instagram.com").isEmpty())
        assertTrue(Urls.legacySiteKeys("example.com").isEmpty())
        assertTrue(Urls.legacySiteKeys("").isEmpty())
        // Capture and import filtering use the same identity.
        assertTrue(Urls.sameSite(".facebook.com", "fb.watch"))
        assertTrue(Urls.sameSite("www.twitter.com", "x.com"))
        assertTrue(Urls.sameSite(".threads.net", "threads.com"))
        assertTrue(Urls.sameSite("clips.twitch.tv", "twitch.tv"))
        assertFalse(Urls.sameSite("fb.watch.example.test", "facebook.com"))
        assertFalse(Urls.sameSite("", "facebook.com"))
        assertFalse(Urls.sameSite("facebook.com", ""))
    }

    @Test
    fun buildsSearchQueriesForSupportedSources() {
        assertEquals("ytsearch20:lofi beats", SearchSource.YOUTUBE.query("  lofi beats "))
        assertEquals("scsearch20:lofi", SearchSource.SOUNDCLOUD.query("lofi"))
        assertEquals(
            "https://music.youtube.com/search?q=lofi+beats",
            SearchSource.YOUTUBE_MUSIC.query(" lofi beats "),
        )
        assertEquals("bilisearch:music", SearchSource.BILIBILI.query("music", limit = 0))
        assertTrue(SearchSource.isSearchInput("nicosearch:vocaloid"))
        assertFalse(SearchSource.isSearchInput("https://example.com/video"))
    }

    @Test
    fun duplicateKeySeparatesVariantsAndNormalizesUrls() {
        fun summary(
            id: String,
            url: String = "https://www.youtube.com/watch?v=abc&si=track",
            mode: String = "VIDEO",
            format: String = "video:P720:mp4",
            size: Long = 100,
            sidecar: Long = 0,
        ) = com.wyzro.cassandra.core.model.TaskSummary(
            id = id,
            url = url,
            title = "Video",
            status = TaskStatus.COMPLETED,
            phase = DownloadPhase.COMPLETED,
            outputSizeBytes = size,
            sidecarBytes = sidecar,
            downloadMode = mode,
            formatKey = format,
            createdAtMillis = 1,
            updatedAtMillis = 1,
            completedAtMillis = 1,
        )
        // Tracking parameters do not split a group; sidecars reclaim.
        val same = LibraryInsights.duplicateGroups(
            listOf(
                summary("a", sidecar = 10),
                summary(
                    "b",
                    url = "https://youtube.com/watch?feature=share&v=abc",
                    size = 300,
                ),
            ),
        )
        assertEquals(1, same.size)
        assertEquals(110L, same.first().reclaimableBytes)
        // Different video id, mode, or format is not a duplicate.
        assertTrue(
            LibraryInsights.duplicateGroups(
                listOf(
                    summary("a"),
                    summary("b", url = "https://youtube.com/watch?v=xyz"),
                ),
            ).isEmpty(),
        )
        assertTrue(
            LibraryInsights.duplicateGroups(
                listOf(
                    summary("a"),
                    summary("b", mode = "AUDIO", format = "audio:m4a:0"),
                ),
            ).isEmpty(),
        )
        assertTrue(
            LibraryInsights.duplicateGroups(
                listOf(
                    summary("a"),
                    summary("b", format = "video:P1080:mp4"),
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun queueEstimateFallsBackToSpecEstimateAndCountsSidecars() {
        fun summary(
            id: String,
            status: TaskStatus,
            total: Long = 0,
            downloaded: Long = 0,
            estimated: Long = 0,
            partial: Long = 0,
            size: Long = 0,
            sidecar: Long = 0,
            missing: Boolean = false,
        ) = com.wyzro.cassandra.core.model.TaskSummary(
            id = id,
            url = "https://example.com/$id",
            title = id,
            status = status,
            phase = DownloadPhase.QUEUED,
            downloadedBytes = downloaded,
            totalBytes = total,
            estimatedBytes = estimated,
            partialBytes = partial,
            outputSizeBytes = size,
            sidecarBytes = sidecar,
            outputMissing = missing,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val queued = listOf(
            // Unknown total: estimate minus partial on disk.
            summary("a", TaskStatus.PAUSED, estimated = 1000, partial = 400),
            // Known total wins over the estimate.
            summary(
                "b",
                TaskStatus.RUNNING,
                total = 500,
                downloaded = 100,
                estimated = 900,
            ),
            summary("c", TaskStatus.QUEUED),
        )
        assertEquals(1000L, LibraryInsights.queuedEstimateBytes(queued))
        val completed = listOf(
            summary("d", TaskStatus.COMPLETED, size = 100, sidecar = 25),
            summary(
                "e",
                TaskStatus.COMPLETED,
                size = 999,
                sidecar = 1,
                missing = true,
            ),
        )
        assertEquals(125L, LibraryInsights.downloadedBytes(completed))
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
        val groups = LibraryInsights.duplicateGroups(tasks.map { it.toSummary() })
        assertEquals(1, groups.size)
        assertEquals("b", groups.first().keep.id)
        assertEquals(100L, groups.first().reclaimableBytes)
        assertEquals(1, LibraryInsights.retentionCandidates(tasks.map { it.toSummary() }, 30, now).size)
        val insights = StorageInsights.from(
            StorageProjection(
                completedRows = tasks.map { task ->
                    StorageCompletedRow(
                        id = task.id,
                        outputSizeBytes = task.outputSizeBytes,
                        completedAtMillis = task.completedAtMillis,
                    )
                },
            ),
            retentionDays = 30,
            nowMillis = now,
        )
        assertEquals(listOf("a"), insights.retentionCandidates.map { it.id })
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
    fun storageProjectionCacheReusesUnchangedRowsOnly() {
        val day = 24L * 60L * 60L * 1000L
        val now = 100L * day
        fun row(id: String, size: Long, completed: Long) = StorageCompletedRow(
            id = id,
            title = "Video",
            url = "https://www.youtube.com/watch?v=abc",
            extractor = "youtube",
            mediaId = "abc",
            outputSizeBytes = size,
            completedAtMillis = completed,
        )
        val candidates = listOf(row("a", 100, now - 40L * day), row("b", 300, now))
        val completed = candidates.toList()
        val cache = StorageProjectionCache()
        fun insights(partialBytes: Long, rows: List<StorageCompletedRow>) =
            StorageInsights.from(
                StorageProjection(
                    totals = StorageTotals(partialBytes = partialBytes),
                    duplicateCandidates = rows,
                    completedRows = rows,
                ),
                retentionDays = 30,
                nowMillis = now,
                cache = cache,
            )
        val first = insights(partialBytes = 10, rows = candidates)
        // Same row instances with fresh totals: cached groups and
        // retention are reused, totals are not.
        val second = insights(partialBytes = 20, rows = candidates)
        assertSame(first.duplicateGroups, second.duplicateGroups)
        assertSame(first.retentionCandidates, second.retentionCandidates)
        assertEquals(20L, second.partialBytes)
        assertEquals(listOf("a"), second.retentionCandidates.map { it.id })
        // A new row list recomputes even with equal contents, and a
        // changed list is reflected immediately.
        val equalCopy = insights(partialBytes = 20, rows = completed)
        assertEquals(first.duplicateGroups, equalCopy.duplicateGroups)
        val changed = insights(
            partialBytes = 20,
            rows = listOf(row("b", 300, now)),
        )
        assertTrue(changed.duplicateGroups.isEmpty())
        assertTrue(changed.retentionCandidates.isEmpty())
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
    fun infoJsonArgumentsAreCleanedAndUrlTerminated() {
        val context = CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s")
        val arguments = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(writeInfoJson = true),
            ),
            context,
        )
        assertTrue(arguments.contains("--write-info-json"))
        assertTrue(arguments.contains("--clean-info-json"))
        assertEquals("--", arguments.last())
        assertEquals("--", CommandBuilder.probeArguments(flatPlaylist = false).last())
    }

    @Test
    fun advancedOptionsBuildExactYtDlpArguments() {
        val context = CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s")
        val arguments = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/playlist",
                options = DownloadOptions(
                    formatSort = "res,fps",
                    formatSortForce = true,
                    preferFreeFormats = true,
                    videoMultistreams = true,
                    checkFormatsMode = "all",
                    hlsUseMpegts = true,
                    playlistReverse = true,
                    playlistRandom = true,
                    playlistItems = "1:3,7",
                    maxDownloads = 5,
                    dateAfter = "20240101",
                    dateBefore = "today-2weeks",
                    minViews = 1000,
                    maxViews = 900000,
                    matchTitle = "(?i)live",
                    rejectTitle = "(?i)shorts",
                    skipPlaylistAfterErrors = 3,
                    lazyPlaylist = true,
                    downloadArchive = true,
                    breakOnExisting = true,
                    writeComments = true,
                    embedInfoJson = true,
                    writePlaylistMetafiles = true,
                    writeLinkFormat = "url",
                    convertThumbnails = "jpg",
                    fixupPolicy = "force",
                    markWatchedMode = "no",
                    parseMetadata = "title:%(artist)s - %(title)s",
                    replaceMetadataFields = "title",
                    replaceMetadataRegex = "\\s+",
                    replaceMetadataReplacement = " ",
                    sponsorBlockMode = com.wyzro.cassandra.core.model.SponsorBlockMode.MARK,
                    sponsorBlockChapterTitle = "[SB] %(category_names)l",
                    forceOverwrites = true,
                    windowsFilenames = true,
                    noMtime = true,
                    keepFragments = true,
                    minFileSize = "50k",
                    maxFileSize = "500M",
                    extractorRetries = 5,
                    fileAccessRetries = 2,
                    retrySleep = "fragment:exp=1:20",
                    httpChunkSize = "10M",
                    abortOnUnavailableFragments = true,
                    noCheckCertificates = true,
                    sourceAddress = "192.168.1.2",
                ),
            ),
            CommandContext(outputTemplate = context.outputTemplate),
        )
        fun pair(flag: String, value: String) {
            val index = arguments.indexOf(flag)
            assertTrue("$flag missing", index >= 0)
            assertEquals(value, arguments[index + 1])
        }
        assertTrue(arguments.contains("--yes-playlist"))
        assertFalse(arguments.contains("--no-playlist"))
        listOf(
            "--playlist-reverse", "--playlist-random", "--lazy-playlist",
            "--write-comments", "--write-info-json",
            "--embed-info-json", "--write-playlist-metafiles", "--write-url-link",
            "--format-sort-force", "--prefer-free-formats", "--video-multistreams",
            "--check-all-formats", "--hls-use-mpegts", "--force-overwrites",
            "--windows-filenames", "--no-mtime", "--keep-fragments",
            "--abort-on-unavailable-fragments", "--no-check-certificates",
            "--no-mark-watched",
        ).forEach { assertTrue("$it missing", arguments.contains(it)) }
        // The Room archive is the single archive owner: yt-dlp never gets
        // a shared archive file, even with archive options enabled.
        assertFalse(arguments.contains("--download-archive"))
        assertFalse(arguments.contains("--break-on-existing"))
        pair("--playlist-items", "1:3,7")
        pair("--max-downloads", "5")
        pair("--dateafter", "20240101")
        pair("--datebefore", "today-2weeks")
        pair("--skip-playlist-after-errors", "3")
        pair(
            "--match-filters",
            "view_count>=1000 & view_count<=900000 & " +
                "title~='(?i)live' & title!~='(?i)shorts'",
        )
        pair("--convert-thumbnails", "jpg")
        pair("--fixup", "force")
        pair("--parse-metadata", "title:%(artist)s - %(title)s")
        pair("--sponsorblock-chapter-title", "[SB] %(category_names)l")
        pair("--min-filesize", "50k")
        pair("--max-filesize", "500M")
        pair("--extractor-retries", "5")
        pair("--file-access-retries", "2")
        pair("--retry-sleep", "fragment:exp=1:20")
        pair("--http-chunk-size", "10M")
        pair("--source-address", "192.168.1.2")
        val replaceIndex = arguments.indexOf("--replace-in-metadata")
        assertTrue(replaceIndex >= 0)
        assertEquals(
            listOf("title", "\\s+", " "),
            arguments.subList(replaceIndex + 1, replaceIndex + 4),
        )

        val audio = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/audio",
                options = DownloadOptions(mode = DownloadMode.AUDIO, keepVideo = true),
            ),
            context,
        )
        assertTrue(audio.contains("--keep-video"))

        val breaking = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/playlist",
                options = DownloadOptions(minViews = 10, breakOnFilter = true),
            ),
            context,
        )
        assertTrue(breaking.containsAll(listOf("--break-match-filters", "view_count>=10")))

        val defaults = CommandBuilder.downloadArguments(
            DownloadSpec(url = "https://example.com/video"),
            context,
        )
        assertTrue(defaults.contains("--no-playlist"))
        assertTrue(defaults.containsAll(listOf("--extractor-retries", "3")))
        assertTrue(defaults.containsAll(listOf("--file-access-retries", "3")))
        assertFalse(defaults.contains("--playlist-reverse"))
        assertFalse(defaults.contains("--no-check-certificates"))
    }

    @Test
    fun advancedOptionsRejectInvalidValues() {
        val context = CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s")
        listOf(
            DownloadOptions(dateAfter = "20241340"),
            DownloadOptions(dateBefore = "next-week"),
            DownloadOptions(playlistItems = "1;rm"),
            DownloadOptions(maxFileSize = "huge"),
            DownloadOptions(httpChunkSize = "10XB"),
            DownloadOptions(retrySleep = "forever"),
            DownloadOptions(sourceAddress = "example.com"),
            DownloadOptions(checkFormatsMode = "some"),
            DownloadOptions(parseMetadata = "title"),
            DownloadOptions(replaceMetadataFields = "title"),
        ).forEach { options ->
            try {
                CommandBuilder.downloadArguments(
                    DownloadSpec(url = "https://example.com/video", options = options),
                    context,
                )
                fail("Invalid advanced option should be rejected: $options")
            } catch (_: IllegalArgumentException) {
                assertTrue(true)
            }
        }
    }

    @Test
    fun oldSavedOptionsDecodeWithNewFieldDefaults() {
        val json = Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<DownloadOptions>(
            "{\"mode\":\"AUDIO\",\"audioFormat\":\"mp3\",\"retries\":7}",
        )
        assertEquals(DownloadMode.AUDIO, decoded.mode)
        assertEquals("mp3", decoded.audioFormat)
        assertEquals(7, decoded.retries)
        assertEquals(3, decoded.extractorRetries)
        assertEquals(3, decoded.fileAccessRetries)
        assertFalse(decoded.playlistReverse)
        assertEquals("", decoded.playlistItems)
        assertFalse(decoded.noCheckCertificates)
        val roundTrip = json.decodeFromString<DownloadOptions>(
            json.encodeToString(decoded.copy(playlistItems = "1:3", minViews = 42)),
        )
        assertEquals("1:3", roundTrip.playlistItems)
        assertEquals(42L, roundTrip.minViews)
    }

    @Test
    fun activeNotificationContentUsesRealProgress() {
        fun task(
            id: String,
            status: String,
            downloaded: Long = 0,
            total: Long = 0,
            percent: Float = 0f,
            speed: Long = 0,
            eta: Long = 0,
            incognito: Boolean = false,
        ) = DownloadTaskEntity(
            id = id,
            url = "https://example.com/$id",
            title = "Video $id",
            specJson = "{}",
            specHash = id,
            status = status,
            phase = "DOWNLOADING",
            progressPercent = percent,
            downloadedBytes = downloaded,
            totalBytes = total,
            speedBytesPerSecond = speed,
            etaSeconds = eta,
            incognito = incognito,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val single = com.wyzro.cassandra.notification.NotificationHelper.contentFor(
            listOf(task("a", "RUNNING", downloaded = 250, total = 1000, speed = 2048, eta = 65).toSummary()),
        )
        assertEquals("Video a", single.title)
        assertEquals(25, single.percent)
        assertTrue(single.text.contains("25%"))
        assertFalse(single.primaryPaused)

        val unknown = com.wyzro.cassandra.notification.NotificationHelper.contentFor(
            listOf(task("b", "PROBING").toSummary()),
        )
        assertNull(unknown.percent)

        val aggregate = com.wyzro.cassandra.notification.NotificationHelper.contentFor(
            listOf(
                task("c", "RUNNING", downloaded = 500, total = 1000, speed = 1024).toSummary(),
                task("d", "RUNNING", downloaded = 1000, total = 3000, speed = 1024).toSummary(),
                task("e", "QUEUED").toSummary(),
            ),
        )
        assertEquals("Downloading 3 items", aggregate.title)
        assertEquals(37, aggregate.percent)
        assertTrue(aggregate.text.contains("1 queued"))

        val paused = com.wyzro.cassandra.notification.NotificationHelper.contentFor(
            listOf(task("f", "PAUSED", downloaded = 10, total = 100).toSummary()),
        )
        assertTrue(paused.primaryPaused)
        assertEquals(10, paused.percent)

        val incognito = com.wyzro.cassandra.notification.NotificationHelper.contentFor(
            listOf(task("g", "RUNNING", downloaded = 1, total = 2, incognito = true).toSummary()),
        )
        assertEquals("Downloading media", incognito.title)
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

        val stalled = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}600|NA|NA|NA|NA|1|2",
            progress,
        )
        assertNotNull(stalled)
        assertEquals(600L, stalled!!.downloadedBytes)
        assertEquals(1000L, stalled.totalBytes)
        assertEquals(0L, stalled.speedBytesPerSecond)
        assertEquals(0L, stalled.etaSeconds)

        val switched = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}10|NA|NA|100.0|3|1|2",
            progress,
        )
        assertNotNull(switched)
        assertEquals(0L, switched!!.totalBytes)
        assertEquals(100L, switched.speedBytesPerSecond)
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

        val stuck = ErrorClassifier.classify(
            "The download engine update is stuck. Restart Cassandra and retry.",
            1,
        )
        assertEquals(ErrorKind.UNKNOWN, stuck.kind)
        assertTrue(stuck.message.contains("update is stuck"))

        val timeoutWithFfmpeg = ErrorClassifier.classify(
            "ERROR: ffmpeg timed out while downloading a segment",
            1,
        )
        assertEquals(ErrorKind.NETWORK, timeoutWithFfmpeg.kind)
        assertTrue(timeoutWithFfmpeg.retryable)

        val probeTimeout = ErrorClassifier.classifyLocal(
            com.wyzro.cassandra.core.model.EngineTimeoutException(),
        )
        assertEquals(ErrorKind.NETWORK, probeTimeout.kind)
        assertTrue(probeTimeout.retryable)
        assertTrue(probeTimeout.message.contains("timed out"))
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
        assertFalse(classified.retryable)
        val format = ErrorClassifier.classify("ERROR: Requested format is not available", 1)
        assertEquals(ErrorKind.FORMAT_UNAVAILABLE, format.kind)
        assertFalse(format.retryable)
    }

    @Test
    fun rejectedMediaUrlRetrySequenceTerminates() {
        var executions = 0
        var freshRetries = 0
        var genericRetries = 0
        while (true) {
            executions += 1
            val classified = ErrorClassifier.classify("ERROR: HTTP Error 403: Forbidden", 1)
            if (ErrorClassifier.shouldFreshRetry(classified.kind, freshRetries)) {
                freshRetries += 1
                continue
            }
            if (ErrorClassifier.shouldAutoRetry(classified.kind, classified.retryable, 1, 3)) {
                genericRetries += 1
                freshRetries = 0
                continue
            }
            break
        }
        assertEquals(1 + ErrorClassifier.MAX_FRESH_RETRIES, executions)
        assertEquals(ErrorClassifier.MAX_FRESH_RETRIES, freshRetries)
        assertEquals(0, genericRetries)
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.FORBIDDEN, true, 1, 3))
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.FORMAT_UNAVAILABLE, true, 1, 3))
    }

    @Test
    fun jsChallengeUpdatesEngineOnceAndNeverGenericRetries() {
        val classified = ErrorClassifier.classify(
            "ERROR: [youtube] JavaScript challenge solver failed",
            1,
        )
        assertEquals(ErrorKind.JS_RUNTIME, classified.kind)
        assertFalse(classified.retryable)
        assertTrue(ErrorClassifier.shouldEngineUpdateRetry(classified.kind, false))
        assertFalse(ErrorClassifier.shouldEngineUpdateRetry(classified.kind, true))
        assertFalse(ErrorClassifier.shouldAutoRetry(classified.kind, true, 1, 3))
        assertFalse(ErrorClassifier.shouldAutoRetry(ErrorKind.EXTRACTOR, true, 1, 3))
    }

    @Test
    fun quickJsChallengeFailureClassifiesAsEngineUpdate() {
        val output = """
            WARNING: Your yt-dlp version (2025.11.12) is older than 90 days!
            WARNING: [youtube] [jsc] Error solving 2 challenge requests using "quickjs" provider:
            Error running QuickJS process (returncode: 1): found 0 n function possibilities.
            WARNING: [youtube] de0kFiLuW0o: Signature solving failed: Some formats may be missing.
            WARNING: [youtube] de0kFiLuW0o: n challenge solving failed: Some formats may be missing.
            WARNING: Only images are available for download. use --list-formats to see them
            ERROR: [youtube] de0kFiLuW0o: Requested format is not available.
        """.trimIndent()
        val classified = ErrorClassifier.classify(output, 1)
        assertEquals(ErrorKind.JS_RUNTIME, classified.kind)
        assertFalse(classified.retryable)
        assertTrue(classified.needsEngineUpdate)
        assertTrue(ErrorClassifier.shouldEngineUpdateRetry(classified.kind, false))
        assertFalse(ErrorClassifier.shouldEngineUpdateRetry(classified.kind, true))
        assertFalse(ErrorClassifier.shouldFreshRetry(classified.kind, 0))
        assertFalse(ErrorClassifier.shouldAutoRetry(classified.kind, true, 1, 3))
    }

    @Test
    fun engineUpdateAttemptCooldownAndForce() {
        val december2026 = 1798761600000L
        assertTrue(
            YtDlpEngine.shouldAttemptUpdate(
                version = "2025.11.12",
                force = false,
                lastFailedVersion = "",
                lastFailedAtMillis = 0,
                nowMillis = december2026,
            ),
        )
        assertFalse(
            YtDlpEngine.shouldAttemptUpdate(
                version = "2025.11.12",
                force = false,
                lastFailedVersion = "2025.11.12",
                lastFailedAtMillis = december2026 - 60_000,
                nowMillis = december2026,
            ),
        )
        assertTrue(
            YtDlpEngine.shouldAttemptUpdate(
                version = "2025.11.12",
                force = true,
                lastFailedVersion = "2025.11.12",
                lastFailedAtMillis = december2026 - 60_000,
                nowMillis = december2026,
            ),
        )
        assertFalse(
            YtDlpEngine.shouldAttemptUpdate(
                version = "2026.12.12",
                force = false,
                lastFailedVersion = "",
                lastFailedAtMillis = 0,
                nowMillis = december2026,
            ),
        )
    }

    @Test
    fun staleEngineVersionDetection() {
        val december2026 = 1798761600000L
        assertTrue(YtDlpEngine.isStale("2025.11.12", december2026))
        assertFalse(YtDlpEngine.isStale("2026.12.12", december2026))
        assertFalse(YtDlpEngine.isStale("unknown", december2026))
    }

    @Test
    fun transientNetworkAutoRetryStaysBounded() {
        val classified = ErrorClassifier.classify("ERROR: Connection reset by peer", 1)
        assertEquals(ErrorKind.NETWORK, classified.kind)
        assertTrue(classified.retryable)
        assertTrue(ErrorClassifier.shouldAutoRetry(classified.kind, classified.retryable, 1, 3))
        assertTrue(ErrorClassifier.shouldAutoRetry(classified.kind, classified.retryable, 3, 3))
        assertFalse(ErrorClassifier.shouldAutoRetry(classified.kind, classified.retryable, 4, 3))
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
    fun cookieDocumentReadStopsAtTheSizeLimit() {
        assertEquals(
            "abc",
            NetscapeCookies.readCapped(StringReader("abc")),
        )
        // An endless document must be rejected shortly after the cap,
        // not read into memory in full first.
        var produced = 0L
        val endless = object : Reader() {
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                produced += length
                buffer.fill('x', offset, offset + length)
                return length
            }

            override fun close() = Unit
        }
        try {
            NetscapeCookies.readCapped(endless)
            fail("Expected the oversized cookie document to be rejected")
        } catch (error: IllegalArgumentException) {
            assertEquals("Cookie file is too large.", error.message)
        }
        assertTrue(produced <= NetscapeCookies.MAX_TEXT_CHARS + 8192L)
        val atLimit = "x".repeat(NetscapeCookies.MAX_TEXT_CHARS)
        assertEquals(atLimit, NetscapeCookies.readCapped(StringReader(atLimit)))
        try {
            NetscapeCookies.readCapped(StringReader(atLimit + "x"))
            fail("Expected one character over the limit to be rejected")
        } catch (error: IllegalArgumentException) {
            assertEquals("Cookie file is too large.", error.message)
        }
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

    @Test
    fun audioEstimateMatchesContainerAndConversion() {
        val formats = listOf(
            MediaFormat(
                formatId = "251",
                extension = "webm",
                audioCodec = "opus",
                audioBitrateKbps = 130.0,
                fileSizeBytes = 3_449_400,
            ),
            MediaFormat(
                formatId = "140",
                extension = "m4a",
                audioCodec = "mp4a",
                audioBitrateKbps = 128.0,
                fileSizeBytes = 3_400_000,
            ),
        )
        // A matching container stream is preferred, no re-encode.
        assertEquals(
            3_400_000L,
            LibraryInsights.estimateAudioBytes(formats, 213, "m4a", "0"),
        )
        // Without a matching stream, conversion quality drives size:
        // AAC quality 0 over 213s is far above the Opus source.
        val converted = LibraryInsights.estimateAudioBytes(
            formats.filter { it.extension != "m4a" },
            213,
            "m4a",
            "0",
        )
        assertEquals(213L * 448 * 1000 / 8, converted)
        assertTrue(converted > 3_449_400L * 3)
        // Explicit bitrate quality is honored.
        assertEquals(
            213L * 128 * 1000 / 8,
            LibraryInsights.estimateAudioBytes(
                formats.filter { it.extension != "m4a" },
                213,
                "mp3",
                "128K",
            ),
        )
        val selector = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(mode = DownloadMode.AUDIO),
            ),
            CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
        )
        assertTrue(selector.contains("ba[ext=m4a]/ba/b"))
        val ogg = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(
                    mode = DownloadMode.AUDIO,
                    audioFormat = "ogg",
                ),
            ),
            CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s"),
        )
        assertTrue(ogg.contains("vorbis"))
        assertFalse(ogg.contains("ogg"))
    }

    @Test
    fun storageBudgetAndSelectionAvailability() {
        val gib = 1024L * 1024 * 1024
        assertFalse(LibraryInsights.storageBudgetExceeded(0, 100 * gib, 0))
        assertFalse(LibraryInsights.storageBudgetExceeded(2, gib, gib / 2))
        assertTrue(LibraryInsights.storageBudgetExceeded(2, gib, gib))
        val completed = SelectionActions.availability(
            listOf(TaskStatus.COMPLETED),
        )
        assertFalse(completed.canPause)
        assertFalse(completed.canResume)
        assertFalse(completed.canCancel)
        assertFalse(completed.canRetry)
        val mixed = SelectionActions.availability(
            listOf(TaskStatus.COMPLETED, TaskStatus.FAILED, TaskStatus.PAUSED),
        )
        assertFalse(mixed.canPause)
        assertTrue(
            SelectionActions.availability(listOf(TaskStatus.SCHEDULED)).canPause,
        )
        assertFalse(
            SelectionActions.availability(listOf(TaskStatus.CANCELING)).canCancel,
        )
        assertTrue(mixed.canResume)
        assertTrue(mixed.canCancel)
        assertTrue(mixed.canRetry)
    }

    @Test
    fun progressUsesFragmentsAndNeverRewinds() {
        val first = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}1000|NA|NA|500.0|3|5|10",
            EngineProgress(),
        )
        assertEquals(50f, first!!.percent, 0.01f)
        val stale = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}1200|NA|NA|500.0|3|2|10",
            first,
        )
        assertEquals(50f, stale!!.percent, 0.01f)
        val switched = ProgressParser.parse(
            "${CommandBuilder.PROGRESS_PREFIX}10|1000|1000|100.0|9|1|10",
            first,
        )
        assertEquals(1f, switched!!.percent, 0.01f)
    }

    @Test
    fun lineDedupeIsBoundedAndKeepsLogCompletePastCap() {
        val dedupe = BoundedLineDedupe(maxEntries = 2)
        assertTrue(dedupe.add("first"))
        assertFalse(dedupe.add("first"))
        assertTrue(dedupe.add("second"))
        // Past the cap nothing is retained, so lines always emit and
        // the log stays complete instead of dropping new output.
        assertTrue(dedupe.add("third"))
        assertTrue(dedupe.add("third"))
        assertTrue(dedupe.add("first"))
    }
}
