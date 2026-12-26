package com.wyzro.cassandra.core.engine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.fakes.FakeBlockingEngineGateway
import com.wyzro.cassandra.fakes.FakeThumbnailExtractor
import com.wyzro.cassandra.fakes.clearFileProviderCache
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import com.wyzro.cassandra.feature.EnqueueDownloads
import com.wyzro.cassandra.notification.NotificationHelper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Queue ownership and job joining run on manager-owned IO threads.
 * Tests that race a running job therefore use latches in real time;
 * sequential tests use virtual time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadManagerLifecycleTest {
    private val secretVault = testSecretVault()
    private val json = testJson(secretVault)

    private lateinit var context: Context
    private lateinit var database: CassandraDatabase
    private lateinit var gateway: FakeBlockingEngineGateway
    private lateinit var manager: DownloadManager
    private lateinit var thumbnailExtractor: FakeThumbnailExtractor
    private lateinit var thumbnailStore: LocalThumbnailStore

    @Volatile private var canRun = true

    @Volatile private var serviceStarts = 0

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsStore = SettingsStore(context, json)
        gateway = FakeBlockingEngineGateway()
        thumbnailExtractor = FakeThumbnailExtractor()
        thumbnailStore = LocalThumbnailStore(context, thumbnailExtractor)
        manager = DownloadManager(
            context = context,
            database = database,
            settingsStore = settingsStore,
            cookieVault = CookieVault(context, database.cookieProfiles(), json),
            storagePublisher = StoragePublisher(context),
            engine = YtDlpEngine(ProbeParser(json), gateway),
            notifications = NotificationHelper(context),
            json = json,
            canRunCheck = { _, _ -> canRun },
            serviceStarter = { serviceStarts += 1 },
            settingsProvider = {
                AppSettings(
                    notificationsEnabled = false,
                    autoRetry = false,
                    maxConcurrentDownloads = 1,
                )
            },
            settingsUpdater = {},
            localThumbnails = thumbnailStore,
        )
    }

    @After
    fun tearDown() {
        gateway.executeRelease.countDown()
        gateway.updateRelease.countDown()
        database.close()
    }

    private suspend fun enqueue(url: String = "https://example.test/watch?v=1"): String =
        manager.enqueueNow(listOf(DownloadSpec(url = url, title = "Video"))).single()

    private suspend fun task(id: String): DownloadTaskEntity? =
        database.downloadTasks().getById(id)

    private suspend fun failureDetail(id: String): String =
        database.taskLogs().getForTask(id)
            .joinToString(separator = " | ") { it.message }

    // Event-driven wait on the Room row; the timeout is real time
    // because the manager owns IO work outside the test scope.
    private suspend fun awaitStatus(id: String, status: TaskStatus) {
        withTimeout(5_000) {
            database.downloadTasks().observeById(id)
                .first { it?.status == status.name }
        }
    }

    private suspend fun insertTask(
        id: String,
        status: TaskStatus,
        processId: String = "",
    ) {
        database.downloadTasks().insert(
            DownloadTaskEntity(
                id = id,
                url = "https://example.test/watch?v=$id",
                title = id,
                specJson = json.encodeToString(
                    DownloadSpec.serializer(),
                    DownloadSpec(url = "https://example.test/watch?v=$id"),
                ),
                specHash = id,
                status = status.name,
                phase = "QUEUED",
                processId = processId,
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
    }

    @Test
    fun pauseRunningDestroysProcessAndKeepsPartialFiles() = runBlocking {
        gateway.blockExecute = true
        gateway.createPartialFile = true
        val id = enqueue()
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(id, TaskStatus.RUNNING)
        val tempDirectory = task(id)!!.tempDirectory
        assertTrue(File(tempDirectory, "video.mp4.part").exists())

        withTimeout(5_000) { manager.pauseNow(id) }

        val paused = task(id)!!
        assertEquals(TaskStatus.PAUSED.name, paused.status)
        assertEquals("", paused.processId)
        assertTrue("partial files are kept for resume", File(tempDirectory).exists())
        assertTrue(gateway.destroyedSnapshot().isNotEmpty())
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })
    }

    @Test
    fun pauseJoinsJobEvenWhenDestroyDoesNotUnblock() = runBlocking {
        gateway.blockExecute = true
        gateway.destroyUnblocks = false
        val id = enqueue()
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(id, TaskStatus.RUNNING)

        val pause = async(Dispatchers.Default) { manager.pauseNow(id) }
        delay(300)
        assertFalse("pause must join the job, not return early", pause.isCompleted)
        assertEquals(TaskStatus.RUNNING.name, task(id)!!.status)

        gateway.executeRelease.countDown()
        withTimeout(5_000) { pause.await() }
        assertEquals(TaskStatus.PAUSED.name, task(id)!!.status)
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })
    }

    @Test
    fun cancelHonorsDeletePartialFiles() = runBlocking {
        gateway.blockExecute = true
        gateway.createPartialFile = true
        val keepId = enqueue("https://example.test/watch?v=keep")
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(keepId, TaskStatus.RUNNING)
        val keepTemp = task(keepId)!!.tempDirectory
        assertTrue(File(keepTemp, "video.mp4.part").exists())

        withTimeout(5_000) { manager.cancelNow(keepId, deletePartialFiles = false) }
        assertEquals(TaskStatus.CANCELED.name, task(keepId)!!.status)
        assertTrue(File(keepTemp, "video.mp4.part").exists())
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })

        gateway.executeRelease = CountDownLatch(1)
        gateway.partialFileCreated = CountDownLatch(1)
        val deleteId = enqueue("https://example.test/watch?v=delete")
        val queue2 = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.partialFileCreated.await(5, TimeUnit.SECONDS))
        awaitStatus(deleteId, TaskStatus.RUNNING)
        val deleteTemp = task(deleteId)!!.tempDirectory
        assertTrue(File(deleteTemp, "video.mp4.part").exists())

        withTimeout(5_000) { manager.cancelNow(deleteId, deletePartialFiles = true) }
        assertEquals(TaskStatus.CANCELED.name, task(deleteId)!!.status)
        assertFalse("partial files must be deleted", File(deleteTemp).exists())
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue2.await() })
    }

    @Test
    fun removeRunningJoinsJobBeforeDeletingRowAndFiles() = runBlocking {
        gateway.blockExecute = true
        gateway.destroyUnblocks = false
        gateway.createPartialFile = true
        val id = enqueue()
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(id, TaskStatus.RUNNING)
        val tempDirectory = task(id)!!.tempDirectory

        val remove = async(Dispatchers.Default) { manager.removeNow(id, deleteDownloadedFile = false) }
        delay(300)
        assertFalse("remove must join the job instead of delaying", remove.isCompleted)
        assertNotNull(task(id))

        gateway.executeRelease.countDown()
        withTimeout(5_000) { remove.await() }
        assertNull(task(id))
        assertFalse(File(tempDirectory).exists())
        assertTrue(database.taskLogs().getForTask(id).isEmpty())
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })
    }

    @Test
    fun resumeGuardsByStatus() = runTest {
        insertTask("completed", TaskStatus.COMPLETED)
        insertTask("running", TaskStatus.RUNNING)
        insertTask("paused", TaskStatus.PAUSED)
        insertTask("failed", TaskStatus.FAILED)

        manager.resumeNow("completed")
        assertEquals(TaskStatus.COMPLETED.name, task("completed")!!.status)

        // A stale RUNNING row from a previous process is recovered to
        // INTERRUPTED before resume evaluates it, then requeued.
        manager.resumeNow("running")
        assertEquals(TaskStatus.QUEUED.name, task("running")!!.status)

        manager.resumeNow("paused")
        assertEquals(TaskStatus.QUEUED.name, task("paused")!!.status)
        manager.resumeNow("failed")
        assertEquals(TaskStatus.QUEUED.name, task("failed")!!.status)
        assertTrue(serviceStarts > 0)
    }

    @Test
    fun pauseAndCancelGuardsByStatus() = runTest {
        insertTask("completed", TaskStatus.COMPLETED)
        insertTask("failed", TaskStatus.FAILED)
        insertTask("queued", TaskStatus.QUEUED)

        manager.pauseNow("completed")
        assertEquals(TaskStatus.COMPLETED.name, task("completed")!!.status)
        manager.cancelNow("completed")
        assertEquals(TaskStatus.COMPLETED.name, task("completed")!!.status)
        manager.cancelNow("failed")
        assertEquals(TaskStatus.FAILED.name, task("failed")!!.status)

        manager.pauseNow("queued")
        assertEquals(TaskStatus.PAUSED.name, task("queued")!!.status)
        manager.cancelNow("queued")
        assertEquals(TaskStatus.CANCELED.name, task("queued")!!.status)
        // Cancel is idempotent.
        manager.cancelNow("queued")
        assertEquals(TaskStatus.CANCELED.name, task("queued")!!.status)
    }

    @Test
    fun recoveryNeverTouchesLiveTask() = runBlocking {
        gateway.blockExecute = true
        val liveId = enqueue()
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(liveId, TaskStatus.RUNNING)
        val liveProcessId = task(liveId)!!.processId
        assertTrue(liveProcessId.isNotBlank())
        insertTask("stale", TaskStatus.RUNNING, processId = "stale-proc")

        manager.recoverInterrupted()
        manager.recoverInterrupted()

        val live = task(liveId)!!
        assertEquals(TaskStatus.RUNNING.name, live.status)
        assertEquals(liveProcessId, live.processId)
        val stale = task("stale")!!
        assertEquals(TaskStatus.INTERRUPTED.name, stale.status)
        assertEquals("", stale.processId)

        withTimeout(5_000) { manager.cancelNow(liveId) }
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })
    }

    @Test
    fun timeoutCancelsProcessJoinsJobThenInterrupts() = runBlocking {
        gateway.blockExecute = true
        val id = enqueue()
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(id, TaskStatus.RUNNING)

        withTimeout(5_000) { manager.stopActiveTasksForTimeout() }

        val interrupted = task(id)!!
        assertEquals(TaskStatus.INTERRUPTED.name, interrupted.status)
        assertEquals("", interrupted.processId)
        assertTrue(gateway.destroyedSnapshot().isNotEmpty())
        assertEquals(QueueOutcome.HALTED, withTimeout(5_000) { queue.await() })

        // Idempotent, and the task can be resumed afterwards.
        manager.stopActiveTasksForTimeout()
        assertEquals(TaskStatus.INTERRUPTED.name, task(id)!!.status)
        manager.resumeNow(id)
        assertEquals(TaskStatus.QUEUED.name, task(id)!!.status)
        manager.cancelNow(id)
        assertEquals(TaskStatus.CANCELED.name, task(id)!!.status)
    }

    @Test
    fun blockedQueueReportsBlockedAndLaterDrains() = runTest {
        canRun = false
        val id = enqueue()
        assertEquals(QueueOutcome.BLOCKED, manager.processQueue())
        assertEquals(TaskStatus.QUEUED.name, task(id)!!.status)
        assertEquals(0, gateway.executeCount.get())

        canRun = true
        assertEquals(QueueOutcome.DRAINED, manager.processQueue())
        // Fake engine produced no file, so the task fails instead of
        // stranding in QUEUED.
        assertEquals(TaskStatus.FAILED.name, task(id)!!.status)
        assertEquals(1, gateway.executeCount.get())
    }

    @Test
    fun enqueueDuringRunningQueueIsNotStranded() = runBlocking {
        gateway.blockExecute = true
        val firstId = enqueue("https://example.test/watch?v=first")
        val queue = async(Dispatchers.Default) { manager.processQueue() }
        assertTrue(gateway.executeStarted.await(5, TimeUnit.SECONDS))
        awaitStatus(firstId, TaskStatus.RUNNING)

        val secondId = enqueue("https://example.test/watch?v=second")
        // A second queue caller waits for ownership instead of returning
        // a false drained/success result.
        val secondOwner = async(Dispatchers.Default) { manager.processQueue() }
        delay(300)
        assertFalse(secondOwner.isCompleted)

        gateway.executeRelease.countDown()
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { queue.await() })
        assertEquals(QueueOutcome.DRAINED, withTimeout(5_000) { secondOwner.await() })
        assertEquals(2, gateway.executeCount.get())
        assertEquals(TaskStatus.FAILED.name, task(firstId)!!.status)
        assertEquals(TaskStatus.FAILED.name, task(secondId)!!.status)
    }

    @Test
    fun breakOnExistingStopsAtArchivedItem() = runTest {
        database.downloadArchive().insert(
            DownloadArchiveEntity("youtube", "archived", "Old", 1),
        )
        fun spec(mediaId: String, breakOnExisting: Boolean) = DownloadSpec(
            url = "https://example.test/watch?v=$mediaId",
            title = mediaId,
            extractor = "youtube",
            mediaId = mediaId,
            options = DownloadOptions(
                downloadArchive = true,
                breakOnExisting = breakOnExisting,
            ),
        )
        // Without the option the archived item is skipped and the rest
        // is still enqueued.
        val skipped = manager.enqueueNow(
            listOf(spec("archived", false), spec("fresh", false)),
        )
        assertEquals(1, skipped.size)
        // With it, enqueueing stops at the archived item.
        val stopped = manager.enqueueNow(
            listOf(spec("archived", true), spec("later", true)),
        )
        assertTrue(stopped.isEmpty())
        assertEquals(
            listOf("fresh"),
            database.downloadTasks().getAll().map { it.mediaId },
        )
    }

    @Test
    fun queueGenerationCountsConcurrentNotifications() = runTest {
        val before = manager.queueGeneration.value
        (1..256).map {
            async(Dispatchers.Default) { manager.notifyQueueChanged() }
        }.awaitAll()
        assertEquals(before + 256, manager.queueGeneration.value)
    }

    // Share/quick enqueue carries only a host name; the probe on
    // download start must name the task, and the finished social
    // download must land in history with a local thumbnail.
    @Test
    @Config(sdk = [28])
    fun socialShareDownloadCompletesIntoHistoryWithTitleAndThumbnail() =
        runTest {
            gateway.probeJson = "{\"id\":\"7300\",\"title\":\"Dance clip\"," +
                "\"description\":\"Dance clip #fyp\"," +
                "\"thumbnail\":\"https://example.test/cover.jpg\"," +
                "\"extractor\":\"TikTok\"}"
            gateway.outputFileName = "Dance clip [7300].mp4"
            val spec = EnqueueDownloads.planUrls(
                settings = AppSettings(),
                urls = listOf("https://www.tiktok.com/@user/video/7300"),
                options = DownloadOptions(),
                meteredNetwork = false,
            ).specs.single()
            assertFalse(spec.incognito)
            assertEquals("tiktok.com", spec.title)

            val id = manager.enqueueNow(listOf(spec)).single()
            manager.processQueue()

            val completed = task(id)!!
            assertEquals(failureDetail(id), TaskStatus.COMPLETED.name, completed.status)
            assertFalse(completed.incognito)
            assertEquals("Dance clip", completed.title)
            assertEquals("TikTok", completed.extractor)
            assertEquals("7300", completed.mediaId)
            assertEquals(
                "https://example.test/cover.jpg",
                completed.thumbnailUrl,
            )
            assertTrue(completed.localThumbnailPath.isNotBlank())
            assertTrue(File(completed.localThumbnailPath).isFile)
            assertTrue(
                database.downloadTasks().observeHistorySummaries().first()
                    .any { it.id == id },
            )
            assertTrue(
                database.downloadTasks().observeRecentSummaries().first()
                    .any { it.id == id },
            )
            // Refreshed identity reaches the archive, not the bare link.
            assertTrue(database.downloadArchive().contains("TikTok", "7300"))
        }

    // When the metadata probe fails, the published file name still
    // names the task instead of leaving an untitled history entry.
    @Test
    @Config(sdk = [28])
    fun probeFailureFallsBackToOutputFilenameTitle() = runTest {
        gateway.probeFailure = RuntimeException("probe unavailable")
        gateway.outputFileName = "Instagram reel [abc].mp4"
        val spec = EnqueueDownloads.planUrls(
            settings = AppSettings(),
            urls = listOf("https://www.instagram.com/reel/abc/"),
            options = DownloadOptions(),
            meteredNetwork = false,
        ).specs.single()

        val id = manager.enqueueNow(listOf(spec)).single()
        manager.processQueue()

        val completed = task(id)!!
        assertEquals(failureDetail(id), TaskStatus.COMPLETED.name, completed.status)
        assertEquals("Instagram reel", completed.title)
        assertTrue(File(completed.localThumbnailPath).isFile)
        assertTrue(
            database.downloadTasks().observeHistorySummaries().first()
                .any { it.id == id && it.title == "Instagram reel" },
        )
    }

    // Incognito social downloads stay out of history and recent, and
    // store no local thumbnail.
    @Test
    @Config(sdk = [28])
    fun incognitoSocialDownloadStaysOutOfHistory() = runTest {
        gateway.outputFileName = "Private clip [7300].mp4"
        val id = manager.enqueueNow(
            listOf(
                DownloadSpec(
                    url = "https://www.tiktok.com/@user/video/7300",
                    title = "tiktok.com",
                    incognito = true,
                ),
            ),
        ).single()
        manager.processQueue()

        val completed = task(id)!!
        assertEquals(failureDetail(id), TaskStatus.COMPLETED.name, completed.status)
        assertTrue(completed.incognito)
        assertEquals("", completed.title)
        assertEquals("", completed.localThumbnailPath)
        assertFalse(thumbnailStore.fileFor(id).exists())
        assertTrue(
            database.downloadTasks().observeHistorySummaries().first()
                .none { it.id == id },
        )
        assertTrue(
            database.downloadTasks().observeRecentSummaries().first()
                .none { it.id == id },
        )
    }

    @Test
    fun backfillFixesUntitledCompletedTaskAndThumbnail() = runTest {
        val media = File(context.cacheDir, "old-clip.mp4")
            .apply { writeBytes(ByteArray(128) { 1 }) }
        database.downloadTasks().insert(
            DownloadTaskEntity(
                id = "old-social",
                url = "https://www.tiktok.com/@user/video/7300",
                title = "Untitled",
                extractor = "TikTok",
                mediaId = "7300",
                specJson = "{}",
                specHash = "hash-old",
                status = TaskStatus.COMPLETED.name,
                phase = "COMPLETED",
                outputUri = media.toURI().toString(),
                outputName = "Old clip [7300].mp4",
                createdAtMillis = 1,
                updatedAtMillis = 1,
                completedAtMillis = 2,
            ),
        )

        assertEquals(1, manager.backfillCompletedMetadata())
        val backfilled = task("old-social")!!
        assertEquals("Old clip", backfilled.title)
        assertTrue(File(backfilled.localThumbnailPath).isFile)
        // Bounded and idempotent: nothing left to fix on the next pass.
        assertEquals(0, manager.backfillCompletedMetadata())
    }

    @Test
    fun bulkControlsAndReorderActOnQueuedTasks() = runBlocking {
        val firstId = enqueue("https://example.test/watch?v=bulk-first")
        val secondId = enqueue("https://example.test/watch?v=bulk-second")
        val firstOrder = task(firstId)!!.sortOrder
        val secondOrder = task(secondId)!!.sortOrder
        assertTrue(firstOrder < secondOrder)

        val generationBefore = manager.queueGeneration.value
        manager.reorder(secondId, -1)
        withTimeout(5_000) {
            database.downloadTasks().observeById(secondId)
                .first { it?.sortOrder == firstOrder }
        }
        assertEquals(secondOrder, task(firstId)!!.sortOrder)
        // The queue change notification lands after the row swap;
        // wait for it before measuring the no-op reorder below.
        withTimeout(5_000) {
            manager.queueGeneration.first { it > generationBefore }
        }
        // Reordering past the head of the queue is a no-op.
        val generation = manager.queueGeneration.value
        manager.reorder(secondId, -1)
        delay(200)
        assertEquals(generation, manager.queueGeneration.value)
        assertEquals(firstOrder, task(secondId)!!.sortOrder)

        manager.pauseAll()
        awaitStatus(firstId, TaskStatus.PAUSED)
        awaitStatus(secondId, TaskStatus.PAUSED)

        manager.resumeAll()
        awaitStatus(firstId, TaskStatus.QUEUED)
        awaitStatus(secondId, TaskStatus.QUEUED)
        assertTrue(serviceStarts > 0)

        manager.cancelAll()
        awaitStatus(firstId, TaskStatus.CANCELED)
        awaitStatus(secondId, TaskStatus.CANCELED)
    }

    @Test
    fun recoveryGateRunsOnceButExplicitRecoveryRepeats() = runTest {
        insertTask("stale", TaskStatus.RUNNING, processId = "stale-1")
        insertTask("waiting", TaskStatus.QUEUED)

        manager.recoverInterrupted()
        assertEquals(TaskStatus.INTERRUPTED.name, task("stale")!!.status)
        assertEquals("", task("stale")!!.processId)
        assertEquals(TaskStatus.QUEUED.name, task("waiting")!!.status)

        // The gate is spent: a later ensureRecovered must not interrupt
        // work that started after startup recovery.
        insertTask("later", TaskStatus.RUNNING, processId = "later-1")
        manager.ensureRecovered()
        assertEquals(TaskStatus.RUNNING.name, task("later")!!.status)

        // Explicit recovery still settles tasks no live job owns.
        manager.recoverInterrupted()
        assertEquals(TaskStatus.INTERRUPTED.name, task("later")!!.status)
        assertEquals(TaskStatus.QUEUED.name, task("waiting")!!.status)
    }
}
