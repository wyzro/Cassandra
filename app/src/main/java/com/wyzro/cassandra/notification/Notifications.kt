package com.wyzro.cassandra.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.MainActivity
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.util.Formatting

object NotificationActions {
    const val ACTION_PAUSE = "com.wyzro.cassandra.action.PAUSE"
    const val ACTION_RESUME = "com.wyzro.cassandra.action.RESUME"
    const val ACTION_CANCEL = "com.wyzro.cassandra.action.CANCEL"
    const val EXTRA_TASK_ID = "task_id"
}

class NotificationHelper(private val context: Context) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val notificationManager = appContext.getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_ACTIVE,
                    "Active downloads",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Progress for downloads in progress"
                    setShowBadge(false)
                },
                NotificationChannel(
                    CHANNEL_COMPLETE,
                    "Completed downloads",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Downloads that finished successfully"
                },
                NotificationChannel(
                    CHANNEL_FAILURE,
                    "Failed downloads",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Downloads that need attention"
                },
            ),
        )
    }

    fun activeNotification(tasks: List<DownloadTaskEntity>): Notification {
        val active = tasks.filter { it.status in ACTIVE_STATUSES }
        val primary = active.firstOrNull()
        val title = when {
            active.isEmpty() -> "Cassandra"
            active.size == 1 -> primary?.title?.takeIf { it.isNotBlank() && primary.incognito.not() }
                ?: "Downloading media"
            else -> "Downloading ${active.size} items"
        }
        val text = primary?.let { task ->
            buildList {
                add(task.phase.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() })
                if (task.progressPercent > 0f) add(Formatting.percent(task.progressPercent))
                Formatting.speed(task.speedBytesPerSecond).takeIf { it.isNotBlank() }?.let(::add)
                Formatting.eta(task.etaSeconds).takeIf { it.isNotBlank() }?.let(::add)
            }.joinToString(" · ")
        } ?: "Preparing downloads"
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (primary != null) {
            val progress = primary.progressPercent.toInt().coerceIn(0, 100)
            builder.setProgress(100, progress, progress == 0)
            builder.addAction(0, "Pause", actionIntent(NotificationActions.ACTION_PAUSE, primary.id))
            builder.addAction(0, "Cancel", actionIntent(NotificationActions.ACTION_CANCEL, primary.id))
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun showActive(tasks: List<DownloadTaskEntity>) {
        if (!canPost()) return
        manager.notify(ACTIVE_NOTIFICATION_ID, activeNotification(tasks))
    }

    fun cancelActive() {
        manager.cancel(ACTIVE_NOTIFICATION_ID)
    }

    @SuppressLint("MissingPermission")
    fun showCompleted(task: DownloadTaskEntity) {
        if (!canPost()) return
        val builder = NotificationCompat.Builder(appContext, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Download complete")
            .setContentText(if (task.incognito) "Media saved" else task.title.ifBlank { task.outputName })
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(task.id))
        if (task.outputUri.isNotBlank()) {
            builder.addAction(0, "Open", openFileIntent(task))
        }
        manager.notify(task.id.hashCode(), builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showFailed(task: DownloadTaskEntity) {
        if (!canPost()) return
        val notification = NotificationCompat.Builder(appContext, CHANNEL_FAILURE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Download failed")
            .setContentText(task.errorMessage.ifBlank { task.title })
            .setStyle(NotificationCompat.BigTextStyle().bigText(task.errorMessage.ifBlank { task.title }))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(task.id))
            .addAction(0, "Retry", actionIntent(NotificationActions.ACTION_RESUME, task.id))
            .build()
        manager.notify(task.id.hashCode(), notification)
    }

    private fun canPost(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun openAppIntent(taskId: String? = null): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (taskId != null) putExtra(NotificationActions.EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getActivity(
            appContext,
            taskId?.hashCode() ?: 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openFileIntent(task: DownloadTaskEntity): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(task.outputUri), task.outputMimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            appContext,
            task.id.hashCode() + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(action: String, taskId: String): PendingIntent {
        val intent = Intent(appContext, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActions.EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            (action + taskId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_ACTIVE = "active_downloads"
        const val CHANNEL_COMPLETE = "completed_downloads"
        const val CHANNEL_FAILURE = "failed_downloads"
        const val ACTIVE_NOTIFICATION_ID = 1001
        private val ACTIVE_STATUSES = setOf("QUEUED", "RUNNING", "PROBING", "CANCELING")
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(NotificationActions.EXTRA_TASK_ID) ?: return
        val manager = (context.applicationContext as CassandraApplication).container.downloadManager
        when (intent.action) {
            NotificationActions.ACTION_PAUSE -> manager.pause(taskId)
            NotificationActions.ACTION_RESUME -> manager.resume(taskId)
            NotificationActions.ACTION_CANCEL -> manager.cancel(taskId)
        }
    }
}
