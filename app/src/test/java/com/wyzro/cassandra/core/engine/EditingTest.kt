package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadOptionsSerializer
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.DownloadSections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EditingTest {
    private val context = CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s")

    private fun arguments(options: DownloadOptions): List<String> =
        CommandBuilder.downloadArguments(
            DownloadSpec(url = "https://example.com/video", options = options),
            context,
        )

    private fun valueAfter(arguments: List<String>, flag: String): String {
        val index = arguments.indexOf(flag)
        assertTrue("missing $flag in $arguments", index >= 0)
        return arguments[index + 1]
    }

    @Test
    fun cropForcesRecodeThroughVideoConvertor() {
        val args = arguments(
            DownloadOptions(cropAspect = CropAspect.RATIO_9_16, remuxVideo = "mkv"),
        )
        // Merge into the alternate container and flip back on recode, so
        // the convertor never skips a same-extension file.
        assertEquals("mkv", valueAfter(args, "--merge-output-format"))
        assertEquals(
            "mkv>mp4/mp4>mkv/webm>mp4/mov>mp4/mkv",
            valueAfter(args, "--recode-video"),
        )
        assertEquals(
            "VideoConvertor:-vf crop=w='trunc(min(iw\\,ih*9/16)/2)*2'" +
                ":h='trunc(min(ih\\,iw*16/9)/2)*2'",
            valueAfter(args, "--postprocessor-args"),
        )
        assertFalse(args.contains("--remux-video"))
    }

    @Test
    fun cropHonorsMkvTargetAndEveryAspect() {
        val mkv = arguments(
            DownloadOptions(cropAspect = CropAspect.RATIO_1_1, mergeOutputFormat = "mkv"),
        )
        assertEquals("mp4", valueAfter(mkv, "--merge-output-format"))
        assertEquals(
            "mp4>mkv/mkv>mp4/webm>mkv/mov>mkv/mp4",
            valueAfter(mkv, "--recode-video"),
        )
        assertTrue(valueAfter(mkv, "--postprocessor-args").contains("ih*1/1"))
        assertTrue(
            CommandBuilder.cropFilter(CropAspect.RATIO_16_9).contains("ih*16/9"),
        )
        assertTrue(
            CommandBuilder.cropFilter(CropAspect.RATIO_4_3).contains("ih*4/3"),
        )
        assertEquals("", CommandBuilder.cropFilter(CropAspect.OFF))
        val plain = arguments(DownloadOptions())
        assertFalse(plain.contains("--postprocessor-args"))
    }

    @Test
    fun cropOutsideVideoAndBurnRulesAreValidated() {
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(mode = DownloadMode.AUDIO, cropAspect = CropAspect.RATIO_1_1),
            ),
        )
        // Burn needs a video download and a chosen subtitle language.
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(
                    mode = DownloadMode.AUDIO,
                    burnSubtitles = true,
                    subtitleLanguages = "en",
                ),
            ),
        )
        assertNotNull(
            Arguments.validateOptions(
                DownloadOptions(burnSubtitles = true, subtitleLanguages = ""),
            ),
        )
        assertEquals(
            null,
            Arguments.validateOptions(
                DownloadOptions(burnSubtitles = true, subtitleLanguages = "en"),
            ),
        )
        // The command fetches the track (manual, auto fallback) as srt
        // so the post-download burn step has a file to render.
        val args = arguments(
            DownloadOptions(burnSubtitles = true, subtitleLanguages = "en"),
        )
        assertTrue(args.contains("--write-subs"))
        assertTrue(args.contains("--write-auto-subs"))
        assertTrue(args.contains("--convert-subs"))
        assertTrue(args.contains("srt"))
    }

    @Test
    fun trimRangesParseAndValidate() {
        val value = "*00:01:00-00:02:30; *90-inf\n*-60-inf; intro"
        assertNull(DownloadSections.validationError(value))
        val ranges = DownloadSections.timeRanges(value)
        assertEquals(3, ranges.size)
        assertEquals(60.0, ranges[0].startSeconds!!, 0.001)
        assertEquals(150.0, ranges[0].endSeconds!!, 0.001)
        assertEquals(90.0, ranges[1].startSeconds!!, 0.001)
        assertNull(ranges[1].endSeconds)
        assertEquals(-60.0, ranges[2].startSeconds!!, 0.001)
        assertEquals(3723.5, DownloadSections.parseTimestamp("1:02:03.5")!!, 0.001)
        assertNull(DownloadSections.parseTimestamp("1:99"))
        assertNull(DownloadSections.parseTimestamp("soon"))
        assertNotNull(DownloadSections.validationError("*00:02:00-00:01:00"))
        assertNotNull(DownloadSections.validationError("*soon-later"))
        assertNotNull(DownloadSections.validationError("*90"))
        assertNotNull(
            Arguments.validateOptions(DownloadOptions(downloadSections = "*90-30")),
        )
    }

    @Test
    fun multipleTrimRangesGetSeparateFileNames() {
        val args = arguments(
            DownloadOptions(downloadSections = "*0-60; *120-180"),
        )
        assertEquals(
            listOf("*0-60", "*120-180"),
            args.zipWithNext()
                .filter { it.first == "--download-sections" }
                .map { it.second },
        )
        assertEquals(
            "/tmp/cassandra/%(title)s [%(section_start)s-%(section_end)s].%(ext)s",
            valueAfter(args, "--output"),
        )
        val single = arguments(DownloadOptions(downloadSections = "*0-60"))
        assertEquals("/tmp/cassandra/%(title)s.%(ext)s", valueAfter(single, "--output"))
        val templated = CommandBuilder.sectionOutputTemplate(
            "/tmp/%(title)s %(section_start)s.%(ext)s",
            DownloadOptions(downloadSections = "*0-60; *120-180"),
        )
        assertEquals("/tmp/%(title)s %(section_start)s.%(ext)s", templated)
    }

    @Test
    fun sponsorBlockSegmentsParseFailSoft() {
        val segments = CommunityMetadata.parseSegments(
            """
            [
              {"segment":[65.5,95.0],"UUID":"a","category":"sponsor",
               "actionType":"skip","votes":3},
              {"segment":[0,12],"UUID":"b","category":"intro","actionType":"skip"},
              {"segment":[50,40],"category":"outro"},
              {"segment":"bad","category":"sponsor"},
              {"segment":[1,2],"category":"Bad Category!"}
            ]
            """.trimIndent(),
        )
        assertEquals(2, segments.size)
        assertEquals("intro", segments[0].category)
        assertEquals(65.5, segments[1].startSeconds, 0.001)
        assertTrue(CommunityMetadata.parseSegments("Not Found").isEmpty())
        assertTrue(CommunityMetadata.parseSegments("{}").isEmpty())
        assertTrue(CommunityMetadata.parseSegments("").isEmpty())
    }

    @Test
    fun deArrowBrandingPicksTrustedReplacement() {
        val branding = CommunityMetadata.parseBranding(
            """
            {"titles":[
               {"title":"Original title","original":true,"votes":10,"locked":true},
               {"title":"Calm title","original":false,"votes":4,"locked":false}],
             "thumbnails":[
               {"timestamp":null,"original":true,"votes":3,"locked":false},
               {"timestamp":10.5,"original":false,"votes":0,"locked":false}],
             "randomTime":0.5,"videoDuration":120}
            """.trimIndent(),
            "jNQXAC9IVRw",
        )
        assertEquals("Calm title", branding?.title)
        assertEquals(
            "https://dearrow-thumb.ajay.app/api/v1/getThumbnail" +
                "?videoID=jNQXAC9IVRw&time=10.5",
            branding?.thumbnailUrl,
        )
        // Untrusted and original-only submissions keep the original.
        assertNull(
            CommunityMetadata.parseBranding(
                """{"titles":[{"title":"Spam","original":false,"votes":-2}],
                    "thumbnails":[]}""",
                "jNQXAC9IVRw",
            ),
        )
        assertNull(CommunityMetadata.parseBranding("nope", "jNQXAC9IVRw"))
    }

    @Test
    fun youtubeVideoIdFromExtractorAndUrls() {
        assertEquals(
            "jNQXAC9IVRw",
            CommunityMetadata.youtubeVideoId(
                "https://www.youtube.com/watch?v=jNQXAC9IVRw&t=4",
                "youtube",
                "jNQXAC9IVRw",
            ),
        )
        assertEquals(
            "jNQXAC9IVRw",
            CommunityMetadata.youtubeVideoId("https://youtu.be/jNQXAC9IVRw", "", ""),
        )
        assertEquals(
            "jNQXAC9IVRw",
            CommunityMetadata.youtubeVideoId(
                "https://www.youtube.com/shorts/jNQXAC9IVRw",
                "",
                "",
            ),
        )
        assertNull(
            CommunityMetadata.youtubeVideoId("https://example.com/video/123", "generic", "123"),
        )
        assertNull(
            CommunityMetadata.youtubeVideoId(
                "https://www.youtube.com/playlist?list=PL1234567890",
                "youtube",
                "PL1234567890",
            ),
        )
    }

    @Test
    fun editingOptionsRoundTripThroughFlatAndGroupedJson() {
        val options = DownloadOptions(
            cropAspect = CropAspect.RATIO_4_3,
            burnSubtitles = true,
            deArrow = true,
            previewSegments = true,
        )
        val json = Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(DownloadOptionsSerializer, options)
        assertTrue(encoded.contains("\"cropAspect\":\"RATIO_4_3\""))
        assertEquals(options, json.decodeFromString(DownloadOptionsSerializer, encoded))
        val grouped = """
            {"format":{"cropAspect":"RATIO_9_16"},
             "subtitles":{"burnSubtitles":true},
             "metadata":{"deArrow":true},
             "sponsorBlock":{"previewSegments":true}}
        """.trimIndent()
        val decoded = json.decodeFromString(DownloadOptionsSerializer, grouped)
        assertEquals(CropAspect.RATIO_9_16, decoded.cropAspect)
        assertTrue(decoded.burnSubtitles)
        assertTrue(decoded.deArrow)
        assertTrue(decoded.previewSegments)
        assertEquals(
            CropAspect.RATIO_1_1,
            options.copy(cropAspect = CropAspect.RATIO_1_1).cropAspect,
        )
        assertEquals(CropAspect.OFF, DownloadOptions().cropAspect)
    }

    @Test
    fun cancellableHelperProcessStopsWhenCallerCancels() = runBlocking {
        val running = async(Dispatchers.Default) {
            ProcessRunner.runCancellable(
                listOf("sleep", "30"),
                timeoutMillis = 60_000,
            )
        }
        delay(300)
        running.cancel()
        try {
            withTimeout(5_000) { running.await() }
            fail("canceled helper must throw CancellationException")
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("helper was not destroyed promptly", timeout)
        } catch (expected: CancellationException) {
            // expected: the process was destroyed, not awaited
        }
    }
}
