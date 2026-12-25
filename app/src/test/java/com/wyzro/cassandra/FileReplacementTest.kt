package com.wyzro.cassandra

import com.wyzro.cassandra.core.engine.AtomicFileReplace
import com.wyzro.cassandra.core.security.SynchronizedKeyCache
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileReplacementTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun write(name: String, content: String): File =
        File(tempFolder.root, name).apply { writeText(content) }

    private fun fileNames(): Set<String> =
        tempFolder.root.listFiles()?.map { it.name }?.toSet() ?: emptySet()

    @Test
    fun replaceMovesReplacementOverOriginal() {
        val original = write("song.mp3", "original")
        val replacement = write(".cassandra-cover-out.mp3", "covered")

        assertTrue(AtomicFileReplace.replace(replacement, original))

        assertEquals("covered", original.readText())
        assertFalse(replacement.exists())
        assertEquals(setOf("song.mp3"), fileNames())
    }

    @Test
    fun replaceCopiesThroughTempWhenRenameIsRefused() {
        val original = write("video.mp4", "original video")
        val replacement = write(".cassandra-burn-out.mp4", "subtitled video")

        val replaced = AtomicFileReplace.replace(
            replacement,
            original,
            rename = { from, to ->
                if (from == replacement && to == original) {
                    false
                } else {
                    from.renameTo(to)
                }
            },
            copy = { from, to -> from.copyTo(to, overwrite = true) },
        )

        assertTrue(replaced)
        assertEquals("subtitled video", original.readText())
        assertEquals(setOf("video.mp4"), fileNames())
    }

    @Test
    fun failedCopyRestoresOriginal() {
        val original = write("video.mp4", "original video")
        val replacement = write(".cassandra-burn-out.mp4", "subtitled video")

        val replaced = AtomicFileReplace.replace(
            replacement,
            original,
            rename = { from, to ->
                if (to == original && !from.name.startsWith(".cassandra-backup-")) {
                    false
                } else {
                    from.renameTo(to)
                }
            },
            copy = { _, to ->
                to.writeText("partial")
                throw IOException("copy failed")
            },
        )

        assertFalse(replaced)
        assertEquals("original video", original.readText())
        assertEquals(setOf("video.mp4", ".cassandra-burn-out.mp4"), fileNames())
    }

    @Test
    fun shortCopyRestoresOriginal() {
        val original = write("video.mp4", "original video")
        val replacement = write(".cassandra-burn-out.mp4", "subtitled video")

        val replaced = AtomicFileReplace.replace(
            replacement,
            original,
            rename = { from, to ->
                if (to == original && !from.name.startsWith(".cassandra-backup-")) {
                    false
                } else {
                    from.renameTo(to)
                }
            },
            copy = { _, to -> to.writeText("x") },
        )

        assertFalse(replaced)
        assertEquals("original video", original.readText())
        assertEquals(setOf("video.mp4", ".cassandra-burn-out.mp4"), fileNames())
    }

    @Test
    fun refusedBackupMoveLeavesOriginalUntouched() {
        val original = write("song.mp3", "original")
        val replacement = write(".cassandra-cover-out.mp3", "covered")

        val replaced = AtomicFileReplace.replace(
            replacement,
            original,
            rename = { _, _ -> false },
            copy = { from, to -> from.copyTo(to, overwrite = true) },
        )

        assertFalse(replaced)
        assertEquals("original", original.readText())
        assertEquals("covered", replacement.readText())
        assertEquals(setOf("song.mp3", ".cassandra-cover-out.mp3"), fileNames())
    }

    @Test
    fun missingReplacementLeavesOriginalUntouched() {
        val original = write("song.mp3", "original")
        val replacement = File(tempFolder.root, ".cassandra-cover-out.mp3")

        assertFalse(AtomicFileReplace.replace(replacement, original))

        assertEquals("original", original.readText())
        assertEquals(setOf("song.mp3"), fileNames())
    }
}

class SynchronizedKeyCacheTest {

    @Test
    fun concurrentFirstUseCreatesOneKeyPerAlias() {
        val cache = SynchronizedKeyCache<Any>()
        val creations = AtomicInteger(0)
        val threads = 16
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(threads)
        try {
            val futures = (1..threads).map {
                executor.submit(
                    Callable<Any> {
                        ready.countDown()
                        start.await(5, TimeUnit.SECONDS)
                        cache.getOrCreate("alias") {
                            creations.incrementAndGet()
                            Thread.sleep(20)
                            Any()
                        }
                    },
                )
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            val keys = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, creations.get())
            keys.forEach { assertSame(keys.first(), it) }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun separateAliasesCreateSeparateKeys() {
        val cache = SynchronizedKeyCache<Any>()

        val first = cache.getOrCreate("first") { Any() }
        val second = cache.getOrCreate("second") { Any() }

        assertNotSame(first, second)
        assertSame(first, cache.getOrCreate("first") { Any() })
    }

    @Test
    fun failedCreationIsNotCached() {
        val cache = SynchronizedKeyCache<String>()
        var attempts = 0

        try {
            cache.getOrCreate("alias") {
                attempts += 1
                throw IllegalStateException("keystore unavailable")
            }
            fail("creation failure must propagate")
        } catch (expected: IllegalStateException) {
            // expected
        }

        assertEquals(
            "key",
            cache.getOrCreate("alias") {
                attempts += 1
                "key"
            },
        )
        assertEquals(2, attempts)
    }
}
