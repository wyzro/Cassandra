package com.wyzro.cassandra.feature.downloads

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.fakes.FakeDownloadGateway
import com.wyzro.cassandra.fakes.FakeMessageSink
import com.wyzro.cassandra.fakes.FakeTaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsControllerTest {
    private fun detail() = TaskDetailUi(
        id = "done-1",
        url = "https://example.test/watch?v=1",
        title = "Video",
        spec = DownloadSpec(url = "https://example.test/watch?v=1"),
        status = TaskStatus.COMPLETED,
        phase = DownloadPhase.COMPLETED,
        createdAtMillis = 1,
        updatedAtMillis = 2,
    )

    @Test
    fun downloadAgainStartsServiceWhenQueued() = runTest {
        val downloads = FakeDownloadGateway()
        val messages = FakeMessageSink()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = DownloadsController(
            scope = scope,
            tasks = FakeTaskRepository(details = mapOf("done-1" to detail())),
            downloads = downloads,
            messages = messages,
            retentionDays = flowOf(0),
        )

        controller.downloadAgain("done-1")

        assertEquals(1, downloads.enqueued.size)
        assertTrue(downloads.started)
        assertEquals(
            listOf("res-${R.string.home_queued}"),
            messages.shown,
        )
        scope.cancel()
    }

    @Test
    fun downloadAgainReportsNothingQueuedWhenArchiveSkips() = runTest {
        val downloads = FakeDownloadGateway().apply {
            enqueueResult = { emptyList() }
        }
        val messages = FakeMessageSink()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = DownloadsController(
            scope = scope,
            tasks = FakeTaskRepository(details = mapOf("done-1" to detail())),
            downloads = downloads,
            messages = messages,
            retentionDays = flowOf(0),
        )

        controller.downloadAgain("done-1")

        assertFalse(downloads.started)
        assertEquals(
            listOf("res-${R.string.msg_nothing_added_to_queue}"),
            messages.shown,
        )
        scope.cancel()
    }

    @Test
    fun historyDerivedIsNotSubscribedUntilHistoryTabSelected() = runTest {
        val tasks = FakeTaskRepository(
            tasks = listOf(
                TaskSummary(
                    id = "done-1",
                    url = "https://example.test/watch?v=1",
                    title = "Video",
                    status = TaskStatus.COMPLETED,
                    phase = DownloadPhase.COMPLETED,
                    createdAtMillis = 1,
                    updatedAtMillis = 2,
                ),
            ),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = DownloadsController(
            scope = scope,
            tasks = tasks,
            downloads = FakeDownloadGateway(),
            messages = FakeMessageSink(),
            retentionDays = flowOf(0),
        )

        // Queue tab: no emissions and the storage projection behind
        // the aggregates is never subscribed.
        assertEquals(
            emptyList<DownloadsDerived>(),
            controller.historyDerivedForTab(historySelected = false)
                .toList(),
        )
        assertEquals(0, tasks.storageProjectionSubscriptions)

        // History tab: aggregates flow and the projection subscribes.
        val derived = controller.historyDerivedForTab(
            historySelected = true,
        ).first { it.completedIds.isNotEmpty() }
        assertEquals(listOf("done-1"), derived.completedIds)
        assertTrue(tasks.storageProjectionSubscriptions > 0)
        scope.cancel()
    }

    @Test
    fun taskListsAreNotSubscribedUntilTheirTabSelected() = runTest {
        fun summary(id: String, status: TaskStatus) = TaskSummary(
            id = id,
            url = "https://example.test/watch?v=$id",
            title = "Video $id",
            status = status,
            phase = DownloadPhase.QUEUED,
            createdAtMillis = 1,
            updatedAtMillis = 2,
        )
        val tasks = FakeTaskRepository(
            tasks = listOf(
                summary("queued-1", TaskStatus.QUEUED),
                summary("done-1", TaskStatus.COMPLETED),
            ),
        )
        // Virtual time so the WhileSubscribed timeout can elapse.
        val scope = CoroutineScope(
            SupervisorJob() + UnconfinedTestDispatcher(testScheduler),
        )
        val controller = DownloadsController(
            scope = scope,
            tasks = tasks,
            downloads = FakeDownloadGateway(),
            messages = FakeMessageSink(),
            retentionDays = flowOf(0),
        )

        // Hidden tab: no emissions and its list query never
        // subscribes, so progress ticks cannot rerun it.
        assertEquals(
            emptyList<List<TaskSummary>>(),
            controller.historyTasksForTab(historySelected = false)
                .toList(),
        )
        assertEquals(0, tasks.historySummariesSubscriptions)
        assertEquals(
            emptyList<List<TaskSummary>>(),
            controller.queueTasksForTab(queueSelected = false)
                .toList(),
        )
        assertEquals(0, tasks.queueSummariesSubscriptions)

        // Selected tab: the list flows and subscribes exactly the
        // selected query.
        var queue: List<TaskSummary> = emptyList()
        val queueJob = launch {
            controller.queueTasksForTab(queueSelected = true)
                .collect { queue = it }
        }
        runCurrent()
        assertEquals(listOf("queued-1"), queue.map { it.id })
        assertEquals(1, tasks.queueSummariesActiveSubscriptions)
        assertEquals(0, tasks.historySummariesSubscriptions)
        assertEquals(
            listOf("queued-1"),
            controller.queueTasksSnapshot().map { it.id },
        )

        // Leaving the tab ends the collector; after the
        // WhileSubscribed window the upstream query unsubscribes
        // instead of rerunning on every progress tick.
        queueJob.cancel()
        runCurrent()
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(0, tasks.queueSummariesActiveSubscriptions)

        val history = controller.historyTasksForTab(
            historySelected = true,
        ).first { it.isNotEmpty() }
        assertEquals(listOf("done-1"), history.map { it.id })
        assertTrue(tasks.historySummariesSubscriptions > 0)
        scope.cancel()
    }
}
