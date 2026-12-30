package com.wyzro.cassandra.core.engine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.fakes.FakeBlockingEngineGateway
import com.wyzro.cassandra.fakes.clearFileProviderCache
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import com.wyzro.cassandra.notification.NotificationHelper
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskRemovalTest {
    private val secretVault = testSecretVault()
    private val json = testJson(secretVault)

    private lateinit var context: Context
    private lateinit var database: CassandraDatabase
    private lateinit var manager: DownloadManager

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        manager = DownloadManager(
            context = context,
            database = database,
            settingsStore = SettingsStore(context, json),
            cookieVault = CookieVault(context, database.cookieProfiles(), json),
            storagePublisher = StoragePublisher(context),
            engine = YtDlpEngine(ProbeParser(json), FakeBlockingEngineGateway()),
            notifications = NotificationHelper(context),
            json = json,
            canRunCheck = { _, _ -> true },
            serviceStarter = {},
            settingsProvider = {
                AppSettings(notificationsEnabled = false, autoRetry = false)
            },
            settingsUpdater = {},
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun spec() = DownloadSpec(
        url = "https://example.test/watch?v=1",
        title = "Video",
        extractor = "example",
        mediaId = "1",
    )

    @Test
    fun completedTaskDoesNotBlockExactReDownload() = runTest {
        val first = manager.enqueueNow(listOf(spec())).single()
        val dao = database.downloadTasks()
        val queued = dao.getById(first)!!
        // The same spec while queued still dedupes to the queued task.
        assertEquals(first, manager.enqueueNow(listOf(spec())).single())

        dao.update(
            queued.copy(
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                activeKey = null,
            ),
        )
        val second = manager.enqueueNow(listOf(spec())).single()
        assertNotEquals(first, second)
        assertEquals(TaskStatus.QUEUED.name, dao.getById(second)!!.status)
    }

    @Test
    fun removeWithDeleteRemovesEveryPublishedFile() = runTest {
        val directory = File(context.cacheDir, "published-${System.nanoTime()}")
            .apply { mkdirs() }
        val primary = File(directory, "video.mp4").apply { writeText("video") }
        val subtitle = File(directory, "video.en.srt").apply { writeText("subs") }
        val lyrics = File(directory, "video.lrc").apply { writeText("lyrics") }
        val dao = database.downloadTasks()
        dao.insert(
            DownloadTaskEntity(
                id = "done",
                url = "https://example.test/watch?v=1",
                title = "Video",
                specJson = json.encodeToString(spec()),
                specHash = "hash",
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                outputUri = primary.toURI().toString(),
                publishedUris = listOf(primary, subtitle, lyrics)
                    .joinToString("\n") { it.toURI().toString() },
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )

        manager.removeNow("done", deleteDownloadedFile = true)

        assertNull(dao.getById("done"))
        assertFalse(primary.exists())
        assertFalse(subtitle.exists())
        assertFalse(lyrics.exists())
    }

    @Test
    fun removeWithDeleteKeepsTaskWhenPublishedFileCannotBeDeleted() = runTest {
        // A non-empty directory stands in for a destination whose
        // delete is refused: File.delete fails and the path remains.
        val stuck = File(context.cacheDir, "stuck-${System.nanoTime()}")
            .apply { mkdirs() }
        val inner = File(stuck, "video.mp4").apply { writeText("video") }
        val missing = File(context.cacheDir, "gone-${System.nanoTime()}.mp4")
        val sidecar = File(context.cacheDir, "side-${System.nanoTime()}.srt")
            .apply { writeText("subs") }
        val dao = database.downloadTasks()
        dao.insert(
            DownloadTaskEntity(
                id = "stuck",
                url = "https://example.test/watch?v=1",
                title = "Video",
                specJson = json.encodeToString(spec()),
                specHash = "hash",
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                outputUri = stuck.toURI().toString(),
                publishedUris = listOf(stuck, missing, sidecar)
                    .joinToString("\n") { it.toURI().toString() },
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )

        manager.removeNow("stuck", deleteDownloadedFile = true)

        // The row survives so removal can retry instead of orphaning
        // the file; the already-missing file does not block on its own.
        assertTrue(dao.getById("stuck") != null)
        assertTrue(stuck.exists())
        // Every destination is attempted: the deletable sidecar after
        // the stuck file is gone, and the missing file never blocked.
        assertFalse(sidecar.exists())
        assertTrue(
            database.taskLogs().getForTask("stuck")
                .any { it.message.contains("could not be deleted") },
        )

        // Once the destination can be deleted, retrying the same
        // removal succeeds instead of keeping the row forever.
        inner.delete()
        manager.removeNow("stuck", deleteDownloadedFile = true)
        assertNull(dao.getById("stuck"))
        assertFalse(stuck.exists())
    }

    @Test
    fun removeWithoutDeleteKeepsPublishedFiles() = runTest {
        val directory = File(context.cacheDir, "kept-${System.nanoTime()}")
            .apply { mkdirs() }
        val primary = File(directory, "video.mp4").apply { writeText("video") }
        val dao = database.downloadTasks()
        dao.insert(
            DownloadTaskEntity(
                id = "kept",
                url = "https://example.test/watch?v=1",
                title = "Video",
                specJson = json.encodeToString(spec()),
                specHash = "hash",
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                outputUri = primary.toURI().toString(),
                publishedUris = primary.toURI().toString(),
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )

        manager.removeNow("kept", deleteDownloadedFile = false)

        assertNull(dao.getById("kept"))
        assertTrue(primary.exists())
    }

    @Test
    fun countsUseStatusProjection() = runTest {
        val dao = database.downloadTasks()
        listOf(
            "a" to TaskStatus.RUNNING,
            "b" to TaskStatus.PROBING,
            "c" to TaskStatus.QUEUED,
            "d" to TaskStatus.COMPLETED,
        ).forEach { (id, status) ->
            dao.insert(
                DownloadTaskEntity(
                    id = id,
                    url = "https://example.test/$id",
                    title = id,
                    specJson = "{}",
                    specHash = id,
                    status = status.name,
                    phase = "QUEUED",
                    createdAtMillis = 1,
                    updatedAtMillis = 1,
                ),
            )
        }
        assertEquals(2, manager.runningCount())
        assertEquals(3, manager.activeCount())
        assertEquals(
            listOf("a", "b"),
            dao.getIdsByStatuses(
                listOf(TaskStatus.RUNNING.name, TaskStatus.PROBING.name),
            ).sorted(),
        )
    }

    @Test
    fun removeDeletesLocalThumbnail() = runTest {
        val thumbnail = LocalThumbnailStore(context).fileFor("thumb-done")
        thumbnail.parentFile?.mkdirs()
        thumbnail.writeBytes(ByteArray(16) { 1 })
        val dao = database.downloadTasks()
        dao.insert(
            DownloadTaskEntity(
                id = "thumb-done",
                url = "https://www.tiktok.com/@user/video/7300",
                title = "Dance clip",
                specJson = json.encodeToString(spec()),
                specHash = "hash-thumb",
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                localThumbnailPath = thumbnail.absolutePath,
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )

        manager.removeNow("thumb-done", deleteDownloadedFile = false)

        assertNull(dao.getById("thumb-done"))
        assertFalse(thumbnail.exists())
    }
}
