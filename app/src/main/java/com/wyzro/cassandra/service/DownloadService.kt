package com.wyzro.cassandra.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.wyzro.cassandra.CassandraApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var queueJob: Job? = null
    private var notificationJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as CassandraApplication).container
        container.notifications.createChannels()
        startForegroundWith(emptyList())
        notificationJob = scope.launch {
            container.database.downloadTasks().observeAll().collectLatest { tasks ->
                val active = tasks.filter {
                    it.status in setOf("QUEUED", "RUNNING", "PROBING", "CANCELING")
                }
                if (active.isNotEmpty()) {
                    container.notifications.showActive(tasks)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as CassandraApplication).container
        if (queueJob?.isActive != true) {
            queueJob = scope.launch {
                try {
                    container.downloadManager.processQueue()
                } finally {
                    container.notifications.cancelActive()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val container = (application as CassandraApplication).container
        scope.launch {
            container.downloadManager.recoverInterrupted()
            container.notifications.cancelActive()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        notificationJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundWith(tasks: List<com.wyzro.cassandra.core.data.DownloadTaskEntity>) {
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
