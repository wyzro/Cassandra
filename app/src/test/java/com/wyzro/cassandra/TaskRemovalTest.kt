package com.wyzro.cassandra

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.notification.NotificationHelper
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
@Config(sdk = [35])
class TaskRemovalTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private lateinit var context: Context
    private lateinit var database: CassandraDatabase
    private lateinit var manager: DownloadManager

    private lateinit var secretVault: SecretVault
    private var previousProtector: SecretProtector? = null

    @Before
    fun setUp() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        secretVault = SecretVault(AesGcmSecretCipher { key })
        previousProtector = SecretProtection.protector
        SecretProtection.protector = secretVault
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
            engine = YtDlpEngine(ProbeParser(json), FakeEngineGateway()),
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
        SecretProtection.protector = previousProtector
    }

    private fun spec() = DownloadSpec(
        url = "https://example.test/watch?v=1",
        title = "Video",
        extractor = "example",
        mediaId = "1",
    )

    @Test
    fun completedTaskDoesNotBlockExactReDownload() = runBlocking {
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
    fun removeWithDeleteRemovesEveryPublishedFile() = runBlocking {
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
    fun removeWithoutDeleteKeepsPublishedFiles() = runBlocking {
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
    fun countsUseStatusProjection() = runBlocking {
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
}
