package com.wyzro.cassandra

import android.content.Context
import android.os.Environment
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.cassandraInMemoryDatabase
import com.wyzro.cassandra.core.security.CookieCapture
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.service.DownloadService
import com.wyzro.cassandra.worker.CleanupWorker
import com.wyzro.cassandra.worker.EngineUpdateWorker
import com.wyzro.cassandra.worker.RecoveryWorker
import com.wyzro.cassandra.worker.ScheduledDownloadWorker
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Deterministic tests for the components that touch credentials,
 * settings, files, and background work. Everything runs against
 * in-memory storage or Robolectric shadows; nothing here needs the
 * network or a live site.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RiskyComponentsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val testKey: SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun vault(
        database: com.wyzro.cassandra.core.data.CassandraDatabase,
    ) = CookieVault(context, database.cookieProfiles(), json) { testKey }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun cookieVaultEncryptsResolvesAndReadsBackByVersion() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val record = CookieRecord(
            domain = ".youtube.com",
            name = "SID",
            value = "secret-value",
            expiresAtSeconds = 1_900_000_000,
        )
        val first = vault.saveProfile(
            existingId = null,
            label = "YouTube",
            siteKey = "youtube.com",
            records = listOf(record),
            captureMode = "snapshot",
            isDefaultForSite = true,
        )
        val stored = database.cookieProfiles().getById(first.id)!!
        assertFalse(stored.encryptedPayloadBase64.contains("secret-value"))
        assertEquals(first.id, vault.resolveProfileId(null, "https://www.youtube.com/watch?v=x"))
        assertEquals(first.id, vault.resolveProfileId(first.id, "https://example.com/"))
        assertNull(vault.resolveProfileId("missing", "https://www.youtube.com/"))
        assertNull(vault.resolveProfileId(null, "https://example.com/"))

        // Materialized file carries the payload version and the cookie.
        val file = vault.materialize(first.id, "job-1")
        assertTrue(file.name.endsWith("-v1.txt"))
        assertTrue(file.readText().contains("secret-value"))

        // A newer save wins over a stale read-back; the file is removed.
        vault.saveProfile(
            existingId = first.id,
            label = "YouTube",
            siteKey = "youtube.com",
            records = listOf(record.copy(value = "rotated-value")),
            captureMode = "snapshot",
            isDefaultForSite = true,
        )
        file.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".youtube.com\tTRUE\t/\tTRUE\t1900000000\tSID\tstale-value\n",
        )
        vault.readBackAndDelete(first.id, file)
        assertFalse(file.exists())
        assertTrue(vault.exportText(first.id).contains("rotated-value"))

        // Read-back at the current version adopts rotated cookies.
        val current = vault.materialize(first.id, "job-2")
        current.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".youtube.com\tTRUE\t/\tTRUE\t1900000000\tSID\tfresh-value\n",
        )
        vault.readBackAndDelete(first.id, current)
        assertFalse(current.exists())
        assertTrue(vault.exportText(first.id).contains("fresh-value"))

        // A second default replaces the first for the same site.
        val second = vault.saveProfile(
            existingId = null,
            label = "YouTube 2",
            siteKey = "youtube.com",
            records = listOf(record),
            captureMode = "persistent",
            isDefaultForSite = true,
        )
        assertEquals(second.id, vault.resolveProfileId(null, "https://youtube.com/"))
        assertFalse(database.cookieProfiles().getById(first.id)!!.isDefaultForSite)

        // Delete removes the profile; a materialized file still in use
        // stays until its job releases it.
        val orphan = vault.materialize(second.id, "job-3")
        vault.delete(second.id)
        assertNull(database.cookieProfiles().getById(second.id))
        assertTrue(orphan.exists())
        vault.readBackAndDelete(second.id, orphan)
        assertFalse(orphan.exists())
        database.close()
    }

    @Test
    fun cookieVaultTamperedPayloadFailsClosed() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val profile = vault.saveProfile(
            existingId = null,
            label = "Example",
            siteKey = "example.com",
            records = listOf(CookieRecord(domain = "example.com", name = "a", value = "b")),
            captureMode = "snapshot",
            isDefaultForSite = false,
        )
        val entity = database.cookieProfiles().getById(profile.id)!!
        database.cookieProfiles().saveAsDefault(
            entity.copy(encryptedPayloadBase64 = entity.encryptedPayloadBase64.dropLast(4) + "AAAA"),
        )
        try {
            vault.exportText(profile.id)
            fail("tampered payload must not decrypt")
        } catch (expected: Exception) {
            // AES-GCM authentication failure surfaces instead of plaintext.
        }
        database.close()
    }

    @Test
    fun settingsStoreConcurrentUpdatesAndLegacyKeys() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "settings-${System.nanoTime()}.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        coroutineScope {
            (1..40).map {
                async { store.update { s -> s.copy(historyLimit = s.historyLimit + 1) } }
            }.awaitAll()
        }
        assertEquals(540, store.current().historyLimit)

        // Settings written by older builds, including keys that no
        // longer exist, still decode instead of resetting everything.
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit {
            it[key] = """{"maxConcurrentDownloads":6,"maxConcurrentProbes":9,""" +
                """"clipboardSuggestions":false,"themeMode":"DARK"}"""
        }
        assertEquals(6, store.current().maxConcurrentDownloads)
        dataStore.edit {
            it[key] = """{"queue":{"maxConcurrentDownloads":7,"maxConcurrentProbes":9},""" +
                """"general":{"clipboardSuggestions":false,"captionFirst":true}}"""
        }
        assertEquals(7, store.current().maxConcurrentDownloads)
        assertTrue(store.current().captionFirst)
    }

    @Test
    fun storagePublisherTemplateAndTaskDirectoryIsolation() = runBlocking {
        val publisher = StoragePublisher(context)
        val template = publisher.outputTemplate("task-a", "")
        assertTrue(template.contains("downloads/task-a"))
        assertTrue(template.endsWith("%(title).180B [%(id)s].%(ext)s"))
        try {
            publisher.outputTemplate("task-a", "../escape/%(title)s.%(ext)s")
            fail("traversal template must be rejected")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        }
        val keep = File(publisher.taskDirectory("task-keep"), "keep.mp4")
            .apply { writeText("keep") }
        val drop = File(publisher.taskDirectory("task-drop"), "drop.mp4")
            .apply { writeText("drop") }
        publisher.deleteTaskFiles("task-drop")
        assertFalse(drop.exists())
        assertTrue(keep.exists())
    }

    @Test
    @Config(sdk = [28])
    fun storagePublisherLegacyPublishUsesSharedSubdirectoryAndUniqueNames() = runBlocking {
        val publisher = StoragePublisher(context)
        val root = publisher.taskDirectory("legacy-task")
        File(root, "clip.mp4").writeText("video-bytes")
        val first = publisher.publish("legacy-task", listOf("clip.mp4"), "")
        assertEquals("clip.mp4", first.single().name)
        assertTrue(first.single().uri.toString().contains(".fileprovider"))
        assertTrue(first.single().uri.path!!.contains("legacy_downloads"))
        val published = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            "Cassandra/clip.mp4",
        )
        assertEquals("video-bytes", published.readText())

        // Re-publishing the same task adopts the recorded destination
        // instead of duplicating it.
        val again = publisher.publish("legacy-task", listOf("clip.mp4"), "")
        assertEquals(first.single().uri, again.single().uri)

        // A different task publishing the same name never overwrites
        // the first copy.
        val otherRoot = publisher.taskDirectory("legacy-task-2")
        File(otherRoot, "clip.mp4").writeText("other-bytes")
        val second = publisher.publish("legacy-task-2", listOf("clip.mp4"), "")
        assertEquals("clip (1).mp4", second.single().name)
        assertEquals("video-bytes", published.readText())
    }

    @Test
    fun cookieLoginThirdPartyAndPerSiteClearingPolicy() {
        assertTrue(CookieCapture.needsThirdPartyCookies("youtube.com", "https://youtube.com/"))
        assertTrue(CookieCapture.needsThirdPartyCookies("", "https://www.instagram.com/"))
        assertFalse(CookieCapture.needsThirdPartyCookies("example.com", "https://example.com/login"))
        assertFalse(CookieCapture.needsThirdPartyCookies("vimeo.com", "https://vimeo.com/login"))

        assertEquals(
            listOf("https://example.com", "https://www.example.com", "https://login.example.com"),
            CookieCapture.siteOrigins(
                "example.com",
                "https://login.example.com/auth",
                "https://other.test/auth",
                "https://www.example.com/",
            ),
        )
        val headers = CookieCapture.expiredCookieHeaders("SID=abc; HSID=def", "example.com")
        assertEquals(6, headers.size)
        assertTrue(headers.all { it.contains("Expires=Thu, 01 Jan 1970") })
        assertTrue(headers.any { it.startsWith("SID=;") && it.contains("Domain=.example.com") })
        assertTrue(CookieCapture.expiredCookieHeaders(null, "example.com").isEmpty())
    }

    @Test
    fun fileProviderExposesOnlySharedSubdirectories() {
        val paths = File("src/main/res/xml/file_paths.xml").readText()
        assertFalse(paths.contains("path=\".\""))
        assertFalse(paths.contains("<files-path"))
        assertTrue(paths.contains("<cache-path name=\"updates\" path=\"updates/\""))
        assertTrue(
            paths.contains(
                "<external-files-path name=\"legacy_downloads\" path=\"Download/Cassandra/\"",
            ),
        )
    }

    @Test
    fun workersRecoverCleanAndRespectEngineSettings() = runBlocking {
        val app = context as CassandraApplication
        val database = app.container.database
        val now = System.currentTimeMillis()
        fun task(id: String, status: String, updated: Long, incognito: Boolean = false) =
            DownloadTaskEntity(
                id = id,
                url = "https://example.com/$id",
                title = id,
                specJson = "{}",
                specHash = id,
                status = status,
                phase = status,
                incognito = incognito,
                createdAtMillis = updated,
                updatedAtMillis = updated,
            )

        // Recovery interrupts work no live process owns.
        database.downloadTasks().insert(task("worker-running", "RUNNING", now))
        val recovery = TestListenableWorkerBuilder<RecoveryWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), recovery.doWork())
        assertEquals(
            "INTERRUPTED",
            database.downloadTasks().getById("worker-running")?.status,
        )

        // Cleanup trims history to the limit, drops finished incognito
        // rows, and deletes logs past the retention window.
        app.container.settingsStore.update {
            it.copy(keepHistory = true, historyLimit = 1, logRetentionDays = 1)
        }
        database.downloadTasks().insertAll(
            listOf(
                task("worker-done-1", "COMPLETED", now - 3_000),
                task("worker-done-2", "COMPLETED", now - 2_000),
                task("worker-incognito", "COMPLETED", now - 1_000, incognito = true),
            ),
        )
        database.taskLogs().insert(
            TaskLogEntity(
                taskId = "worker-done-2",
                level = "info",
                message = "old",
                createdAtMillis = now - 3L * 24 * 60 * 60 * 1000,
            ),
        )
        val cleanup = TestListenableWorkerBuilder<CleanupWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), cleanup.doWork())
        assertNull(database.downloadTasks().getById("worker-incognito"))
        assertNull(database.downloadTasks().getById("worker-done-1"))
        assertNotNull(database.downloadTasks().getById("worker-done-2"))
        assertTrue(database.taskLogs().getForTask("worker-done-2").isEmpty())

        // An empty queue drains successfully without starting downloads.
        val scheduled = TestListenableWorkerBuilder<ScheduledDownloadWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), scheduled.doWork())

        // Engine updates stay off when the user disabled both checks.
        app.container.settingsStore.update {
            it.copy(autoCheckEngineUpdates = false, autoUpdateEngine = false)
        }
        val engine = TestListenableWorkerBuilder<EngineUpdateWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), engine.doWork())
    }

    @Test
    fun downloadServiceStopsItselfWhenQueueIsEmpty() {
        val controller = Robolectric.buildService(DownloadService::class.java)
        val service = controller.create().get()
        controller.startCommand(0, 7)
        val deadline = System.currentTimeMillis() + 10_000
        while (!shadowOf(service).isStoppedBySelf &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50)
        }
        assertTrue("service should stop after draining an empty queue", shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }
}
