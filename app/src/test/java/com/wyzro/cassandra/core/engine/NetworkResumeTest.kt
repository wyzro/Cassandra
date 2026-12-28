package com.wyzro.cassandra.core.engine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.TaskStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Connectivity-regain release: only tasks parked by a network failure
 * move early, user-paused tasks never do, and the release is capped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkResumeTest {
    private lateinit var database: CassandraDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insert(
        id: String,
        status: TaskStatus,
        errorKind: ErrorKind = ErrorKind.NONE,
        scheduledAtMillis: Long = 0,
        sortOrder: Long = 0,
    ) {
        database.downloadTasks().insert(
            DownloadTaskEntity(
                id = id,
                url = "https://example.test/watch?v=$id",
                title = id,
                specJson = "{}",
                specHash = "hash-$id",
                status = status.name,
                phase = "QUEUED",
                errorKind = errorKind.name,
                scheduledAtMillis = scheduledAtMillis,
                sortOrder = sortOrder,
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
    }

    private suspend fun status(id: String): String? =
        database.downloadTasks().getById(id)?.status

    @Test
    fun releaseMovesOnlyNetworkParkedTasks(): Unit = runBlocking {
        insert("net-1", TaskStatus.SCHEDULED, ErrorKind.NETWORK, scheduledAtMillis = 9_999)
        insert("net-2", TaskStatus.SCHEDULED, ErrorKind.NETWORK, scheduledAtMillis = 8_888)
        insert("rate", TaskStatus.SCHEDULED, ErrorKind.RATE_LIMITED, scheduledAtMillis = 9_999)
        insert("paused", TaskStatus.PAUSED, ErrorKind.NETWORK)
        insert("queued", TaskStatus.QUEUED)
        insert("failed", TaskStatus.FAILED, ErrorKind.NETWORK)

        val released = database.downloadTasks().releaseNetworkScheduled(
            now = 5_000,
            limit = NetworkResumePolicy.MAX_RELEASE_PER_EVENT,
        )

        assertEquals(2, released)
        assertEquals(TaskStatus.QUEUED.name, status("net-1"))
        assertEquals(TaskStatus.QUEUED.name, status("net-2"))
        assertEquals(0L, database.downloadTasks().getById("net-1")?.scheduledAtMillis)
        // Rate-limit backoff and the user's own pause are untouched.
        assertEquals(TaskStatus.SCHEDULED.name, status("rate"))
        assertEquals(TaskStatus.PAUSED.name, status("paused"))
        assertEquals(TaskStatus.FAILED.name, status("failed"))

        // A second release is a no-op: nothing left to move, no loop.
        assertEquals(
            0,
            database.downloadTasks().releaseNetworkScheduled(now = 6_000, limit = 50),
        )
    }

    @Test
    fun releaseIsCappedOldestFirst(): Unit = runBlocking {
        repeat(5) { index ->
            insert(
                "net-$index",
                TaskStatus.SCHEDULED,
                ErrorKind.NETWORK,
                scheduledAtMillis = 10_000L + index,
                sortOrder = index.toLong(),
            )
        }
        val released = database.downloadTasks()
            .releaseNetworkScheduled(now = 5_000, limit = 2)
        assertEquals(2, released)
        assertEquals(TaskStatus.QUEUED.name, status("net-0"))
        assertEquals(TaskStatus.QUEUED.name, status("net-1"))
        assertEquals(TaskStatus.SCHEDULED.name, status("net-2"))
    }

    @Test
    fun releaseNeverPullsInManualFarSchedule(): Unit = runBlocking {
        insert(
            "manual",
            TaskStatus.SCHEDULED,
            ErrorKind.NETWORK,
            scheduledAtMillis = 5_000 +
                NetworkResumePolicy.MAX_EARLY_RELEASE_HORIZON_MILLIS + 60_000,
        )
        insert(
            "parked",
            TaskStatus.SCHEDULED,
            ErrorKind.NETWORK,
            scheduledAtMillis = 5_000 + 60_000,
            sortOrder = 1,
        )
        val released = database.downloadTasks().releaseNetworkScheduled(
            now = 5_000,
            limit = 50,
            horizonMillis = 5_000 +
                NetworkResumePolicy.MAX_EARLY_RELEASE_HORIZON_MILLIS,
        )
        assertEquals(1, released)
        assertEquals(TaskStatus.SCHEDULED.name, status("manual"))
        assertEquals(TaskStatus.QUEUED.name, status("parked"))
    }

}
