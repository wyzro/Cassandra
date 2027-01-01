package com.wyzro.cassandra.core.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.EngineGateway
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.GatewayResponse
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineExecutionException
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsRecoveryState
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.PublishedFile
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.storage.collectPublishFiles
import com.wyzro.cassandra.core.storage.publishWithManifest
import com.wyzro.cassandra.core.util.ErrorCategory
import com.wyzro.cassandra.core.util.errorCategory
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.fakes.clearFileProviderCache
import com.wyzro.cassandra.notification.NotificationHelper
import com.wyzro.cassandra.ui.QueueEnvironment
import com.wyzro.cassandra.ui.normalizedForBlockReason
import com.wyzro.cassandra.ui.queueBlockReason
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataReliabilityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private lateinit var context: Context
    private lateinit var database: CassandraDatabase

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        database = cassandraInMemoryDatabase(context)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun task(
        id: String,
        status: String = "QUEUED",
        extractor: String = "youtube",
        mediaId: String = id,
        specHash: String = "hash-$id",
        sortOrder: Long = 0,
        wifiOnly: Boolean = false,
        chargingOnly: Boolean = false,
        incognito: Boolean = false,
        createdAt: Long = 1,
    ) = DownloadTaskEntity(
        id = id,
        url = "https://example.test/watch?v=$id",
        title = id,
        extractor = extractor,
        mediaId = mediaId,
        specJson = "{}",
        specHash = specHash,
        status = status,
        phase = "QUEUED",
        wifiOnly = wifiOnly,
        chargingOnly = chargingOnly,
        incognito = incognito,
        sortOrder = sortOrder,
        createdAtMillis = createdAt,
        updatedAtMillis = createdAt,
    )

    // one status grouping definition.
    @Test
    fun statusGroupingsAreConsistent() {
        assertTrue(TaskStatuses.active.intersect(TaskStatuses.terminal).isEmpty())
        assertTrue(TaskStatuses.queue.containsAll(TaskStatuses.active))
        assertTrue(TaskStatuses.notification.all { it in TaskStatuses.queue })
        assertEquals(
            TaskStatus.entries.toSet() - TaskStatuses.terminal,
            TaskStatuses.holdsActiveIdentity,
        )
        assertEquals(TaskStatus.RUNNING, TaskStatuses.parse("RUNNING"))
        assertNull(TaskStatuses.parse("BOGUS"))
    }

    // FK cascade on every delete path + unique active identity.
    @Test
    fun historyCleanupCascadesLogsAndActiveIdentityIsUnique() = runTest {
        val dao = database.downloadTasks()
        dao.insert(task("done", status = "COMPLETED"))
        dao.insert(task("active", mediaId = "same", specHash = "same-hash"))
        database.taskLogs().insert(
            TaskLogEntity(taskId = "done", level = "info", message = "x", createdAtMillis = 1),
        )
        database.taskLogs().insert(
            TaskLogEntity(taskId = "active", level = "info", message = "y", createdAtMillis = 1),
        )

        // Duplicate active identity is rejected by the database.
        try {
            dao.insert(task("dupe", mediaId = "same", specHash = "same-hash"))
            fail("duplicate active identity must be rejected")
        } catch (_: SQLiteConstraintException) {
            // expected
        }
        // A terminal task with the same identity is fine.
        dao.insert(task("old", status = "FAILED", mediaId = "same", specHash = "same-hash"))

        dao.clearHistory()
        assertNull(dao.getById("done"))
        assertEquals(0, database.taskLogs().countForTask("done"))
        assertEquals(1, database.taskLogs().countForTask("active"))

        // Completing the active task frees the identity via trigger.
        val active = dao.getById("active")!!
        assertNotNull(active.activeKey)
        dao.update(active.copy(status = "COMPLETED"))
        assertNull(dao.getById("active")!!.activeKey)
        dao.insert(task("again", mediaId = "same", specHash = "same-hash"))
        assertNotNull(dao.getById("again"))
    }

    @Test
    fun clearHistoryRemovesFilesOnlyForDeletedRows() = runTest {
        val dao = database.downloadTasks()
        val suffix = System.nanoTime().toString()
        val doneId = "clear-done-$suffix"
        val retriedId = "clear-retried-$suffix"
        dao.insert(task(doneId, status = "COMPLETED"))
        dao.insert(task(retriedId, status = "FAILED"))
        val publisher = StoragePublisher(context)
        val doneFile = File(publisher.taskDirectory(doneId), "video.mp4")
            .apply { writeText("done") }
        val retriedFile = File(
            publisher.taskDirectory(retriedId),
            "video.mp4.part",
        ).apply { writeText("partial") }

        TaskRepositoryAdapter(
            context,
            database,
            publisher,
            json,
            onHistorySnapshot = {
                // The failed task is retried after the snapshot but
                // before the delete, so its row survives as queued.
                dao.update(dao.getById(retriedId)!!.copy(status = "QUEUED"))
            },
        ).clearHistory()

        assertNull(dao.getById(doneId))
        assertFalse(doneFile.exists())
        // The retried task is live again and keeps its partial files.
        assertEquals("QUEUED", dao.getById(retriedId)?.status)
        assertTrue(retriedFile.exists())
    }

    @Test
    fun trimHistoryCascadesLogs() = runTest {
        val dao = database.downloadTasks()
        dao.insert(task("old", status = "COMPLETED", createdAt = 1))
        dao.insert(task("new", status = "COMPLETED", createdAt = 2))
        database.taskLogs().insert(
            TaskLogEntity(taskId = "old", level = "info", message = "x", createdAtMillis = 1),
        )
        // updatedAtMillis drives trim order; make "new" the newest.
        dao.update(dao.getById("new")!!.copy(updatedAtMillis = 100))
        dao.trimHistory(1)
        assertNull(dao.getById("old"))
        assertEquals(0, database.taskLogs().countForTask("old"))
    }

    @Test
    fun queueIntegrityCandidatesPageInQueueOrder() = runTest {
        val dao = database.downloadTasks()
        dao.insert(task("queued", sortOrder = 2_000, createdAt = 2))
        dao.insert(task("paused", status = "PAUSED", sortOrder = 1_000, createdAt = 1))
        dao.insert(task("unknown", status = "BOGUS", sortOrder = 3_000, createdAt = 3))
        dao.insert(task("done", status = "COMPLETED", sortOrder = 0, createdAt = 0))
        dao.insert(task("failed", status = "FAILED", sortOrder = 0, createdAt = 0))
        dao.insert(task("canceled", status = "CANCELED", sortOrder = 0, createdAt = 0))
        dao.update(dao.getById("queued")!!.copy(updatedAtMillis = 42))

        val firstPage = dao.getQueueIntegrityCandidates(limit = 2, offset = 0)
        val secondPage = dao.getQueueIntegrityCandidates(limit = 2, offset = 2)

        assertEquals(listOf("paused", "queued"), firstPage.map { it.id })
        assertEquals(listOf("unknown"), secondPage.map { it.id })
        assertEquals(
            QueueIntegrityCandidateRow(
                id = "queued",
                status = "QUEUED",
                phase = "QUEUED",
                processId = "",
                scheduledAtMillis = 0,
                sortOrder = 2_000,
                createdAtMillis = 2,
                updatedAtMillis = 42,
                extractor = "youtube",
                mediaId = "queued",
                specHash = "hash-queued",
                incognito = false,
                activeKey = "youtube|queued|hash-queued",
                progressPercent = 0f,
                downloadedBytes = 0,
                totalBytes = 0,
                speedBytesPerSecond = 0,
                etaSeconds = 0,
                attemptCount = 0,
            ),
            firstPage[1],
        )
        assertEquals("BOGUS", secondPage.single().status)
    }

    // migration 1 -> 2 preserves data, drops orphan logs, backfills.
    @Test
    fun migration1To2PreservesDataAndAddsIntegrity() = runTest {
        val name = "migration-test-${System.nanoTime()}.db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            V1_DDL.forEach { db.execSQL(it) }
            db.execSQL(
                "INSERT INTO download_tasks (id, url, title, thumbnailUrl, extractor, " +
                    "mediaId, specJson, specHash, status, phase, progressPercent, " +
                    "downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, " +
                    "attemptCount, processId, tempDirectory, outputUri, outputName, " +
                    "outputMimeType, outputSizeBytes, errorKind, errorMessage, " +
                    "scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, " +
                    "createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis) " +
                    "VALUES ('a','u','A','','yt','m1','{}','h1','QUEUED','QUEUED',0,0,0,0,0," +
                    "0,'','','','','',0,'NONE','',0,0,0,0,1000,1,1,0,0)",
            )
            db.execSQL(
                "INSERT INTO download_tasks (id, url, title, thumbnailUrl, extractor, " +
                    "mediaId, specJson, specHash, status, phase, progressPercent, " +
                    "downloadedBytes, totalBytes, speedBytesPerSecond, etaSeconds, " +
                    "attemptCount, processId, tempDirectory, outputUri, outputName, " +
                    "outputMimeType, outputSizeBytes, errorKind, errorMessage, " +
                    "scheduledAtMillis, wifiOnly, chargingOnly, incognito, sortOrder, " +
                    "createdAtMillis, updatedAtMillis, startedAtMillis, completedAtMillis) " +
                    "VALUES ('b','u','B','','yt','m1','{}','h1','QUEUED','QUEUED',0,0,0,0,0," +
                    "0,'','','','','',0,'NONE','',0,0,0,0,2000,2,2,0,0)",
            )
            db.execSQL(
                "INSERT INTO task_logs (taskId, level, message, createdAtMillis) " +
                    "VALUES ('a','info','kept',1)",
            )
            db.execSQL(
                "INSERT INTO task_logs (taskId, level, message, createdAtMillis) " +
                    "VALUES ('ghost','info','orphan',1)",
            )
            db.execSQL(
                "INSERT INTO cookie_profiles (id, label, siteKey, allowedDomainsJson, " +
                    "encryptedPayloadBase64, initializationVectorBase64, cookieCount, " +
                    "earliestExpiryMillis, status, captureMode, isDefaultForSite, " +
                    "createdAtMillis, updatedAtMillis, lastValidatedAtMillis) VALUES " +
                    "('c1','L','example.com','[]','p','iv',3,0,'valid','snapshot',1,1,1,1)",
            )
            db.execSQL(
                "INSERT INTO observed_sources (id, label, url, optionsJson, " +
                    "destinationUri, enabled, intervalMinutes, wifiOnly, chargingOnly, " +
                    "lastCheckedAtMillis, nextCheckAtMillis, lastError, createdAtMillis, " +
                    "updatedAtMillis) VALUES ('s1','S','https://example.test','{}','',1," +
                    "360,1,0,0,0,'',1,1)",
            )
            db.version = 1
        }
        val migrated = Room.databaseBuilder(context, CassandraDatabase::class.java, name)
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = migrated.downloadTasks()
            // Earliest duplicate holds the identity; the later row survives.
            assertEquals("yt|m1|h1", dao.getById("a")!!.activeKey)
            assertEquals("", dao.getById("a")!!.publishedUris)
            assertEquals("", dao.getById("a")!!.localThumbnailPath)
            assertEquals(0L, dao.getById("a")!!.estimatedBytes)
            assertEquals(false, dao.getById("a")!!.outputMissing)
            assertNull(dao.getById("b")!!.activeKey)
            assertEquals(1, migrated.taskLogs().countForTask("a"))
            assertEquals(0, migrated.taskLogs().countForTask("ghost"))
            assertEquals(0L, migrated.cookieProfiles().getById("c1")!!.version)
            val source = migrated.observedSources().getById("s1")!!
            assertEquals("", source.claimOwner)
            assertEquals(0L, source.claimExpiresAtMillis)
            // FK cascade works on the migrated schema.
            dao.deleteById("a")
            assertEquals(0, migrated.taskLogs().countForTask("a"))
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    // runnable query cannot starve behind blocked tasks.
    @Test
    fun runnableQuerySkipsBlockedHeadOfQueue() = runTest {
        val dao = database.downloadTasks()
        repeat(60) { index ->
            dao.insert(task("wifi-$index", sortOrder = index.toLong(), wifiOnly = true))
        }
        dao.insert(task("runnable", sortOrder = 10_000))
        dao.insert(task("charging", sortOrder = 20_000, chargingOnly = true))

        val noWifi = dao.getRunnableQueued(
            limit = 5,
            hasInternet = true,
            wifiAvailable = false,
            charging = false,
            meteredBlocked = false,
        )
        assertEquals(listOf("runnable"), noWifi.map { it.id })

        val all = dao.getRunnableQueued(
            limit = 5,
            hasInternet = true,
            wifiAvailable = true,
            charging = true,
            meteredBlocked = false,
        )
        assertEquals(5, all.size)
        assertEquals("wifi-0", all.first().id)

        val offline = dao.getRunnableQueued(
            limit = 5,
            hasInternet = false,
            wifiAvailable = true,
            charging = true,
            meteredBlocked = false,
        )
        assertTrue(offline.isEmpty())
        assertEquals(62, dao.countQueued())
        val needs = dao.queueConstraintNeeds()
        assertTrue(needs.needsWifi)
        assertTrue(needs.needsCharging)
    }

    // transactional default + version CAS read-back.
    @Test
    fun cookieDefaultSwitchAndVersionCas() = runTest {
        val dao = database.cookieProfiles()
        fun profile(id: String, isDefault: Boolean, version: Long = 1) = CookieProfileEntity(
            id = id,
            label = id,
            siteKey = "example.com",
            allowedDomainsJson = "[]",
            encryptedPayloadBase64 = "payload-$id",
            initializationVectorBase64 = "iv",
            isDefaultForSite = isDefault,
            createdAtMillis = 1,
            updatedAtMillis = 1,
            version = version,
        )
        dao.saveAsDefault(profile("one", isDefault = true))
        dao.saveAsDefault(profile("two", isDefault = true))
        assertEquals("two", dao.getDefaultForSite("example.com")!!.id)
        assertFalse(dao.getById("one")!!.isDefaultForSite)

        dao.setDefault("one", "example.com", isDefault = true, now = 2)
        assertEquals("one", dao.getDefaultForSite("example.com")!!.id)
        assertFalse(dao.getById("two")!!.isDefaultForSite)

        // Stale materialized version cannot overwrite the newer payload.
        val stale = dao.updatePayloadIfVersion(
            id = "one",
            expectedVersion = 99,
            payload = "stale",
            iv = "iv2",
            cookieCount = 1,
            earliestExpiryMillis = 0,
            now = 3,
        )
        assertEquals(0, stale)
        assertEquals("payload-one", dao.getById("one")!!.encryptedPayloadBase64)

        val applied = dao.updatePayloadIfVersion(
            id = "one",
            expectedVersion = 1,
            payload = "rotated",
            iv = "iv2",
            cookieCount = 2,
            earliestExpiryMillis = 0,
            now = 3,
        )
        assertEquals(1, applied)
        val after = dao.getById("one")!!
        assertEquals("rotated", after.encryptedPayloadBase64)
        assertEquals(2L, after.version)

        assertEquals(7L, CookieVault.versionFromFileName("abc-job-v7.txt"))
        assertNull(CookieVault.versionFromFileName("abc-job.txt"))
    }

    // claim lease + targeted finish preserves user edits.
    @Test
    fun observedClaimLeaseAndTargetedFinish() = runTest {
        val dao = database.observedSources()
        dao.insert(
            ObservedSourceEntity(
                id = "s1",
                label = "Original",
                url = "https://example.test/feed",
                optionsJson = "{}",
                enabled = true,
                nextCheckAtMillis = 50,
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
        dao.insert(
            ObservedSourceEntity(
                id = "s2",
                label = "Free",
                url = "https://example.test/other",
                optionsJson = "{}",
                enabled = true,
                nextCheckAtMillis = 100,
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
        assertEquals(1, dao.claimDue("s1", "run-a", now = 200, expiresAtMillis = 10_000))
        // A second overlapping run cannot claim the same source.
        assertEquals(0, dao.claimDue("s1", "run-b", now = 200, expiresAtMillis = 10_000))
        // The claimed source does not fill the due list either, so a
        // run starting now still sees the claimable source behind it.
        assertEquals(listOf("s2"), dao.getDue(now = 200, limit = 1).map { it.id })
        // Once the lease expires the source is due again.
        assertEquals(
            listOf("s1", "s2"),
            dao.getDue(now = 10_000).map { it.id }.sorted(),
        )

        // User edits the label during the probe.
        val current = dao.getById("s1")!!
        dao.update(current.copy(label = "Renamed", enabled = false))

        val finished = dao.finishClaim(
            id = "s1",
            owner = "run-a",
            lastCheckedAtMillis = 300,
            nextCheckAtMillis = 400,
            lastError = "",
        )
        assertEquals(1, finished)
        val after = dao.getById("s1")!!
        assertEquals("Renamed", after.label)
        assertFalse(after.enabled)
        assertEquals(300L, after.lastCheckedAtMillis)
        assertEquals("", after.claimOwner)

        // Expired lease can be reclaimed.
        dao.update(after.copy(enabled = true, nextCheckAtMillis = 100))
        assertEquals(1, dao.claimDue("s1", "run-c", now = 200, expiresAtMillis = 250))
        assertEquals(1, dao.claimDue("s1", "run-d", now = 300, expiresAtMillis = 10_000))
        // The expired owner can no longer finish.
        assertEquals(
            0,
            dao.finishClaim("s1", "run-c", 300, 400, ""),
        )
    }

    // explicit paths contained; manifest adopt/rollback.
    @Test
    fun publishContainmentAndManifestIdempotency() {
        val root = tempFolder.newFolder("task")
        val inside = File(root, "video.mp4").apply { writeText("12345") }
        val outside = tempFolder.newFile("secret.txt").apply { writeText("secret") }
        File(root, "video.mp4.part").writeText("partial")
        val collected = collectPublishFiles(
            root,
            listOf(outside.absolutePath, inside.absolutePath, "/etc/passwd"),
        )
        assertEquals(listOf(inside.canonicalFile), collected)

        val destination = mutableMapOf<String, PublishedFile>()
        var publishCalls = 0
        var failSecond = true
        val audio = File(root, "audio.m4a").apply { writeText("abc") }
        fun publishOne(
            file: File,
            relativePath: String,
            onCreated: (PublishedFile) -> Unit,
        ): PublishedFile {
            publishCalls += 1
            if (failSecond && relativePath == "audio.m4a") {
                throw IOException("destination full")
            }
            val published = PublishedFile(
                uri = Uri.parse("content://dest/$relativePath"),
                name = file.name,
                mimeType = "application/octet-stream",
                sizeBytes = file.length(),
            )
            onCreated(published)
            destination[relativePath] = published
            return published
        }
        try {
            publishWithManifest(
                root = root,
                files = listOf(inside, audio),
                publishOne = ::publishOne,
                deleteOne = { published ->
                    destination.values.remove(published)
                },
                existsOne = { published -> published in destination.values },
            )
            fail("partial publish must throw")
        } catch (_: IOException) {
            // expected: first file rolled back
        }
        assertTrue(destination.isEmpty())

        // Retry succeeds and publishes each file once.
        failSecond = false
        val result = publishWithManifest(
            root = root,
            files = listOf(inside, audio),
            publishOne = ::publishOne,
            deleteOne = { true },
            existsOne = { published -> published in destination.values },
        )
        assertEquals(2, result.size)
        assertEquals(2, destination.size)

        // A further retry adopts the manifest instead of duplicating.
        val callsBefore = publishCalls
        val adopted = publishWithManifest(
            root = root,
            files = listOf(inside, audio),
            publishOne = ::publishOne,
            deleteOne = { true },
            existsOne = { published -> published in destination.values },
        )
        assertEquals(callsBefore, publishCalls)
        assertEquals(result.map { it.uri }, adopted.map { it.uri })
    }

    @Test
    fun publishRollbackFailureKeepsManifestForAdoption() {
        val root = tempFolder.newFolder("task2")
        val first = File(root, "a.mp4").apply { writeText("1234") }
        val second = File(root, "b.mp4").apply { writeText("1234") }
        val destination = mutableMapOf<String, PublishedFile>()
        var failSecond = true
        fun publishOne(
            file: File,
            relativePath: String,
            onCreated: (PublishedFile) -> Unit,
        ): PublishedFile {
            if (failSecond && relativePath == "b.mp4") throw IOException("boom")
            val published = PublishedFile(
                Uri.parse("content://dest/$relativePath"),
                file.name,
                "video/mp4",
                file.length(),
            )
            onCreated(published)
            destination[relativePath] = published
            return published
        }
        try {
            publishWithManifest(
                root, listOf(first, second), ::publishOne,
                deleteOne = { false },
                existsOne = { it in destination.values },
            )
            fail("must throw")
        } catch (_: IOException) {
            // expected; rollback failed so a.mp4 stays published + recorded
        }
        assertEquals(1, destination.size)
        failSecond = false
        var calls = 0
        val result = publishWithManifest(
            root, listOf(first, second),
            publishOne = { file, relativePath, onCreated ->
                calls += 1
                publishOne(file, relativePath, onCreated)
            },
            deleteOne = { true },
            existsOne = { it in destination.values },
        )
        assertEquals(2, result.size)
        assertEquals(1, calls)
        assertEquals(2, destination.size)
    }

    @Test
    fun publishIntentIsRecordedBeforeCopyAndPartialIsRemovedOnRetry() {
        val root = tempFolder.newFolder("task3")
        val source = File(root, "movie.mp4").apply { writeText("123456") }
        val destination = mutableMapOf<String, PublishedFile>()
        var attempt = 0
        var manifestPresentDuringCopy = false
        fun publishOne(
            file: File,
            relativePath: String,
            onCreated: (PublishedFile) -> Unit,
        ): PublishedFile {
            attempt += 1
            val published = PublishedFile(
                Uri.parse("content://dest/attempt$attempt/$relativePath"),
                file.name,
                "video/mp4",
                file.length(),
            )
            onCreated(published)
            manifestPresentDuringCopy =
                File(root, ".cassandra-publish-manifest").isFile
            destination[published.uri.toString()] = published
            if (attempt == 1) {
                // Process death mid-copy: the partial destination stays
                // behind and no cleanup runs.
                throw IOException("process died")
            }
            return published
        }
        try {
            publishWithManifest(
                root, listOf(source), ::publishOne,
                // Death also means the rollback delete never succeeds.
                deleteOne = { false },
                existsOne = { it in destination.values },
            )
            fail("must throw")
        } catch (_: IOException) {
            // expected; intent row and partial destination remain
        }
        assertTrue(manifestPresentDuringCopy)
        assertEquals(1, destination.size)

        // While the partial copy cannot be removed, publishing fails
        // instead of piling a second copy next to it.
        try {
            publishWithManifest(
                root, listOf(source), ::publishOne,
                deleteOne = { false },
                existsOne = { it in destination.values },
            )
            fail("undeletable partial must throw")
        } catch (_: IOException) {
            // expected
        }
        assertEquals(1, attempt)
        assertEquals(1, destination.size)

        // Retry removes the partial copy instead of adopting it, then
        // publishes exactly one complete file.
        val result = publishWithManifest(
            root, listOf(source), ::publishOne,
            deleteOne = { destination.remove(it.uri.toString()) != null },
            existsOne = { it in destination.values },
        )
        assertEquals(1, result.size)
        assertEquals(1, destination.size)
        assertEquals(result.single(), destination.values.single())

        // A further retry adopts the completed publish.
        val adopted = publishWithManifest(
            root, listOf(source), ::publishOne,
            deleteOne = { true },
            existsOne = { it in destination.values },
        )
        assertEquals(2, attempt)
        assertEquals(result.map { it.uri }, adopted.map { it.uri })
    }

    // corrupt settings preserved, salvaged, recoverable.
    @Test
    fun settingsCorruptionIsPreservedAndRecoverable() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val key = stringPreferencesKey("app_settings_json")

        // Legacy v1 payload decodes and is rewritten as a v2 envelope.
        dataStore.edit { it[key] = """{"maxConcurrentDownloads":4}""" }
        assertEquals(4, store.current().maxConcurrentDownloads)
        store.update { it.copy(maxConcurrentDownloads = 3) }
        val envelope = dataStore.data.first()[key]!!
        assertTrue(envelope.contains("\"version\":2"))
        assertEquals(3, store.current().maxConcurrentDownloads)

        // Unknown enum: salvaged values survive, payload preserved.
        dataStore.edit {
            it[key] = """{"maxConcurrentDownloads":5,"themeMode":"BOGUS"}"""
        }
        assertEquals(5, store.current().maxConcurrentDownloads)
        assertTrue(store.recoveryState.value is SettingsRecoveryState.Corrupt)
        store.update { it.copy(maxConcurrentDownloads = 2) }
        // The corrupt original is still preserved after the update.
        val preserved = dataStore.data.first()[
            stringPreferencesKey("app_settings_json_corrupt"),
        ]
        assertNotNull(preserved)
        assertTrue(preserved!!.contains("BOGUS"))
        // Restore applies the salvaged payload and clears recovery.
        assertTrue(store.restoreCorruptPayload())
        assertEquals(5, store.current().maxConcurrentDownloads)
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)

        // Unsalvageable payload: defaults run, original preserved, restore
        // fails without losing it, discard clears it.
        dataStore.edit { it[key] = """{"maxConcurrentDownloads":"five"}""" }
        assertEquals(
            AppSettings().maxConcurrentDownloads,
            store.current().maxConcurrentDownloads,
        )
        assertTrue(store.recoveryState.value is SettingsRecoveryState.Corrupt)
        assertFalse(store.restoreCorruptPayload())
        assertNotNull(
            dataStore.data.first()[stringPreferencesKey("app_settings_json_corrupt")],
        )
        store.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)
        assertNull(
            dataStore.data.first()[stringPreferencesKey("app_settings_json_corrupt")],
        )
    }

    // unreadable settings file preserved and surfaced, not wiped silently.
    @Test
    fun corruptSettingsFileIsQuarantinedAndSurfaced() = runTest {
        val dir = tempFolder.newFolder("datastore")
        val source = File(dir, "cassandra_settings.preferences_pb")
        source.writeBytes(byteArrayOf(1, 2, 3, 4))

        val preserved = SettingsStore.quarantineCorruptFile(dir, nowMillis = 10)
        assertNotNull(preserved)
        assertTrue(preserved!!.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
        // The original stays in place for DataStore to replace.
        assertTrue(source.exists())

        // A second incident never overwrites the first preserved copy.
        source.writeBytes(byteArrayOf(9, 9))
        val second = SettingsStore.quarantineCorruptFile(dir, nowMillis = 20)
        assertNotNull(second)
        assertTrue(second!!.name.contains("corrupt-20"))
        assertTrue(preserved.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))

        // The store surfaces the preserved copy instead of silently
        // running on defaults; restore keeps it, discard removes it.
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json, dir)
        store.current()
        val recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            4,
            (recovery as SettingsRecoveryState.Corrupt).payloadBytes,
        )
        assertFalse(store.restoreCorruptPayload())
        assertTrue(preserved.exists())
        store.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)
        assertFalse(preserved.exists())
        assertFalse(second.exists())
    }

    // quarantine copies are deduplicated, capped, and collision-safe;
    // a failed copy still surfaces the incident.
    @Test
    fun quarantineCopiesAreBoundedAndCopyFailureStillSurfaces() = runTest {
        val dir = tempFolder.newFolder("bounded")
        val source = File(dir, "cassandra_settings.preferences_pb")

        // Identical bytes are not copied twice.
        source.writeBytes(byteArrayOf(1))
        val first = SettingsStore.quarantineCorruptFile(dir, nowMillis = 10)!!
        first.setLastModified(1_000)
        assertEquals(
            first,
            SettingsStore.quarantineCorruptFile(dir, nowMillis = 20),
        )

        // Repeated distinct incidents keep only the newest copies,
        // even when timestamps collide.
        val kept = mutableListOf(first)
        for (index in 2..5) {
            source.writeBytes(byteArrayOf(index.toByte()))
            val copy = SettingsStore.quarantineCorruptFile(dir, nowMillis = 30)!!
            copy.setLastModified(index * 1_000L)
            kept += copy
        }
        val remaining = dir.listFiles()!!.filter {
            it.name.contains(".corrupt")
        }
        assertEquals(SettingsStore.MAX_QUARANTINE_FILES, remaining.size)
        assertFalse(first.exists())
        assertTrue(kept.last().exists())

        // A copy that cannot be written still surfaces as a
        // file-level recovery state instead of a silent reset.
        val blockedDir = tempFolder.newFolder("blocked")
        File(blockedDir, "cassandra_settings.preferences_pb")
            .writeBytes(byteArrayOf(7, 7, 7))
        val staging = File(
            blockedDir,
            "cassandra_settings.corrupt-40.preferences_pb.tmp",
        )
        staging.mkdirs()
        File(staging, "occupant").writeText("x")
        assertNull(SettingsStore.quarantineCorruptFile(blockedDir, nowMillis = 40))
        val blockedStore = SettingsStore(
            PreferenceDataStoreFactory.create(
                produceFile = { File(blockedDir, "settings.preferences_pb") },
            ),
            json,
            blockedDir,
        )
        blockedStore.current()
        val blockedRecovery = blockedStore.recoveryState.value
        assertTrue(blockedRecovery is SettingsRecoveryState.Corrupt)
        blockedRecovery as SettingsRecoveryState.Corrupt
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.FILE,
            blockedRecovery.kind,
        )
        assertEquals(3, blockedRecovery.payloadBytes)
        assertFalse(blockedStore.restoreCorruptPayload())
        blockedStore.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, blockedStore.recoveryState.value)
    }

    // mixed payload and file copies: restore first, file copy next.
    @Test
    fun mixedRecoveryOffersPayloadRestoreBeforeFileCopy() = runTest {
        val dir = tempFolder.newFolder("mixed")
        File(dir, "cassandra_settings.preferences_pb")
            .writeBytes(byteArrayOf(9, 9))
        val quarantined = SettingsStore.quarantineCorruptFile(dir, nowMillis = 10)!!
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json, dir)
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit {
            it[key] = """{"maxConcurrentDownloads":5,"themeMode":"BOGUS"}"""
        }
        assertEquals(5, store.current().maxConcurrentDownloads)
        var recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.PAYLOAD,
            (recovery as SettingsRecoveryState.Corrupt).kind,
        )

        // Discarding the surfaced payload copy does not delete the
        // preserved file the user has not seen yet; it surfaces next.
        store.discardCorruptPayload()
        assertTrue(quarantined.exists())
        recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.FILE,
            (recovery as SettingsRecoveryState.Corrupt).kind,
        )
        assertFalse(store.restoreCorruptPayload())
        store.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)
        assertFalse(quarantined.exists())
    }

    // discarding the file copy leaves an unseen payload copy.
    @Test
    fun discardFileCopyLeavesUnseenPayloadCopy() = runTest {
        val dir = tempFolder.newFolder("mixed-file-first")
        File(dir, "cassandra_settings.preferences_pb")
            .writeBytes(byteArrayOf(9, 9))
        val quarantined = SettingsStore.quarantineCorruptFile(dir, nowMillis = 10)!!
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json, dir)
        store.current()
        var recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.FILE,
            (recovery as SettingsRecoveryState.Corrupt).kind,
        )

        // A corrupt payload arrives while the file copy is surfaced;
        // discarding the file copy must not delete it unseen.
        val key = stringPreferencesKey("app_settings_json")
        val corruptKey = stringPreferencesKey("app_settings_json_corrupt")
        dataStore.edit {
            it[key] = """{"maxConcurrentDownloads":5,"themeMode":"BOGUS"}"""
            it[corruptKey] = """{"maxConcurrentDownloads":5,"themeMode":"BOGUS"}"""
        }
        store.discardCorruptPayload()
        assertFalse(quarantined.exists())
        assertNotNull(dataStore.data.first()[corruptKey])
        recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.PAYLOAD,
            (recovery as SettingsRecoveryState.Corrupt).kind,
        )
    }

    // mixed payload restore still surfaces the file copy next.
    @Test
    fun mixedRecoveryRestoreSurfacesFileCopy() = runTest {
        val dir = tempFolder.newFolder("mixed-restore")
        File(dir, "cassandra_settings.preferences_pb")
            .writeBytes(byteArrayOf(9, 9))
        val quarantined = SettingsStore.quarantineCorruptFile(dir, nowMillis = 10)!!
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "settings.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json, dir)
        val key = stringPreferencesKey("app_settings_json")
        dataStore.edit {
            it[key] = """{"maxConcurrentDownloads":5,"themeMode":"BOGUS"}"""
        }
        assertEquals(5, store.current().maxConcurrentDownloads)

        // Restoring the payload does not hide the preserved file:
        // it surfaces next, and discard clears it.
        assertTrue(store.restoreCorruptPayload())
        val recovery = store.recoveryState.value
        assertTrue(recovery is SettingsRecoveryState.Corrupt)
        assertEquals(
            SettingsRecoveryState.Corrupt.Kind.FILE,
            (recovery as SettingsRecoveryState.Corrupt).kind,
        )
        assertFalse(store.restoreCorruptPayload())
        assertTrue(quarantined.exists())
        store.discardCorruptPayload()
        assertEquals(SettingsRecoveryState.None, store.recoveryState.value)
        assertFalse(quarantined.exists())
    }

    // compare-and-restore never overwrites a newer value.
    @Test
    fun restoreIfCurrentOnlyAppliesToTheExpectedValue() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "restore.preferences_pb") },
        )
        val store = SettingsStore(dataStore, json)
        val imported = AppSettings(maxConcurrentDownloads = 3)
        val previous = AppSettings(maxConcurrentDownloads = 2)
        store.replace(imported)
        assertTrue(store.restoreIfCurrent(imported, previous))
        assertEquals(2, store.current().maxConcurrentDownloads)
        // A value that changed since is left untouched.
        assertFalse(store.restoreIfCurrent(imported, previous))
        assertEquals(2, store.current().maxConcurrentDownloads)
    }

    // conditional delete only removes the row that was read.
    @Test
    fun conditionalDeleteKeepsEditedRows() = runTest {
        val sources = database.observedSources()
        sources.insert(
            ObservedSourceEntity(
                id = "rollback-source",
                label = "Original",
                url = "https://example.test/feed",
                optionsJson = "{}",
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
        assertEquals(
            0,
            sources.deleteIfUnchanged(
                id = "rollback-source",
                label = "Edited",
                url = "https://example.test/feed",
                optionsJson = "{}",
                destinationUri = "",
                enabled = true,
                intervalMinutes = 360,
                wifiOnly = true,
                chargingOnly = false,
            ),
        )
        assertNotNull(sources.getById("rollback-source"))
        assertEquals(
            1,
            sources.deleteIfUnchanged(
                id = "rollback-source",
                label = "Original",
                url = "https://example.test/feed",
                optionsJson = "{}",
                destinationUri = "",
                enabled = true,
                intervalMinutes = 360,
                wifiOnly = true,
                chargingOnly = false,
            ),
        )
        assertNull(sources.getById("rollback-source"))

        val templates = database.commandTemplates()
        templates.insert(
            CommandTemplateEntity(
                id = "rollback-template",
                name = "Template",
                arguments = "--no-playlist",
                optionsJson = "",
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
        assertEquals(
            0,
            templates.deleteIfUnchanged(
                id = "rollback-template",
                name = "Template",
                arguments = "--edited",
                optionsJson = "",
            ),
        )
        assertNotNull(templates.getById("rollback-template"))
        assertEquals(
            1,
            templates.deleteIfUnchanged(
                id = "rollback-template",
                name = "Template",
                arguments = "--no-playlist",
                optionsJson = "",
            ),
        )
        assertNull(templates.getById("rollback-template"))
    }

    // taxonomy, deterministic local errors, redaction.
    @Test
    fun errorTaxonomyAndDeterministicRetryPolicy() {
        assertEquals(
            ErrorCategory.CANCELLATION,
            CancellationException().errorCategory(),
        )
        assertEquals(
            ErrorCategory.PROGRAMMING,
            NullPointerException().errorCategory(),
        )
        assertEquals(
            ErrorCategory.DETERMINISTIC_LOCAL,
            IllegalArgumentException("bad").errorCategory(),
        )
        assertEquals(
            ErrorCategory.TRANSIENT,
            IOException("reset").errorCategory(),
        )

        // Unknown engine failures are not auto-retried.
        val unknown = ErrorClassifier.classify("ERROR: something odd", 1)
        assertEquals(ErrorKind.UNKNOWN, unknown.kind)
        assertFalse(unknown.retryable)
        assertFalse(
            ErrorClassifier.shouldAutoRetry(unknown.kind, true, attempt = 1, maxAutoRetries = 3),
        )
        // Exit code 0 is never an error, whatever the log contains.
        assertEquals(
            ErrorKind.NONE,
            ErrorClassifier.classify("HTTP Error 403 then recovered", 0).kind,
        )
        // Transient network errors still retry.
        val network = ErrorClassifier.classify("ERROR: Connection reset by peer", 1)
        assertTrue(
            ErrorClassifier.shouldAutoRetry(
                network.kind,
                network.retryable,
                attempt = 1,
                maxAutoRetries = 3,
            ),
        )

        // Local deterministic errors classify by type and redact secrets.
        val cookie = ErrorClassifier.classifyLocal(
            GeneralSecurityException("decrypt failed cookie=session-secret"),
        )
        assertEquals(ErrorKind.COOKIE_INVALID, cookie.kind)
        assertFalse(cookie.retryable)
        assertFalse(cookie.technicalDetail.contains("session-secret"))
        assertEquals(
            ErrorKind.PERMISSION,
            ErrorClassifier.classifyLocal(SecurityException("denied")).kind,
        )
        assertEquals(
            ErrorKind.STORAGE,
            ErrorClassifier.classifyLocal(IOException("no space")).kind,
        )
        for (kind in ErrorClassifier.deterministicKinds) {
            assertFalse(
                "$kind must not auto-retry",
                ErrorClassifier.shouldAutoRetry(kind, true, 1, 3),
            )
        }

        // runCatchingCancellable rethrows cancellation and programming errors.
        try {
            runCatchingCancellable { throw CancellationException() }
            fail("cancellation must rethrow")
        } catch (_: CancellationException) {
            // expected
        }
        try {
            runCatchingCancellable { throw NullPointerException() }
            fail("programming error must rethrow")
        } catch (_: NullPointerException) {
            // expected
        }
        assertTrue(runCatchingCancellable { throw IOException("x") }.isFailure)
    }

    // real yt-dlp exit code is checked and carried. Real time: the
    // probe deadline uses withTimeout, which virtual test time would
    // fire before the blocking gateway call returns.
    @Test
    fun engineNonZeroExitThrowsWithRealCode() = runBlocking {
        val gateway = object : EngineGateway {
            override fun initialize() = Unit
            override fun version(): String = "2026.01.01"
            override fun update(channel: UpdateChannel) = Unit
            override fun execute(
                url: String,
                arguments: List<String>,
                processId: String,
                onProgress: (Float, Long, String) -> Unit,
            ): GatewayResponse = GatewayResponse(
                exitCode = 2,
                output = "ERROR: Unsupported URL",
                elapsedMillis = 1,
            )
            override fun destroyProcess(processId: String): Boolean = true
        }
        val engine = YtDlpEngine(ProbeParser(json), gateway)
        try {
            engine.probe(
                url = "https://example.test/x",
                flatPlaylist = false,
                options = DownloadOptions(),
            )
            fail("non-zero exit must throw")
        } catch (error: EngineExecutionException) {
            assertEquals(2, error.exitCode)
            assertEquals(
                ErrorKind.UNSUPPORTED,
                ErrorClassifier.classify(error.output, error.exitCode).kind,
            )
        }
    }

    // blocked reason explanation.
    @Test
    fun queueBlockReasonExplainsConstraints() {
        fun summary(
            status: TaskStatus = TaskStatus.QUEUED,
            wifiOnly: Boolean = false,
            chargingOnly: Boolean = false,
            scheduledAt: Long = 0,
        ) = TaskSummary(
            id = "t",
            url = "https://example.test",
            title = "t",
            status = status,
            phase = com.wyzro.cassandra.core.model.DownloadPhase.QUEUED,
            scheduledAtMillis = scheduledAt,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val online = QueueEnvironment(
            hasInternet = true,
            wifiAvailable = true,
            metered = false,
            charging = true,
        )
        assertNull(queueBlockReason(summary(), true, online))
        assertEquals(
            QueueBlockReason.NO_NETWORK,
            queueBlockReason(summary(), true, online.copy(hasInternet = false)),
        )
        assertEquals(
            QueueBlockReason.WAITING_FOR_WIFI,
            queueBlockReason(
                summary(wifiOnly = true),
                true,
                online.copy(wifiAvailable = false),
            ),
        )
        assertEquals(
            QueueBlockReason.METERED_NETWORK,
            queueBlockReason(summary(), false, online.copy(metered = true)),
        )
        assertEquals(
            QueueBlockReason.WAITING_FOR_CHARGING,
            queueBlockReason(
                summary(chargingOnly = true),
                true,
                online.copy(charging = false),
            ),
        )
        assertEquals(
            QueueBlockReason.SCHEDULED,
            queueBlockReason(
                summary(status = TaskStatus.SCHEDULED, scheduledAt = 10_000),
                true,
                online,
                nowMillis = 1_000,
            ),
        )
    }

    // The Downloads grid republishes its environment snapshot on
    // every battery/connectivity event; values that cannot change a
    // block reason must collapse so unchanged cards are not
    // recomposed, without altering any reason.
    @Test
    fun normalizedEnvironmentKeepsEveryBlockReason() {
        val task = TaskSummary(
            id = "t",
            url = "https://example.test",
            title = "t",
            status = TaskStatus.QUEUED,
            phase = com.wyzro.cassandra.core.model.DownloadPhase.QUEUED,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val base = QueueEnvironment(
            hasInternet = true,
            wifiAvailable = true,
            metered = false,
            charging = false,
        )
        for (battery in listOf<Int?>(null) + (0..100).toList()) {
            for (thermal in 0..6) {
                val raw = base.copy(
                    batteryPercent = battery,
                    thermalStatus = thermal,
                )
                assertEquals(
                    "battery=$battery thermal=$thermal",
                    queueBlockReason(task, true, raw),
                    queueBlockReason(task, true, raw.normalizedForBlockReason()),
                )
            }
        }
        // Drift above the thresholds collapses to one snapshot;
        // crossing a threshold still publishes a new one.
        assertEquals(
            base.copy(batteryPercent = 80, thermalStatus = 1)
                .normalizedForBlockReason(),
            base.copy(batteryPercent = 79, thermalStatus = 2)
                .normalizedForBlockReason(),
        )
        assertEquals(
            base.copy(batteryPercent = 12).normalizedForBlockReason(),
            base.copy(batteryPercent = 10).normalizedForBlockReason(),
        )
        assertTrue(
            base.copy(thermalStatus = 2).normalizedForBlockReason() !=
                base.copy(thermalStatus = 3).normalizedForBlockReason(),
        )
        assertEquals(
            QueueBlockReason.LOW_BATTERY,
            queueBlockReason(
                task,
                true,
                base.copy(batteryPercent = 15).normalizedForBlockReason(),
            ),
        )
        assertNull(
            queueBlockReason(
                task,
                true,
                base.copy(batteryPercent = 16).normalizedForBlockReason(),
            ),
        )
        // Free space stays exact: its threshold is per task.
        assertEquals(
            123_456_789L,
            base.copy(availableBytes = 123_456_789L)
                .normalizedForBlockReason().availableBytes,
        )
    }

    @Test
    fun availableBytesTreatsZeroTotalVolumeAsUnknown() {
        val storage = StoragePublisher(context)
        // The test environment reports a zero-capacity volume: that
        // is unmeasured free space, so enqueue preflight must not
        // refuse downloads for insufficient storage.
        assertNull(storage.availableBytes())

        // A measured volume with no free blocks is a full disk and
        // still reports zero.
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        ShadowStatFs.registerStats(root, 1_000, 0, 0)
        try {
            assertEquals(0L, storage.availableBytes())
        } finally {
            ShadowStatFs.unregisterStats(root)
        }
    }

    // Concurrent enqueue dedupes; the archive is Room-owned and the
    // archive file reconciles into Room and is deleted.
    @Test
    fun enqueueDedupeArchiveAndLegacyReconciliation() = runTest {
        val settingsStore = SettingsStore(context, json)
        val storage = StoragePublisher(context)
        val gateway = object : EngineGateway {
            override fun initialize() = Unit
            override fun version(): String = "2026.01.01"
            override fun update(channel: UpdateChannel) = Unit
            override fun execute(
                url: String,
                arguments: List<String>,
                processId: String,
                onProgress: (Float, Long, String) -> Unit,
            ): GatewayResponse = GatewayResponse(0, "", 1)
            override fun destroyProcess(processId: String): Boolean = true
        }
        val manager = DownloadManager(
            context = context,
            database = database,
            settingsStore = settingsStore,
            cookieVault = CookieVault(context, database.cookieProfiles(), json),
            storagePublisher = storage,
            engine = YtDlpEngine(ProbeParser(json), gateway),
            notifications = NotificationHelper(context),
            json = json,
            canRunCheck = { _, _ -> true },
            serviceStarter = {},
            settingsProvider = { AppSettings(notificationsEnabled = false) },
            settingsUpdater = {},
        )
        val spec = DownloadSpec(
            url = "https://example.test/watch?v=1",
            title = "Video",
            extractor = "youtube",
            mediaId = "m1",
        )
        val results = listOf(
            async { manager.enqueueNow(listOf(spec)) },
            async { manager.enqueueNow(listOf(spec)) },
        ).awaitAll()
        assertEquals(results[0], results[1])
        assertEquals(1, database.downloadTasks().getAll().size)

        // Room archive blocks re-enqueue when the archive option is on.
        database.downloadArchive().insert(
            DownloadArchiveEntity("youtube", "m2", "Old", 1),
        )
        // IGNORE semantics: first archive record wins.
        database.downloadArchive().insert(
            DownloadArchiveEntity("youtube", "m2", "Newer", 2),
        )
        val archivedSpec = spec.copy(
            mediaId = "m2",
            options = DownloadOptions(downloadArchive = true),
        )
        assertTrue(manager.enqueueNow(listOf(archivedSpec)).isEmpty())

        // Legacy archive file reconciles into Room, then disappears.
        val legacy = storage.legacyArchiveFile()
        legacy.parentFile?.mkdirs()
        legacy.writeText("vimeo 12345\nyoutube m9\n")
        manager.recoverInterrupted()
        assertTrue(database.downloadArchive().contains("vimeo", "12345"))
        assertTrue(database.downloadArchive().contains("youtube", "m9"))
        assertFalse(legacy.exists())
    }

    private companion object {
        // Exact v1 schema DDL (app/schemas/.../1.json).
        val V1_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `download_tasks` (`id` TEXT NOT NULL, " +
                "`parentId` TEXT, `url` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`thumbnailUrl` TEXT NOT NULL, `extractor` TEXT NOT NULL, " +
                "`mediaId` TEXT NOT NULL, `specJson` TEXT NOT NULL, " +
                "`specHash` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`phase` TEXT NOT NULL, `progressPercent` REAL NOT NULL, " +
                "`downloadedBytes` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, " +
                "`speedBytesPerSecond` INTEGER NOT NULL, `etaSeconds` INTEGER NOT NULL, " +
                "`attemptCount` INTEGER NOT NULL, `processId` TEXT NOT NULL, " +
                "`tempDirectory` TEXT NOT NULL, `outputUri` TEXT NOT NULL, " +
                "`outputName` TEXT NOT NULL, `outputMimeType` TEXT NOT NULL, " +
                "`outputSizeBytes` INTEGER NOT NULL, `errorKind` TEXT NOT NULL, " +
                "`errorMessage` TEXT NOT NULL, `scheduledAtMillis` INTEGER NOT NULL, " +
                "`wifiOnly` INTEGER NOT NULL, `chargingOnly` INTEGER NOT NULL, " +
                "`incognito` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, " +
                "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                "`startedAtMillis` INTEGER NOT NULL, `completedAtMillis` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_download_tasks_status_createdAtMillis` " +
                "ON `download_tasks` (`status`, `createdAtMillis`)",
            "CREATE INDEX IF NOT EXISTS `index_download_tasks_parentId` " +
                "ON `download_tasks` (`parentId`)",
            "CREATE INDEX IF NOT EXISTS `index_download_tasks_extractor_mediaId_specHash` " +
                "ON `download_tasks` (`extractor`, `mediaId`, `specHash`)",
            "CREATE TABLE IF NOT EXISTS `task_logs` (`id` INTEGER PRIMARY KEY " +
                "AUTOINCREMENT NOT NULL, `taskId` TEXT NOT NULL, `level` TEXT NOT NULL, " +
                "`message` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_task_logs_taskId_createdAtMillis` " +
                "ON `task_logs` (`taskId`, `createdAtMillis`)",
            "CREATE TABLE IF NOT EXISTS `cookie_profiles` (`id` TEXT NOT NULL, " +
                "`label` TEXT NOT NULL, `siteKey` TEXT NOT NULL, " +
                "`allowedDomainsJson` TEXT NOT NULL, " +
                "`encryptedPayloadBase64` TEXT NOT NULL, " +
                "`initializationVectorBase64` TEXT NOT NULL, " +
                "`cookieCount` INTEGER NOT NULL, `earliestExpiryMillis` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `captureMode` TEXT NOT NULL, " +
                "`isDefaultForSite` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL, " +
                "`lastValidatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_cookie_profiles_siteKey` " +
                "ON `cookie_profiles` (`siteKey`)",
            "CREATE INDEX IF NOT EXISTS `index_cookie_profiles_isDefaultForSite` " +
                "ON `cookie_profiles` (`isDefaultForSite`)",
            "CREATE TABLE IF NOT EXISTS `command_templates` (`id` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, `arguments` TEXT NOT NULL, " +
                "`optionsJson` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `observed_sources` (`id` TEXT NOT NULL, " +
                "`label` TEXT NOT NULL, `url` TEXT NOT NULL, `optionsJson` TEXT NOT NULL, " +
                "`destinationUri` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                "`intervalMinutes` INTEGER NOT NULL, `wifiOnly` INTEGER NOT NULL, " +
                "`chargingOnly` INTEGER NOT NULL, `lastCheckedAtMillis` INTEGER NOT NULL, " +
                "`nextCheckAtMillis` INTEGER NOT NULL, `lastError` TEXT NOT NULL, " +
                "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_observed_sources_enabled_nextCheckAtMillis` " +
                "ON `observed_sources` (`enabled`, `nextCheckAtMillis`)",
            "CREATE TABLE IF NOT EXISTS `download_archive` (`extractor` TEXT NOT NULL, " +
                "`mediaId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`downloadedAtMillis` INTEGER NOT NULL, " +
                "PRIMARY KEY(`extractor`, `mediaId`))",
        )
    }

    @Test
    fun settingsStoreConcurrentUpdatesAndLegacyKeys() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(tempFolder.root, "settings.preferences_pb") },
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
    fun clearTemporaryFilesRechecksProtectionBeforeDeleting() = runTest {
        val downloadsRoot = File(
            context.getExternalFilesDir(null) ?: context.filesDir,
            "downloads",
        )
        val resumed = File(downloadsRoot, "resumed-task").apply { mkdirs() }
        File(resumed, "media.part").writeText("partial")
        val update = File(context.cacheDir, "updates").apply { mkdirs() }
        File(update, "update.apk").writeText("apk")
        val junk = File(context.cacheDir, "junk").apply { mkdirs() }
        var cookieClears = 0
        val cleaner = AndroidTemporaryFileCleaner(context) { cookieClears++ }
        try {
            // The task becomes protected only after its directory
            // has been claimed for deletion, so it must be restored
            // with its partial file intact.
            var queries = 0
            cleaner.clear {
                queries++
                if (queries <= 2) emptySet() else setOf("resumed-task")
            }
            assertTrue(resumed.exists())
            assertEquals(
                "partial",
                File(resumed, "media.part").readText(),
            )
            assertTrue(File(update, "update.apk").exists())
            assertFalse(junk.exists())
            assertEquals(1, cookieClears)

            // Unprotected finished work is deleted.
            cleaner.clear { emptySet() }
            assertFalse(resumed.exists())
        } finally {
            resumed.deleteRecursively()
            update.deleteRecursively()
        }
    }
}
