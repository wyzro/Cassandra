package com.wyzro.cassandra.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.engine.QueueOutcome
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.ErrorCategory
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.errorCategory
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.redactedMessage
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.notification.NotificationHelper
import java.util.concurrent.TimeUnit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class RecoveryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return try {
            container.downloadManager.recoverInterrupted()
            container.database.downloadTasks()
                .releaseDueScheduled(System.currentTimeMillis())
            container.downloadManager.refreshQueueWakeup()
            if (container.downloadManager.queuedCount() > 0) {
                container.downloadManager.startService()
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT -> Result.retry()
                else -> Result.failure()
            }
        }
    }
}

class ScheduledDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        container.database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
        try {
            val notification = container.notifications.activeNotification(emptyList())
            val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(
                    NotificationHelper.ACTIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                ForegroundInfo(
                    NotificationHelper.ACTIVE_NOTIFICATION_ID,
                    notification,
                )
            }
            setForeground(foregroundInfo)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Foreground promotion is best-effort; queue ownership below is
            // what protects the work, and its outcome decides the result.
        }
        // processQueue waits for queue ownership when the foreground
        // service owns it, so success here means the queue really drained.
        return when (container.downloadManager.processQueue()) {
            QueueOutcome.DRAINED -> Result.success()
            QueueOutcome.BLOCKED,
            QueueOutcome.HALTED,
            -> Result.retry()
        }
    }
}

/**
 * Checks due observed sources. Each source is claimed with a database
 * lease before probing, so a manual check overlapping the periodic run
 * cannot double-process a source; finishing writes only the check
 * columns, preserving user edits made during the probe. Every source
 * has its own timeout and cookie file, and errors are recorded redacted
 * with a category-based next-check interval.
 */
class ObservedSourcesWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        val now = System.currentTimeMillis()
        val runId = UUID.randomUUID().toString()
        val dueSources = container.database.observedSources().getDue(now)
        var enqueued = 0
        var sawProgrammingError = false
        for (source in dueSources) {
            val claimed = container.database.observedSources().claimDue(
                id = source.id,
                owner = runId,
                now = now,
                expiresAtMillis = now + CLAIM_LEASE_MILLIS,
            )
            if (claimed == 0) continue
            var cookieFile: java.io.File? = null
            var cookieProfileId: String? = null
            val probeProcessId = "observed-$runId-${source.id}"
            try {
                val options = try {
                    container.json.decodeFromString<DownloadOptions>(source.optionsJson)
                } catch (error: Exception) {
                    if (error.isProgrammingError()) throw error
                    throw IllegalArgumentException(
                        "Saved options for this source could not be read.",
                        error,
                    )
                }
                Arguments.validateOptions(options)?.let {
                    throw IllegalArgumentException(it)
                }
                cookieProfileId = container.cookieVault.resolveProfileId(
                    options.cookieProfileId,
                    source.url,
                )
                if (cookieProfileId != null) {
                    cookieFile = container.cookieVault.materialize(
                        cookieProfileId,
                        "observed-${source.id}-$runId",
                    )
                }
                val metadata = try {
                    withTimeout(SOURCE_TIMEOUT_MILLIS) {
                        container.engine.probe(
                            url = source.url,
                            flatPlaylist = true,
                            options = options,
                            cookieFile = cookieFile,
                            processId = probeProcessId,
                        )
                    }
                } catch (error: TimeoutCancellationException) {
                    container.engine.cancel(probeProcessId)
                    throw IllegalStateException(
                        "Checking this source timed out.",
                        error,
                    )
                }
                val entries = metadata.playlistEntries.ifEmpty {
                    listOf(
                        com.wyzro.cassandra.core.model.PlaylistEntry(
                            id = metadata.id,
                            url = metadata.webpageUrl.ifBlank { source.url },
                            title = metadata.title,
                            thumbnailUrl = metadata.thumbnailUrl,
                            durationSeconds = metadata.durationSeconds,
                            uploader = metadata.uploader,
                            index = 1,
                        ),
                    )
                }
                if (source.lastCheckedAtMillis == 0L) {
                    val incognito = container.settingsStore.current().incognito
                    entries.forEach { entry ->
                        if (!incognito && metadata.extractor.isNotBlank() &&
                            entry.id.isNotBlank()
                        ) {
                            container.database.downloadArchive().insert(
                                DownloadArchiveEntity(
                                    extractor = metadata.extractor,
                                    mediaId = entry.id,
                                    title = entry.title,
                                    downloadedAtMillis = now,
                                ),
                            )
                        }
                    }
                } else {
                    val specs = entries.map { entry ->
                        DownloadSpec(
                            url = entry.url,
                            title = entry.title,
                            thumbnailUrl = entry.thumbnailUrl,
                            extractor = metadata.extractor,
                            mediaId = entry.id,
                            uploader = entry.uploader,
                            durationSeconds = entry.durationSeconds,
                            playlistId = metadata.playlistId,
                            playlistTitle = metadata.playlistTitle,
                            playlistIndex = entry.index,
                            options = options.copy(downloadArchive = true),
                            destinationUri = source.destinationUri,
                        )
                    }
                    enqueued += container.downloadManager.enqueueNow(
                        specs = specs,
                        wifiOnly = source.wifiOnly,
                        chargingOnly = source.chargingOnly,
                    ).size
                }
                container.database.observedSources().finishClaim(
                    id = source.id,
                    owner = runId,
                    lastCheckedAtMillis = now,
                    nextCheckAtMillis = now +
                        source.intervalMinutes.coerceAtLeast(15) * 60_000,
                    lastError = "",
                )
            } catch (error: CancellationException) {
                withContext(NonCancellable) {
                    container.database.observedSources()
                        .releaseClaim(source.id, runId)
                }
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) sawProgrammingError = true
                val transient = error.errorCategory() == ErrorCategory.TRANSIENT ||
                    error is IllegalStateException
                val retryMinutes = if (transient) {
                    minOf(source.intervalMinutes.coerceAtLeast(15), 30)
                } else {
                    source.intervalMinutes.coerceAtLeast(15)
                }
                container.database.observedSources().finishClaim(
                    id = source.id,
                    owner = runId,
                    lastCheckedAtMillis = now,
                    nextCheckAtMillis = now + retryMinutes * 60_000,
                    lastError = error.redactedMessage(500),
                )
            } finally {
                if (cookieProfileId != null && cookieFile != null) {
                    container.cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
                } else {
                    cookieFile?.delete()
                }
            }
        }
        if (enqueued > 0) container.downloadManager.startService()
        return if (sawProgrammingError) Result.failure() else Result.success()
    }

    private companion object {
        const val CLAIM_LEASE_MILLIS = 10 * 60_000L
        const val SOURCE_TIMEOUT_MILLIS = 120_000L
    }
}

class EngineUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return try {
            cleanup(container)
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT -> Result.retry()
                else -> Result.failure()
            }
        }
    }

    private suspend fun cleanup(container: com.wyzro.cassandra.AppContainer) {
        val settings = container.settingsStore.current()
        return try {
            val version = container.engine.version()
            val staleBeforeCheck = YtDlpEngine.isStale(version)
            if (!settings.autoCheckEngineUpdates && !staleBeforeCheck) {
                return Result.success()
            }
            container.settingsStore.update {
                it.copy(
                    engineVersion = version,
                    engineLastCheckedMillis = System.currentTimeMillis(),
                )
            }
            val stale = YtDlpEngine.isStale(version)
            if (!settings.autoUpdateEngine && !stale) return Result.success()
            if (!settings.autoCheckEngineUpdates && !settings.autoUpdateEngine) {
                return Result.success()
            }
            if (container.downloadManager.runningCount() > 0) {
                // Do not silently drop the update: WorkManager retries with
                // backoff, and the download gate updates before the next task.
                return Result.retry()
            }
            val freshness = container.engine.ensureFresh(settings.updateChannel, force = settings.autoUpdateEngine)
            container.settingsStore.update {
                it.copy(
                    engineVersion = freshness.versionAfter,
                    engineLastCheckedMillis = System.currentTimeMillis(),
                    engineLastUpdatedMillis = if (
                        freshness.status ==
                        com.wyzro.cassandra.core.engine.EngineFreshnessStatus.UPDATED
                    ) {
                        System.currentTimeMillis()
                    } else {
                        it.engineLastUpdatedMillis
                    },
                )
            }
            if (freshness.status ==
                com.wyzro.cassandra.core.engine.EngineFreshnessStatus.FAILED
            ) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT -> Result.retry()
                else -> Result.failure()
            }
        }
    }
}

class CleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        val settings = container.settingsStore.current()
        val cutoff = System.currentTimeMillis() -
            settings.logRetentionDays.coerceIn(1, 365) * 24L * 60L * 60L * 1000L
        container.database.taskLogs().deleteOlderThan(cutoff)
        container.database.downloadTasks().clearFinishedIncognito()
        if (settings.keepHistory) {
            container.database.downloadTasks().trimHistory(
                settings.historyLimit.coerceIn(1, 10_000),
            )
        } else {
            container.database.downloadTasks().clearHistory()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            WorkScheduler.enqueueRecovery(context)
            WorkScheduler.schedulePeriodic(context)
        }
    }
}

object WorkScheduler {
    private const val RECOVERY_WORK = "cassandra_recovery"
    private const val SCHEDULED_WORK = "cassandra_queue_wakeup"
    private const val OBSERVED_WORK = "cassandra_observed_sources"
    private const val ENGINE_UPDATE_WORK = "cassandra_engine_updates"
    private const val CLEANUP_WORK = "cassandra_cleanup"

    fun schedulePeriodic(context: Context) {
        val workManager = WorkManager.getInstance(context)
        val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        workManager.enqueueUniquePeriodicWork(
            OBSERVED_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<ObservedSourcesWorker>(1, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            ENGINE_UPDATE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<EngineUpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            CLEANUP_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
                .build(),
        )
    }

    fun enqueueEngineCheck(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            ENGINE_UPDATE_WORK + "_once",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<EngineUpdateWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build(),
        )
    }

    fun enqueueRecovery(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            RECOVERY_WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RecoveryWorker>().build(),
        )
    }

    fun scheduleDownload(
        context: Context,
        scheduledAtMillis: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
    ) {
        val delayMillis = (scheduledAtMillis - System.currentTimeMillis()).coerceAtLeast(0)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(chargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setInputData(workDataOf("scheduled_at" to scheduledAtMillis))
            .build()
        // One unique wakeup for the whole queue: rescheduling replaces
        // the previous worker instead of leaving a stale one behind.
        WorkManager.getInstance(context).enqueueUniqueWork(
            SCHEDULED_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Cancels the persistent queue wakeup (no scheduled work remains). */
    fun cancelScheduledDownload(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(SCHEDULED_WORK)
    }

    fun checkObservedSourcesNow(context: Context) {
        // Unique with KEEP: repeated manual checks cannot overlap each
        // other; the database claim lease also guards against overlap
        // with the periodic run.
        WorkManager.getInstance(context).enqueueUniqueWork(
            OBSERVED_WORK + "_once",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ObservedSourcesWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build(),
        )
    }
}
