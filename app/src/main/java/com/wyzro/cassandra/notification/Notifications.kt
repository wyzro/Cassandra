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
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.MainActivity
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.engine.DownloadNotifier
import com.wyzro.cassandra.core.model.ActiveNotificationState
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Formatting

enum class ActiveNotificationStyle {
    COMPAT,
    PROGRESS_STYLE,
    PROGRESS_STYLE_PROMOTED,
}

/**
 * Which builder the active notification uses. ProgressStyle exists
 * from API 36; requesting promoted ongoing needs API 36.1 (the
 * setRequestPromotedOngoing method) plus the user's promoted
 * notification setting, reported by canPostPromotedNotifications.
 */
object LiveNotificationDecision {
    fun decide(
        sdkInt: Int,
        minorSdkVersion: Int,
        canPostPromoted: Boolean,
        hasPrimaryTask: Boolean,
    ): ActiveNotificationStyle {
        if (sdkInt < 36 || !hasPrimaryTask) {
            return ActiveNotificationStyle.COMPAT
        }
        val promotedCapable = sdkInt > 36 || minorSdkVersion >= 1
        return if (promotedCapable && canPostPromoted) {
            ActiveNotificationStyle.PROGRESS_STYLE_PROMOTED
        } else {
            ActiveNotificationStyle.PROGRESS_STYLE
        }
    }
}

object NotificationActions {
    const val ACTION_PAUSE = "com.wyzro.cassandra.action.PAUSE"
    const val ACTION_RESUME = "com.wyzro.cassandra.action.RESUME"
    const val ACTION_CANCEL = "com.wyzro.cassandra.action.CANCEL"
    const val EXTRA_TASK_ID = "task_id"
}

/**
 * Serializes posting and canceling the active notification. Callers
 * capture the generation before reading state. Only closing raises
 * the minimum accepted generation, so a show captured before the
 * queue drained cannot land after the cancel (or after the next
 * owner reopened) and leave a stale ongoing notification behind,
 * while a show captured before a begin with no close in between is
 * still the newest state and posts.
 */
internal class ActiveNotificationSession {
    private val lock = Any()
    private var open = true
    private var generation = 0L
    private var minAcceptedGeneration = 0L
    private var foregroundServiceActive = false

    fun currentGeneration(): Long = synchronized(lock) { generation }

    fun begin(block: () -> Unit = {}) {
        synchronized(lock) {
            open = true
            generation += 1
            block()
        }
    }

    fun runIfCurrent(generation: Long?, block: () -> Unit) {
        synchronized(lock) {
            if (open &&
                (generation == null || generation >= minAcceptedGeneration)
            ) {
                block()
            }
        }
    }

    /**
     * The queue owner released the queue. While the foreground
     * service is alive the active notification is its foreground
     * notification, so it stays posted and updates keep flowing
     * until the service stops and cancels explicitly; a worker-only
     * owner has no such service and cancels here.
     */
    fun endActive(cancel: () -> Unit) {
        synchronized(lock) {
            if (!foregroundServiceActive) {
                closeLocked(cancel)
            }
        }
    }

    fun close(block: () -> Unit) {
        synchronized(lock) { closeLocked(block) }
    }

    private fun closeLocked(block: () -> Unit) {
        open = false
        generation += 1
        minAcceptedGeneration = generation
        block()
    }

    /**
     * Tracks the foreground service. Becoming active also reopens
     * the session, so a cancel from an owner release that landed
     * just before the service was created cannot block its updates.
     */
    fun setForegroundServiceActive(active: Boolean, onBegin: () -> Unit = {}) {
        synchronized(lock) {
            foregroundServiceActive = active
            if (active) {
                open = true
                generation += 1
                onBegin()
            }
        }
    }
}

class NotificationHelper(private val context: Context) : DownloadNotifier {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private val activeSession = ActiveNotificationSession()
    private var lastActiveKey: String = ""
    private var lastActiveShownAt: Long = 0L

    /** A new queue owner is starting; active updates may post again. */
    override fun beginActive() {
        activeSession.begin {
            lastActiveKey = ""
            lastActiveShownAt = 0L
        }
    }

    override fun endActive() {
        activeSession.endActive { cancelActiveLocked() }
    }

