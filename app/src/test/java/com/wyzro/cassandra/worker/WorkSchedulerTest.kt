package com.wyzro.cassandra.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.service.DownloadService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkSchedulerTest {
    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Startup maintenance refreshes (and, with an empty queue,
        // cancels) the queue wakeup; let it finish so it cannot cancel
        // a wakeup a test just scheduled.
        runBlocking { (context as CassandraApplication).startupJob.join() }
        workManager = WorkManager.getInstance(context)
        // Isolate tests without replacing the WorkManager instance:
        // reinitializing per test closes the previous database while
        // its queued operations can still run against it.
        workManager.cancelAllWork().result.get()
        workManager.pruneWork().result.get()
    }

    companion object {
        @BeforeClass
        @JvmStatic
        fun initializeWorkManager() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            // Workers never run: scheduling state and constraints are
            // what these tests assert, not worker execution.
            val config = Configuration.Builder()
                .setExecutor { }
                .build()
            WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        }
    }

    private fun uniqueWork(name: String): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWork(name).get()

    private fun activeWork(name: String): List<WorkInfo> =
        uniqueWork(name).filter { it.state != WorkInfo.State.CANCELLED }

    // Enqueue operations apply asynchronously; poll briefly instead of
    // racing the WorkManager executor with an immediate query.
    private fun awaitActiveWork(name: String): List<WorkInfo> {
        val deadline = System.currentTimeMillis() + 5_000
        var work = activeWork(name)
        while (work.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
            work = activeWork(name)
        }
        return work
    }

    @Test
    fun scheduleDownloadEnqueuesUniqueWakeupWithConstraints() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            unmeteredOnly = true,
            chargingOnly = true,
            nowMillis = now,
        )

        val work = awaitActiveWork("cassandra_queue_wakeup")
        assertEquals(1, work.size)
        assertEquals(WorkInfo.State.ENQUEUED, work.single().state)
        assertEquals(
            NetworkType.UNMETERED,
            work.single().constraints.requiredNetworkType,
        )
        assertTrue(work.single().constraints.requiresCharging())
        assertEquals(60_000L, work.single().initialDelayMillis)
    }

    @Test
    fun scheduleDownloadReplacesPreviousWakeup() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            unmeteredOnly = false,
            chargingOnly = false,
            nowMillis = now,
        )
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now - 60_000,
            unmeteredOnly = false,
            chargingOnly = true,
            nowMillis = now,
        )

        val work = awaitActiveWork("cassandra_queue_wakeup")
        assertEquals(1, work.size)
        assertEquals(
            NetworkType.CONNECTED,
            work.single().constraints.requiredNetworkType,
        )
        assertTrue(work.single().constraints.requiresCharging())
        // A past schedule time is due immediately, never negative.
        assertEquals(0L, work.single().initialDelayMillis)
    }

    @Test
    fun enqueueQueueWakeupNowKeepsSingleImmediateWakeup() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            unmeteredOnly = false,
            chargingOnly = false,
            nowMillis = now,
        )
        WorkScheduler.enqueueQueueWakeupNow(context)
        WorkScheduler.enqueueQueueWakeupNow(context)

        // The immediate wakeup is its own unique work: it neither
        // replaces the scheduled wakeup nor duplicates itself.
        assertEquals(1, awaitActiveWork("cassandra_queue_wakeup").size)
        val immediate = awaitActiveWork("cassandra_queue_wakeup_now")
        assertEquals(1, immediate.size)
        assertEquals(WorkInfo.State.ENQUEUED, immediate.single().state)
        assertEquals(0L, immediate.single().initialDelayMillis)
    }

    @Test
    fun cancelScheduledDownloadCancelsWakeup() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            unmeteredOnly = true,
            chargingOnly = false,
            nowMillis = now,
        )
        WorkScheduler.cancelScheduledDownload(context)

        assertTrue(activeWork("cassandra_queue_wakeup").isEmpty())
    }

    @Test
    fun schedulePeriodicEnqueuesUniquePeriodicWork() {
        WorkScheduler.schedulePeriodic(context)
        WorkScheduler.schedulePeriodic(context)

        listOf(
            "cassandra_observed_sources",
            "cassandra_engine_updates",
            "cassandra_cleanup",
        ).forEach { name ->
            val work = awaitActiveWork(name)
            assertEquals(name, 1, work.size)
            assertTrue(name, work.single().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
        }
        val observed = awaitActiveWork("cassandra_observed_sources").single()
        assertEquals(
            NetworkType.CONNECTED,
            observed.constraints.requiredNetworkType,
        )
    }

    @Test
    fun recoveryAndManualChecksEnqueueUniqueWork() {
        WorkScheduler.enqueueRecovery(context)
        WorkScheduler.checkObservedSourcesNow(context)
        WorkScheduler.checkObservedSourcesNow(context)
        WorkScheduler.enqueueEngineCheck(context)

        assertEquals(1, awaitActiveWork("cassandra_recovery").size)
        assertEquals(1, awaitActiveWork("cassandra_observed_sources_once").size)
        assertEquals(1, awaitActiveWork("cassandra_engine_updates_once").size)
    }

    @Test
    fun observedContinuationAppendsAfterSameStageRun() {
        WorkScheduler.enqueueObservedContinuation(context, stage = 1, depth = 1)
        WorkScheduler.enqueueObservedContinuation(context, stage = 1, depth = 2)
        WorkScheduler.enqueueObservedContinuation(context, stage = 0, depth = 1)

        // The second stage-1 continuation appends after the first
        // instead of being dropped, so a deferred wakeup cannot be
        // lost against a run with an older due-source snapshot.
        val deadline = System.currentTimeMillis() + 5_000
        var stageOne = activeWork("cassandra_observed_sources_continue_1")
        while (stageOne.size < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
            stageOne = activeWork("cassandra_observed_sources_continue_1")
        }
        assertEquals(2, stageOne.size)
        assertEquals(
            1,
            awaitActiveWork("cassandra_observed_sources_continue_0").size,
        )
        assertEquals(
            NetworkType.CONNECTED,
            stageOne.first().constraints.requiredNetworkType,
        )
    }

    @Test
    fun workersRecoverCleanAndRespectEngineSettings() = runTest {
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

        // Recovery interrupts work no live process owns. The row is
        // incognito so the startup watchdog, which requeues
        // interrupted work on its own schedule, cannot race the
        // recovery and scheduled-worker assertions below.
        database.downloadTasks().insert(
            task("worker-running", "RUNNING", now, incognito = true),
        )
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
    fun startupEngineCheckSkipsWithinDailyInterval() = runTest {
        val app = context as CassandraApplication
        val checkedAt = System.currentTimeMillis()
        // Maintenance off is never urgent, so a startup check inside
        // the daily interval is skipped whether the bundled engine
        // is stale or fresh.
        app.container.settingsStore.update {
            it.copy(
                autoCheckEngineUpdates = false,
                autoUpdateEngine = false,
                engineLastCheckedMillis = checkedAt,
            )
        }
        val stored = app.container.settingsStore.current()
        assertEquals(checkedAt, stored.engineLastCheckedMillis)
        assertEquals(false, stored.autoCheckEngineUpdates)
        assertEquals(false, stored.autoUpdateEngine)
        val engine = TestListenableWorkerBuilder<EngineUpdateWorker>(context)
            .setInputData(
                workDataOf(WorkScheduler.ENGINE_CHECK_STARTUP_KEY to true),
            )
            // First run, not a WorkManager retry (retries bypass).
            .setRunAttemptCount(0)
            .build()
        assertEquals(ListenableWorker.Result.success(), engine.doWork())
        // The early return happens before any settings write, so the
        // recorded check time is untouched.
        assertEquals(
            checkedAt,
            app.container.settingsStore.current().engineLastCheckedMillis,
        )
    }

    @Test
    fun schedulePeriodicEnqueuesWatchdogAndChargingWifiSelfTest() {
        WorkScheduler.schedulePeriodic(context)
        WorkScheduler.schedulePeriodic(context)

        val watchdog = awaitActiveWork("cassandra_watchdog")
        assertEquals(1, watchdog.size)
        assertTrue(watchdog.single().constraints.requiresBatteryNotLow())

        val selfTest = awaitActiveWork("cassandra_self_test")
        assertEquals(1, selfTest.size)
        assertEquals(
            NetworkType.UNMETERED,
            selfTest.single().constraints.requiredNetworkType,
        )
        assertTrue(selfTest.single().constraints.requiresCharging())
    }

    @Test
    fun watchdogRequeuesInterruptedAndSelfTestRecordsResult() = runTest {
        val app = context as CassandraApplication
        val database = app.container.database
        val now = System.currentTimeMillis()
        database.downloadTasks().insert(
            DownloadTaskEntity(
                id = "watchdog-interrupted",
                url = "https://example.com/watchdog-interrupted",
                title = "watchdog-interrupted",
                specJson = "{}",
                specHash = "watchdog-interrupted",
                status = "INTERRUPTED",
                phase = "QUEUED",
                createdAtMillis = now,
                updatedAtMillis = now,
            ),
        )

        val watchdog = TestListenableWorkerBuilder<WatchdogWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), watchdog.doWork())
        assertEquals(
            "QUEUED",
            database.downloadTasks().getById("watchdog-interrupted")?.status,
        )

        val selfTest = TestListenableWorkerBuilder<SelfTestWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), selfTest.doWork())
        val record = app.container.stabilityFiles.latestSelfTest()
        assertNotNull(record)
        assertTrue(record!!.checks.isNotEmpty())
        assertTrue(record.atMillis > 0)

        // Keep the shared test database clean for other worker tests.
        database.downloadTasks().deleteById("watchdog-interrupted")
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
