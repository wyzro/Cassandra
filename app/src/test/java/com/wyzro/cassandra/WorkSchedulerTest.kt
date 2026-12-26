package com.wyzro.cassandra

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.wyzro.cassandra.worker.WorkScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkSchedulerTest {
    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Workers never run: scheduling state and constraints are what
        // these tests assert, not worker execution.
        val config = Configuration.Builder()
            .setExecutor { }
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
    }

    private fun uniqueWork(name: String): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWork(name).get()

    private fun activeWork(name: String): List<WorkInfo> =
        uniqueWork(name).filter { it.state != WorkInfo.State.CANCELLED }

    @Test
    fun scheduleDownloadEnqueuesUniqueWakeupWithConstraints() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            wifiOnly = true,
            chargingOnly = true,
            nowMillis = now,
        )

        val work = activeWork("cassandra_queue_wakeup")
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
            wifiOnly = false,
            chargingOnly = false,
            nowMillis = now,
        )
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now - 60_000,
            wifiOnly = false,
            chargingOnly = true,
            nowMillis = now,
        )

        val work = activeWork("cassandra_queue_wakeup")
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
    fun cancelScheduledDownloadCancelsWakeup() {
        val now = 1_700_000_000_000L
        WorkScheduler.scheduleDownload(
            context = context,
            scheduledAtMillis = now + 60_000,
            wifiOnly = true,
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
            val work = activeWork(name)
            assertEquals(name, 1, work.size)
            assertTrue(name, work.single().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
        }
        val observed = activeWork("cassandra_observed_sources").single()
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

        assertEquals(1, activeWork("cassandra_recovery").size)
        assertEquals(1, activeWork("cassandra_observed_sources_once").size)
        assertEquals(1, activeWork("cassandra_engine_updates_once").size)
    }
}
