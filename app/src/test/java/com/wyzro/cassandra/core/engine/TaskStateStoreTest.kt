package com.wyzro.cassandra.core.engine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.model.TaskStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskStateStoreTest {
    private lateinit var database: CassandraDatabase
    private lateinit var store: TaskStateStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = TaskStateStore(
            database.downloadTasks(),
            database.taskLogs(),
            clock = { 1_000L },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun task(id: String, status: TaskStatus) = DownloadTaskEntity(
        id = id,
        url = "https://example.test/watch?v=$id",
        title = id,
        specJson = "{}",
        specHash = id,
        status = status.name,
        phase = "QUEUED",
        createdAtMillis = 1,
        updatedAtMillis = 1,
    )

    private suspend fun insert(id: String, status: TaskStatus) {
        database.downloadTasks().insert(task(id, status))
    }

    private suspend fun statusOf(id: String): String? =
        database.downloadTasks().getById(id)?.status

    @Test
    fun transitionTableRejectsIllegalStatusChanges() {
        assertTrue(TaskTransitions.canTransition(TaskStatus.QUEUED, TaskStatus.RUNNING))
        assertTrue(TaskTransitions.canTransition(TaskStatus.RUNNING, TaskStatus.PAUSED))
        assertTrue(TaskTransitions.canTransition(TaskStatus.CANCELING, TaskStatus.CANCELED))
        assertTrue(TaskTransitions.canTransition(TaskStatus.FAILED, TaskStatus.QUEUED))
        assertTrue(TaskTransitions.canTransition(TaskStatus.CANCELED, TaskStatus.QUEUED))
        assertFalse(TaskTransitions.canTransition(TaskStatus.COMPLETED, TaskStatus.QUEUED))
        assertFalse(TaskTransitions.canTransition(TaskStatus.COMPLETED, TaskStatus.RUNNING))
        assertFalse(TaskTransitions.canTransition(TaskStatus.PAUSED, TaskStatus.RUNNING))
        assertFalse(TaskTransitions.canTransition(TaskStatus.PAUSED, TaskStatus.COMPLETED))
        assertFalse(TaskTransitions.canTransition(TaskStatus.CANCELING, TaskStatus.COMPLETED))
        assertFalse(TaskTransitions.canTransition(TaskStatus.CANCELING, TaskStatus.PAUSED))
        assertFalse(TaskTransitions.canTransition(TaskStatus.QUEUED, TaskStatus.COMPLETED))
        // Same-status field updates are always allowed.
        assertTrue(TaskTransitions.canTransition(TaskStatus.RUNNING, TaskStatus.RUNNING))
    }

    @Test
    fun illegalTransitionIsNotWritten() = runTest {
        insert("done", TaskStatus.COMPLETED)
        val result = store.update("done") { it.copy(status = TaskStatus.QUEUED.name) }
        assertNull(result)
        assertEquals(TaskStatus.COMPLETED.name, statusOf("done"))
    }

    @Test
    fun progressCannotOverwritePausedOrTerminal() = runTest {
        insert("paused", TaskStatus.PAUSED)
        insert("done", TaskStatus.COMPLETED)
        for (id in listOf("paused", "done")) {
            val result = store.updateIfStatus(id, setOf(TaskStatus.RUNNING)) {
                it.copy(progressPercent = 42f, status = TaskStatus.RUNNING.name)
            }
            assertNull(result)
            assertEquals(0f, database.downloadTasks().getById(id)!!.progressPercent)
        }
        assertEquals(TaskStatus.PAUSED.name, statusOf("paused"))
        assertEquals(TaskStatus.COMPLETED.name, statusOf("done"))
    }

    @Test
    fun claimOnlySucceedsFromQueued() = runTest {
        insert("queued", TaskStatus.QUEUED)
        insert("paused", TaskStatus.PAUSED)
        assertNotNull(
            store.updateIfStatus("queued", setOf(TaskStatus.QUEUED)) {
                it.copy(status = TaskStatus.RUNNING.name)
            },
        )
        assertNull(
            store.updateIfStatus("paused", setOf(TaskStatus.QUEUED)) {
                it.copy(status = TaskStatus.RUNNING.name)
            },
        )
        assertEquals(TaskStatus.PAUSED.name, statusOf("paused"))
    }

    @Test
    fun concurrentProgressAndPauseLinearizeToPaused() = runTest {
        insert("race", TaskStatus.RUNNING)
        val writers = (1..40).map { index ->
            async {
                store.updateIfStatus("race", setOf(TaskStatus.RUNNING)) {
                    it.copy(progressPercent = index.toFloat())
                }
            }
        }
        val pause = async {
            store.updateIfStatus("race", setOf(TaskStatus.RUNNING)) {
                it.copy(status = TaskStatus.PAUSED.name, speedBytesPerSecond = 0)
            }
        }
        writers.awaitAll()
        assertNotNull(pause.await())
        val final = database.downloadTasks().getById("race")!!
        assertEquals(TaskStatus.PAUSED.name, final.status)
        // No progress write may land after the pause: one more attempt is
        // rejected and the stored progress is unchanged.
        val progressAtPause = final.progressPercent
        assertNull(
            store.updateIfStatus("race", setOf(TaskStatus.RUNNING)) {
                it.copy(progressPercent = 99f)
            },
        )
        assertEquals(
            progressAtPause,
            database.downloadTasks().getById("race")!!.progressPercent,
        )
    }

    @Test
    fun concurrentCancelAndCompleteHaveExactlyOneWinner() = runTest {
        repeat(20) { round ->
            val id = "race-$round"
            insert(id, TaskStatus.RUNNING)
            val cancel = async {
                store.updateIfStatus(id, setOf(TaskStatus.RUNNING)) {
                    it.copy(status = TaskStatus.CANCELING.name)
                }
            }
            val complete = async {
                store.updateIfStatus(id, setOf(TaskStatus.RUNNING)) {
                    it.copy(status = TaskStatus.COMPLETED.name)
                }
            }
            val results = listOf(cancel.await(), complete.await())
            assertEquals("round $round", 1, results.count { it != null })
            val final = statusOf(id)
            assertTrue(
                final == TaskStatus.CANCELING.name || final == TaskStatus.COMPLETED.name,
            )
        }
    }

    @Test
    fun logInsertAfterDeleteDoesNotOrphan() = runTest {
        insert("gone", TaskStatus.RUNNING)
        assertTrue(
            store.insertLogIfTaskExists(
                TaskLogEntity(taskId = "gone", level = "info", message = "hi", createdAtMillis = 1),
            ),
        )
        store.deleteTask("gone")
        assertNull(database.downloadTasks().getById("gone"))
        assertTrue(database.taskLogs().getForTask("gone").isEmpty())
        assertFalse(
            store.insertLogIfTaskExists(
                TaskLogEntity(taskId = "gone", level = "info", message = "late", createdAtMillis = 2),
            ),
        )
        assertTrue(database.taskLogs().getForTask("gone").isEmpty())
    }

    @Test
    fun updateOfDeletedTaskDoesNotResurrect() = runTest {
        insert("gone", TaskStatus.QUEUED)
        store.deleteTask("gone")
        assertNull(store.update("gone") { it.copy(status = TaskStatus.RUNNING.name) })
        assertNull(database.downloadTasks().getById("gone"))
    }

    @Test
    fun recoveryExcludesLiveTasks() = runTest {
        insert("live", TaskStatus.RUNNING)
        insert("stale", TaskStatus.RUNNING)
        insert("stale-canceling", TaskStatus.CANCELING)
        insert("queued", TaskStatus.QUEUED)
        database.downloadTasks().update(
            database.downloadTasks().getById("live")!!.copy(processId = "live-proc"),
        )

        val changed = database.downloadTasks()
            .markActiveInterruptedExcluding(now = 100, liveTaskIds = listOf("live"))

        assertEquals(2, changed)
        val live = database.downloadTasks().getById("live")!!
        assertEquals(TaskStatus.RUNNING.name, live.status)
        assertEquals("live-proc", live.processId)
        assertEquals(TaskStatus.INTERRUPTED.name, statusOf("stale"))
        assertEquals(TaskStatus.INTERRUPTED.name, statusOf("stale-canceling"))
        assertEquals(TaskStatus.QUEUED.name, statusOf("queued"))

        // Idempotent: a second recovery changes nothing.
        assertEquals(
            0,
            database.downloadTasks()
                .markActiveInterruptedExcluding(now = 200, liveTaskIds = listOf("live")),
        )
    }

    @Test
    fun logTrimWaitsForSlackThenKeepsNewestCapRows() = runTest {
        insert("chatty", TaskStatus.RUNNING)
        fun rows(from: Int, count: Int) = (from until from + count).map {
            TaskLogEntity(
                taskId = "chatty",
                level = "info",
                message = "line-$it",
                createdAtMillis = it.toLong(),
            )
        }
        val cap = 10
        val slack = TaskStateStore.LOG_TRIM_SLACK
        // At cap + slack the log is left alone instead of rescanning
        // the kept rows on every batch.
        assertTrue(store.insertLogsIfTaskExists(rows(0, cap + slack), cap))
        assertEquals(cap + slack, database.taskLogs().countForTask("chatty"))
        // One row past the slack trims back to the newest cap rows.
        assertTrue(store.insertLogsIfTaskExists(rows(cap + slack, 1), cap))
        val kept = database.taskLogs().getForTask("chatty")
        assertEquals(cap, kept.size)
        assertEquals("line-${cap + slack - cap + 1}", kept.first().message)
        assertEquals("line-${cap + slack}", kept.last().message)
    }
}