    fun setForegroundServiceActive(active: Boolean) {
        activeSession.setForegroundServiceActive(active) {
            lastActiveKey = ""
            lastActiveShownAt = 0L
        }
    }

    override fun activeGeneration(): Long = activeSession.currentGeneration()

    fun createChannels() {
        val notificationManager = appContext.getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_ACTIVE,
                    appContext.getString(R.string.notif_channel_active),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = appContext.getString(R.string.notif_channel_active_desc)
                    setShowBadge(false)
                },
                NotificationChannel(
                    CHANNEL_COMPLETE,
                    appContext.getString(R.string.notif_channel_complete),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = appContext.getString(R.string.notif_channel_complete_desc)
                },
                NotificationChannel(
                    CHANNEL_FAILURE,
                    appContext.getString(R.string.notif_channel_failure),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = appContext.getString(R.string.notif_channel_failure_desc)
                },
            ),
        )
    }

    fun activeNotification(state: ActiveNotificationState): Notification {
        val content = contentFor(state, labels())
        val style = LiveNotificationDecision.decide(
            sdkInt = Build.VERSION.SDK_INT,
            minorSdkVersion = minorSdkVersion(),
            canPostPromoted = canPostPromoted(),
            hasPrimaryTask = content.primaryTaskId != null,
        )
        if (style != ActiveNotificationStyle.COMPAT) {
            return liveNotification(content, style)
        }
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (content.primaryTaskId != null) {
            if (content.percent != null) {
                builder.setProgress(100, content.percent, false)
            } else {
                builder.setProgress(0, 0, true)
            }
            if (content.primaryPaused) {
                builder.addAction(
                    0,
                    appContext.getString(R.string.notif_action_resume),
                    actionIntent(NotificationActions.ACTION_RESUME, content.primaryTaskId),
                )
            } else if (!content.primaryCanceling) {
                builder.addAction(
                    0,
                    appContext.getString(R.string.notif_action_pause),
                    actionIntent(NotificationActions.ACTION_PAUSE, content.primaryTaskId),
                )
            }
            if (!content.primaryCanceling) {
                builder.addAction(
                    0,
                    appContext.getString(R.string.notif_action_cancel),
                    actionIntent(NotificationActions.ACTION_CANCEL, content.primaryTaskId),
                )
            }
        }
        return builder.build()
    }

    private fun minorSdkVersion(): Int =
        if (Build.VERSION.SDK_INT >= 36) {
            Build.getMinorSdkVersion(Build.VERSION.SDK_INT_FULL)
        } else {
            0
        }

    private fun canPostPromoted(): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val manager = appContext.getSystemService(NotificationManager::class.java)
        return runCatching { manager.canPostPromotedNotifications() }
            .getOrDefault(false)
    }

    /**
     * Android 16 live notification: ProgressStyle with one 100-length
     * segment so progress reads as percent, promoted ongoing when the
     * platform and the user's setting allow it. Actions match the
     * compat builder exactly.
     */
    @SuppressLint("NewApi")
    private fun liveNotification(
        content: ActiveContent,
        style: ActiveNotificationStyle,
    ): Notification {
        val progressStyle = Notification.ProgressStyle()
            .addProgressSegment(Notification.ProgressStyle.Segment(100))
            .setStyledByProgress(true)
        if (content.percent != null) {
            progressStyle.setProgress(content.percent.coerceIn(0, 100))
        } else {
            progressStyle.setProgressIndeterminate(true)
        }
        val builder = Notification.Builder(appContext, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(
                Notification.FOREGROUND_SERVICE_IMMEDIATE,
            )
            .setStyle(progressStyle)
        if (style == ActiveNotificationStyle.PROGRESS_STYLE_PROMOTED) {
            // Guarded by LiveNotificationDecision: API 37+, or 36.1+.
            builder.setRequestPromotedOngoing(true)
            content.percent?.let { percent ->
                builder.setShortCriticalText("$percent%")
            }
        }
        val taskId = content.primaryTaskId
        if (taskId != null) {
            if (content.primaryPaused) {
                builder.addAction(
                    platformAction(
                        appContext.getString(R.string.notif_action_resume),
                        NotificationActions.ACTION_RESUME,
                        taskId,
                    ),
                )
            } else if (!content.primaryCanceling) {
                builder.addAction(
                    platformAction(
                        appContext.getString(R.string.notif_action_pause),
                        NotificationActions.ACTION_PAUSE,
                        taskId,
                    ),
                )
            }
            if (!content.primaryCanceling) {
                builder.addAction(
                    platformAction(
                        appContext.getString(R.string.notif_action_cancel),
                        NotificationActions.ACTION_CANCEL,
                        taskId,
                    ),
                )
            }
        }
        return builder.build()
    }

    private fun platformAction(
        title: String,
        action: String,
        taskId: String,
    ): Notification.Action =
        Notification.Action.Builder(null, title, actionIntent(action, taskId))
            .build()

    @SuppressLint("MissingPermission")
    override fun showActive(state: ActiveNotificationState, generation: Long?) {
        if (!canPost()) return
        val content = contentFor(state, labels())
        val key = listOf(
            content.primaryTaskId,
            content.title,
            content.percent,
            content.primaryPaused,
            content.primaryCanceling,
        ).joinToString("|")
        activeSession.runIfCurrent(generation) {
            val now = System.currentTimeMillis()
            if (key == lastActiveKey &&
                now - lastActiveShownAt < ACTIVE_UPDATE_INTERVAL_MS
            ) {
                return@runIfCurrent
            }
            lastActiveKey = key
            lastActiveShownAt = now
            manager.notify(ACTIVE_NOTIFICATION_ID, activeNotification(state))
        }
    }

    fun cancelActive() {
        activeSession.close { cancelActiveLocked() }
    }

    // Runs under the session lock.
    private fun cancelActiveLocked() {
        lastActiveKey = ""
        lastActiveShownAt = 0L
        manager.cancel(ACTIVE_NOTIFICATION_ID)
    }

    @SuppressLint("MissingPermission")
    override fun showCompleted(task: DownloadTaskEntity) {
        if (!canPost()) return
        val builder = NotificationCompat.Builder(appContext, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(appContext.getString(R.string.notif_download_complete))
            .setContentText(completedText(task, labels()))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(task.id))
        if (task.outputUri.isNotBlank()) {
            builder.addAction(
                0,
                appContext.getString(R.string.notif_action_open),
                openFileIntent(task),
            )
        }
        manager.notify(task.id.hashCode(), builder.build())
    }

    @SuppressLint("MissingPermission")
    override fun showFailed(task: DownloadTaskEntity) {
        if (!canPost()) return
        val notification = NotificationCompat.Builder(appContext, CHANNEL_FAILURE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(appContext.getString(R.string.notif_download_failed))
            .setContentText(failureText(task, labels()))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(failureText(task, labels())),
            )
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(task.id))
            .addAction(
                0,
                appContext.getString(R.string.notif_action_retry),
                actionIntent(NotificationActions.ACTION_RESUME, task.id),
            )
            .build()
        manager.notify(task.id.hashCode(), notification)
    }

    private fun labels(): Labels = Labels(
        preparing = appContext.getString(R.string.notif_preparing),
        downloadingMedia = appContext.getString(R.string.notif_downloading_media),
        downloadingItems = { count ->
            appContext.resources.getQuantityString(
                R.plurals.notif_downloading_items,
                count,
                count,
            )
        },
        queued = { count ->
            appContext.resources.getQuantityString(
                R.plurals.notif_queued_count, count, count,
            )
        },
        paused = { count ->
            appContext.resources.getQuantityString(
                R.plurals.notif_paused_count, count, count,
            )
        },
        mediaSaved = appContext.getString(R.string.notif_media_saved),
        mediaNotSaved = appContext.getString(R.string.notif_media_not_saved),
        phase = { phase ->
            appContext.getString(
                com.wyzro.cassandra.ui.downloadPhaseLabelRes(phase),
            )
        },
    )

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
            setDataAndType(task.outputUri.toUri(), task.outputMimeType.ifBlank { "*/*" })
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

    data class ActiveContent(
        val title: String,
        val text: String,
        val percent: Int?,
        val primaryTaskId: String?,
        val primaryPaused: Boolean,
        val primaryCanceling: Boolean,
    )

    data class Labels(
        val preparing: String = "Preparing downloads",
        val downloadingMedia: String = "Downloading media",
        val downloadingItems: (Int) -> String = { count -> "Downloading $count items" },
        val queued: (Int) -> String = { count -> "$count queued" },
        val paused: (Int) -> String = { count -> "$count paused" },
        val mediaSaved: String = "Media saved",
        val mediaNotSaved: String = "Media could not be saved",
        val phase: (DownloadPhase) -> String = { phase ->
            phase.name.replace('_', ' ').lowercase()
                .replaceFirstChar { it.uppercase() }
        },
    )

    companion object {
        const val ACTIVE_UPDATE_INTERVAL_MS = 1000L

        fun completedText(task: DownloadTaskEntity, labels: Labels = Labels()): String {
            return if (task.incognito) {
                labels.mediaSaved
            } else {
                task.title.ifBlank { task.outputName }
            }
        }

        fun failureText(task: DownloadTaskEntity, labels: Labels = Labels()): String {
            return if (task.incognito) {
                labels.mediaNotSaved
            } else {
                task.errorMessage.ifBlank { task.title }
            }
        }

        fun contentFor(
            tasks: List<TaskSummary>,
            labels: Labels = Labels(),
        ): ActiveContent = contentFor(ActiveNotificationState.from(tasks), labels)

        fun contentFor(
            state: ActiveNotificationState,
            labels: Labels = Labels(),
        ): ActiveContent {
            val primaryId = state.primaryId
            if (primaryId == null) {
                return ActiveContent(
                    title = "Cassandra",
                    text = labels.preparing,
                    percent = null,
                    primaryTaskId = null,
                    primaryPaused = false,
                    primaryCanceling = false,
                )
            }
            val primaryStatus = TaskStatuses.parse(state.primaryStatus.orEmpty())
            val title = when {
                state.shownCount == 1 ->
                    state.primaryTitle?.takeIf {
                        it.isNotBlank() && state.primaryIncognito != true
                    } ?: labels.downloadingMedia
                else -> labels.downloadingItems(state.shownCount)
            }
            val percent = aggregatePercent(state)
            val text = buildList {
                if (state.shownCount == 1) {
                    add(labels.phase(TaskStatuses.parsePhase(state.primaryPhase.orEmpty())))
                }
                if (percent != null) add(Formatting.percent(percent.toFloat()))
                val primaryTotal = state.primaryTotalBytes ?: 0L
                if (state.shownCount == 1 && primaryTotal > 0) {
                    add(
                        "${Formatting.bytes(state.primaryDownloadedBytes ?: 0L)} / " +
                            Formatting.bytes(primaryTotal),
                    )
                }
                Formatting.speed(state.speedBytesPerSecond)
                    .takeIf { it.isNotBlank() }?.let(::add)
                Formatting.eta(state.etaSeconds)
                    .takeIf { it.isNotBlank() }?.let(::add)
                if (state.shownCount > 1) {
                    if (state.queuedCount > 0) add(labels.queued(state.queuedCount))
                    if (state.pausedCount > 0) add(labels.paused(state.pausedCount))
                }
            }.joinToString(" \u00b7 ")
            return ActiveContent(
                title = title,
                text = text.ifBlank { labels.preparing },
                percent = percent,
                primaryTaskId = primaryId,
                primaryPaused = primaryStatus == TaskStatus.PAUSED,
                primaryCanceling = primaryStatus == TaskStatus.CANCELING,
            )
        }

        private fun aggregatePercent(state: ActiveNotificationState): Int? {
            if (state.runningCount == 0) return null
            if (state.runningUnknownTotalCount == 0 && state.runningTotalBytes > 0) {
                return (state.runningDownloadedBytes * 100 / state.runningTotalBytes)
                    .toInt().coerceIn(0, 100)
            }
            if (state.runningCount == 1 && state.runningProgressPercent > 0f) {
                return state.runningProgressPercent.toInt().coerceIn(0, 100)
            }
            return null
        }

        const val CHANNEL_ACTIVE = "active_downloads"
        const val CHANNEL_COMPLETE = "completed_downloads"
        const val CHANNEL_FAILURE = "failed_downloads"
        const val ACTIVE_NOTIFICATION_ID = 1001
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
