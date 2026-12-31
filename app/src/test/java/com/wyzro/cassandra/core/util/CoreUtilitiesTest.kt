package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.data.ProvenanceExport
import com.wyzro.cassandra.core.data.encodeProvenanceExport
import com.wyzro.cassandra.core.data.provenanceChecksum
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.engine.fullFrameWithinBudget
import com.wyzro.cassandra.core.engine.primaryMediaFile
import com.wyzro.cassandra.core.engine.thumbnailDecodeSampleSize
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreUtilitiesTest {
    @Test
    fun keyedMutexSerializesSameKeyOnly() = runTest {
        val locks = KeyedMutex()
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val jobs = (1..16).map {
            async(Dispatchers.Default) {
                locks.withLock("same") {
                    val now = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, now) }
                    delay(5)
                    active.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()
        assertEquals(1, maxActive.get())

        // A different key is not blocked by a held key, and a key can be
        // reused after its entry was released.
        locks.withLock("held") {
            val other = async(Dispatchers.Default) {
                locks.withLock("other") { "done" }
            }
            assertEquals("done", other.await())
        }
        assertEquals("again", locks.withLock("held") { "again" })
    }

    @Test
    fun boundedHttpCapsSizeAndRejectsEmptyOnRequest() {
        val exact = BoundedHttp.readBounded(
            ByteArrayInputStream(ByteArray(1_024)),
            maxBytes = 1_024L,
        )
        assertEquals(1_024, exact?.size)
        assertNull(
            BoundedHttp.readBounded(
                ByteArrayInputStream(ByteArray(1_025)),
                maxBytes = 1_024L,
            ),
        )
        assertEquals(
            0,
            BoundedHttp.readBounded(
                ByteArrayInputStream(ByteArray(0)),
                maxBytes = 1_024L,
            )?.size,
        )
        assertNull(
            BoundedHttp.readBounded(
                ByteArrayInputStream(ByteArray(0)),
                maxBytes = 1_024L,
                rejectEmpty = true,
            ),
        )
        // A trickling body hits the total deadline instead of reading
        // until the size cap.
        val trickle = object : InputStream() {
            override fun read(): Int = 1

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                Thread.sleep(20)
                bytes[offset] = 1
                return 1
            }
        }
        assertNull(
            BoundedHttp.readBounded(
                trickle,
                maxBytes = 1_024L,
                maxMillis = 50L,
            ),
        )
    }

    @Test
    fun sha256HexMatchesKnownDigests() {
        val empty =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        assertEquals(empty, sha256Hex(ByteArray(0)))
        assertEquals(empty, sha256Hex(""))
        assertEquals(empty, sha256Hex(ByteArrayInputStream(ByteArray(0))))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc"),
        )
    }

    @Test
    fun provenanceExportEscapesControlCharactersAndNullChecksum() {
        val title = "Quote \" backslash \\ newline\n tab\t bell\u0007 nul\u0000"
        val encoded = encodeProvenanceExport(
            ProvenanceExport(
                title = title,
                sourceUrl = "https://example.test/watch?v=1",
                extractor = "youtube",
                mediaId = "m1",
                uploader = "Uploader",
                durationSeconds = 42,
                thumbnailUrl = "",
                mode = "VIDEO",
                preset = "BEST",
                captions = true,
                outputName = "video.mp4",
                outputMimeType = "video/mp4",
                outputSizeBytes = 123,
                sha256 = null,
                completedAtMillis = 456,
            ),
        )
        assertTrue(encoded.contains("\"sha256\": null"))
        val parsed = Json.parseToJsonElement(encoded).jsonObject
        assertEquals(
            "cassandra-provenance/1",
            parsed["schema"]?.jsonPrimitive?.content,
        )
        assertEquals(title, parsed["title"]?.jsonPrimitive?.content)
        assertEquals("null", parsed["sha256"].toString())
    }

    @Test
    fun provenanceChecksumIsNullWhenOutputIsUnreadable() {
        assertNull(provenanceChecksum { null })
        assertNull(provenanceChecksum { throw IOException("gone") })
        assertNull(
            provenanceChecksum {
                object : InputStream() {
                    override fun read(): Int = throw IOException("gone")
                }
            },
        )
        // A readable empty output still hashes as empty content.
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            provenanceChecksum { ByteArrayInputStream(ByteArray(0)) },
        )
    }

    @Test
    fun defaultRecoveryStateIsOneStableFlow() {
        val repository = object : SettingsRepository {
            override val settings: Flow<AppSettings> =
                MutableStateFlow(AppSettings())
            override suspend fun current(): AppSettings = AppSettings()
            override suspend fun update(
                transform: (AppSettings) -> AppSettings,
            ) = Unit
            override suspend fun replace(settings: AppSettings) = Unit
        }
        assertSame(repository.recoveryState, repository.recoveryState)
        assertEquals(
            SettingsRecoveryState.None,
            repository.recoveryState.value,
        )
    }

    @Test
    fun mediaTitlesResolvePlaceholderFromFilenameAndDescription() {
        val url = "https://www.tiktok.com/@user/video/7300"
        assertTrue(MediaTitles.isPlaceholder("", url))
        assertTrue(MediaTitles.isPlaceholder("Untitled", url))
        assertTrue(MediaTitles.isPlaceholder("tiktok.com", url))
        assertFalse(MediaTitles.isPlaceholder("Dance clip", url))

        assertEquals(
            "Dance clip",
            MediaTitles.fromOutputName("Dance clip [7300].mp4"),
        )
        assertEquals(
            "my reel",
            MediaTitles.fromOutputName("my_reel.mp4"),
        )
        assertEquals(
            "First line",
            MediaTitles.fromDescription("\n First line \nsecond"),
        )
        assertEquals(
            "Dance clip",
            MediaTitles.resolve(
                "tiktok.com",
                url,
                "",
                MediaTitles.fromOutputName("Dance clip [7300].mp4"),
            ),
        )
        // A real title is never replaced by the file name.
        assertEquals(
            "Real title",
            MediaTitles.resolve("Real title", url, "Other name"),
        )
    }

    @Test
    fun thumbnailDecodeStaysBoundedForLargeMedia() {
        // Full frames are only decoded at modest sizes.
        assertTrue(fullFrameWithinBudget(1920, 1080))
        assertTrue(fullFrameWithinBudget(1080, 1920))
        assertFalse(fullFrameWithinBudget(3840, 2160))
        assertFalse(fullFrameWithinBudget(7680, 4320))
        assertFalse(fullFrameWithinBudget(null, 1080))
        assertFalse(fullFrameWithinBudget(1920, null))
        assertFalse(fullFrameWithinBudget(0, 1080))
        // Embedded art samples down to at most 1024 on the long side.
        assertEquals(1, thumbnailDecodeSampleSize(512, 512, 1024))
        assertEquals(1, thumbnailDecodeSampleSize(1024, 768, 1024))
        assertEquals(2, thumbnailDecodeSampleSize(2048, 1024, 1024))
        assertEquals(4, thumbnailDecodeSampleSize(2049, 1024, 1024))
        assertEquals(4, thumbnailDecodeSampleSize(3000, 3000, 1024))
        assertEquals(8, thumbnailDecodeSampleSize(8000, 8000, 1024))
        assertEquals(8, thumbnailDecodeSampleSize(600, 8000, 1024))
    }

    @Test
    fun primaryMediaFileSkipsSidecars() {
        val directory = java.nio.file.Files.createTempDirectory("media")
            .toFile()
        try {
            java.io.File(directory, "clip.mp4").writeBytes(ByteArray(10))
            java.io.File(directory, "clip.en.srt").writeBytes(ByteArray(100))
            java.io.File(directory, "clip.jpg").writeBytes(ByteArray(100))
            java.io.File(directory, ".cassandra-cover.jpg")
                .writeBytes(ByteArray(100))
            assertEquals(
                "clip.mp4",
                primaryMediaFile(directory, emptyList())?.name,
            )
            assertEquals(
                "song.m4a",
                primaryMediaFile(
                    directory,
                    listOf(
                        java.io.File(directory, "song.m4a")
                            .apply { writeBytes(ByteArray(5)) }
                            .absolutePath,
                    ),
                )?.name,
            )
        } finally {
            directory.deleteRecursively()
        }
    }
}
