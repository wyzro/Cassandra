package com.wyzro.cassandra.core.engine

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TaskStatus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EngineSmokeTest {
    private val app: CassandraApplication
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun probesTikTokAndYouTube() = runBlocking {
        val engine = app.container.engine
        engine.initialize()

        val tiktok = engine.probe(
            url = "https://www.tiktok.com/@tiktok/video/7106594312292453675",
            flatPlaylist = false,
            options = DownloadOptions(),
        )
        assertTrue(tiktok.title.isNotBlank())
        assertTrue(tiktok.formats.isNotEmpty())

        try {
            val youtube = engine.probe(
                url = "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
                flatPlaylist = false,
                options = DownloadOptions(),
            )
            assertTrue(youtube.title.isNotBlank())
            val heights = youtube.formats.map { it.height }.toSet()
            assertTrue("480p format missing: $heights", heights.any { it in 400..480 })
            assertTrue("720p format missing: $heights", heights.any { it in 600..720 })
            assertTrue("1080p format missing: $heights", heights.any { it in 900..1080 })
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            // YouTube intermittently refuses datacenter probes with a
            // bot check or an empty player response; both are service
            // refusals, not engine failures. Report the test as
            // skipped instead of passing, so the refusal stays
            // visible in the results. The TikTok probe above stays
            // a hard assertion.
            val refused = message.contains("not a bot", ignoreCase = true) ||
                message.contains("Sign in", ignoreCase = true) ||
                message.contains(
                    "Failed to extract any player response",
                    ignoreCase = true,
                )
            assumeTrue(
                "YouTube probe refused by the service: $message",
                !refused,
            )
            throw AssertionError(
                "Unexpected YouTube probe failure: $message",
            )
        }
    }

    @Test
    fun bulkDownloadCompletes() = runBlocking {
        val container = app.container
        val specs = listOf(
            DownloadSpec(
                url = "https://www.tiktok.com/@tiktok/video/7106594312292453675",
                title = "TikTok smoke 480",
                extractor = "TikTok",
                mediaId = "7106594312292453675",
                options = DownloadOptions(mode = DownloadMode.VIDEO, preset = QualityPreset.P480),
            ),
            DownloadSpec(
                url = "https://www.tiktok.com/@tiktok/video/7106594312292453675",
                title = "TikTok smoke",
                extractor = "TikTok",
                mediaId = "7106594312292453675",
                options = DownloadOptions(mode = DownloadMode.VIDEO, preset = QualityPreset.P720),
            ),
        )
        val ids = container.downloadManager.enqueueNow(specs)
        assertEquals(2, ids.size)
        container.downloadManager.processQueue()

        withTimeout(600_000) {
            combine(
                ids.map { container.database.downloadTasks().observeById(it) },
            ) { tasks -> tasks.filterNotNull() }
                .first { tasks ->
                    val failed = tasks.firstOrNull {
                        it.status == TaskStatus.FAILED.name
                    }
                    if (failed != null) {
                        throw AssertionError(
                            "Task ${failed.title} failed: ${failed.errorMessage}",
                        )
                    }
                    tasks.size == ids.size &&
                        tasks.all { it.status == TaskStatus.COMPLETED.name }
                }
        }

        val tasks = ids.mapNotNull { container.database.downloadTasks().getById(it) }
        tasks.forEach { task ->
            assertTrue("Missing output for ${task.title}", task.outputUri.isNotBlank())
        }
    }
}
