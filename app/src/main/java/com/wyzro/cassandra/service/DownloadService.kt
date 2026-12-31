package com.wyzro.cassandra.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.engine.QueueOutcome
import com.wyzro.cassandra.core.model.ActiveNotificationState
import com.wyzro.cassandra.core.util.isProgrammingError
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
    private var lastState: ActiveNotificationState = ActiveNotificationState()

    private val gate = DownloadServiceGate()

    override fun onCreate() {
        super.onCreate()
        val container = (application as CassandraApplication).container
        container.downloadManager.setNotificationOwnerActive(true)
        container.notifications.setForegroundServiceActive(true)
        container.notifications.createChannels()
        startForegroundWith(ActiveNotificationState())
        notificationJob = scope.launch {
            container.database.downloadTasks().observeNotificationState()
                .collectLatest { state ->
                    val generation = container.notifications.activeGeneration()
                    lastState = state
                    if (state.activeCount > 0) {
                        container.notifications.showActive(state, generation)
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as CassandraApplication).container
        // Every startForegroundService call must be answered with
        // startForeground, including starts that arrive while the queue
        // owner from an earlier start is still running. The gate runs
        // promotion under the same lock as stopping, so a finisher can
        // never remove this start's foreground state.
        val shouldLaunch = gate.onStartCommand(startId) {
            // Reopen inside the gate lock so this cannot interleave
            // with a finisher closing the session as it stops.
            container.notifications.beginActive()
            startForegroundWith(lastState)
        }
        container.downloadManager.notifyQueueChanged()
        if (shouldLaunch) launchQueueOwner()
        return START_STICKY
    }

    private fun launchQueueOwner() {
        val container = (application as CassandraApplication).container
        scope.launch {
            var outcome: QueueOutcome? = null
            try {
                try {
                    val generationAtStart =
                        container.downloadManager.queueGeneration.value
                    outcome = container.downloadManager.processQueue()
                    // A wakeup that landed after the owner's final
                    // empty check gets one more pass instead of
                    // stranding queued work.
                    if (outcome == QueueOutcome.DRAINED &&
                        container.downloadManager.queueGeneration.value !=
                        generationAtStart
                    ) {
                        outcome = container.downloadManager.processQueue()
                    }
                    if (outcome == QueueOutcome.HALTED) {
                        // A halted owner stops with queued work
                        // behind it; the persistent wakeup restarts
                        // the queue without a manual trigger.
                        refreshWakeup()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (error.isProgrammingError()) throw error
                    // Queue ownership is released by processQueue.
                    // Leave a persistent wakeup so queued rows are
                    // retried by the scheduled worker instead of
                    // stranding until the next enqueue or resume.
                    outcome = null
                    refreshWakeup()
                }
            } finally {
                onQueueOwnerFinished(outcome)
            }
        }
    }

    /** Best-effort persistent wakeup; failure keeps the next trigger. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun refreshWakeup() {
        val container = (application as CassandraApplication).container
        try {
            container.downloadManager.refreshQueueWakeup()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The wakeup could not be registered; queued work still
            // restarts on the next enqueue, resume, or recovery.
        }
    }

    private fun onQueueOwnerFinished(outcome: QueueOutcome?) {
        val relaunch = gate.onOwnerFinished { stopId ->
            stopService(stopId)
        }
        if (relaunch) {
            launchQueueOwner()
        }
    }

    private fun stopService(stopId: Int) {
        val container = (application as CassandraApplication).container
        container.notifications.cancelActive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(stopId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val container = (application as CassandraApplication).container
        gate.onTimeout(startId)
        scope.launch {
            // Destroys engine processes, joins task jobs, and only then
            // marks still-running tasks interrupted. The queue owner exits
            // HALTED and stops the service with the latest startId.
            container.downloadManager.stopActiveTasksForTimeout()
            gate.stopIfOwnerIdle { stopId ->
                stopService(stopId)
            }
        }
    }

    override fun onDestroy() {
        val container = (application as CassandraApplication).container
        container.downloadManager.setNotificationOwnerActive(false)
        container.notifications.setForegroundServiceActive(false)
        notificationJob?.cancel()
        // Canceling the queue owner releases its ownership refcount; when
        // no other owner (scheduled worker) remains, the manager cancels
        // task jobs and destroys their engine processes.
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundWith(state: ActiveNotificationState) {
        val container = (application as CassandraApplication).container
        val notification = container.notifications.activeNotification(state)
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
