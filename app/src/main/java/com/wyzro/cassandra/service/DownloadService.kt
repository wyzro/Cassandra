package com.wyzro.cassandra.service

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.isProgrammingError
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.engine.QueueOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var notificationJob: Job? = null

    @Volatile
    private var lastTasks: List<com.wyzro.cassandra.core.model.TaskSummary> = emptyList()

    // Guarded by stateLock: a start command that arrives while the queue
    // owner is finishing must either relaunch the owner or be the startId
    // the service stops with, never be dropped.
    private val stateLock = Any()
    private var queueRunning = false
    private var restartRequested = false
    private var latestStartId = 0

    override fun onCreate() {
        super.onCreate()
        val container = (application as CassandraApplication).container
        container.downloadManager.setNotificationOwnerActive(true)
        container.notifications.createChannels()
        startForegroundWith(emptyList())
        notificationJob = scope.launch {
            container.database.downloadTasks().observeNotificationSummaries().collectLatest { tasks ->
                lastTasks = tasks
                if (tasks.any {
                        it.status in setOf(TaskStatus.QUEUED, TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.CANCELING)
                    }
                ) {
                    container.notifications.showActive(tasks)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as CassandraApplication).container
        // Every startForegroundService call must be answered with
        // startForeground, including starts that arrive while the queue
        // owner from an earlier start is still running.
        startForegroundWith(lastTasks)
        container.downloadManager.notifyQueueChanged()
        val shouldLaunch = synchronized(stateLock) {
            latestStartId = maxOf(latestStartId, startId)
            if (queueRunning) {
                restartRequested = true
                false
            } else {
                queueRunning = true
                true
            }
        }
        if (shouldLaunch) launchQueueOwner()
        return START_STICKY
    }

    private fun launchQueueOwner() {
        val container = (application as CassandraApplication).container
        scope.launch {
            var outcome: QueueOutcome? = null
            try {
                val generationAtStart = container.downloadManager.queueGeneration.value
                outcome = container.downloadManager.processQueue()
                // A wakeup that landed after the owner's final empty check
                // gets one more pass instead of stranding queued work.
                if (outcome == QueueOutcome.DRAINED &&
                    container.downloadManager.queueGeneration.value != generationAtStart
                ) {
                    outcome = container.downloadManager.processQueue()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                // Queue ownership is released by processQueue; stopping the
                // service below leaves queued rows for the next trigger
                // (enqueue, resume, scheduled worker, or recovery).
                outcome = null
            } finally {
                onQueueOwnerFinished(outcome)
            }
        }
    }

    private fun onQueueOwnerFinished(outcome: QueueOutcome?) {
        val container = (application as CassandraApplication).container
        val relaunch: Boolean
        val stopId: Int
        synchronized(stateLock) {
            // onTimeout clears restartRequested, so a set flag here means a
            // start arrived after any timeout and deserves a new owner pass
            // even when this pass halted.
            relaunch = restartRequested
            restartRequested = false
            stopId = latestStartId
            if (!relaunch) queueRunning = false
        }
        if (relaunch) {
            launchQueueOwner()
            return
        }
        container.notifications.cancelActive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // stopSelf(startId) is a no-op when a newer start arrived after
        // stopId was captured; that start launched its own queue owner
        // because queueRunning was already cleared above.
        stopSelf(stopId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val container = (application as CassandraApplication).container
        synchronized(stateLock) {
            latestStartId = maxOf(latestStartId, startId)
            // The system is ending this foreground period; a restart
            // requested before the timeout must not relaunch the owner.
            // Starts after the timeout set the flag again.
            restartRequested = false
        }
        scope.launch {
            // Destroys engine processes, joins task jobs, and only then
            // marks still-running tasks interrupted. The queue owner exits
            // HALTED and stops the service with the latest startId.
            container.downloadManager.stopActiveTasksForTimeout()
            val ownerRunning = synchronized(stateLock) { queueRunning }
            if (!ownerRunning) {
                container.notifications.cancelActive()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(synchronized(stateLock) { latestStartId })
            }
        }
    }

    override fun onDestroy() {
        val container = (application as CassandraApplication).container
        container.downloadManager.setNotificationOwnerActive(false)
        notificationJob?.cancel()
        // Canceling the queue owner releases its ownership refcount; when
        // no other owner (scheduled worker) remains, the manager cancels
        // task jobs and destroys their engine processes.
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundWith(tasks: List<com.wyzro.cassandra.core.model.TaskSummary>) {
        val container = (application as CassandraApplication).container
        val notification = container.notifications.activeNotification(tasks)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                com.wyzro.cassandra.notification.NotificationHelper.ACTIVE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(
                com.wyzro.cassandra.notification.NotificationHelper.ACTIVE_NOTIFICATION_ID,
                notification,
            )
        }
    }
}
