package com.wyzro.cassandra

import android.app.Application
import androidx.work.Configuration
import com.wyzro.cassandra.stability.CrashHandler
import com.wyzro.cassandra.stability.StabilityFiles
import com.wyzro.cassandra.worker.WorkScheduler
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CassandraApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Startup maintenance; tests join it to avoid racing its wakeup refresh. */
    internal lateinit var startupJob: Job
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Record crashes before anything else can fail; the report is
        // surfaced in Health on the next launch.
        val stabilityFiles = StabilityFiles(File(filesDir, "stability"))
        CrashHandler.install(stabilityFiles, CrashHandler.appVersion(this))
        container = AppContainer(this, stabilityFiles)
        container.notifications.createChannels()
        WorkScheduler.schedulePeriodic(this)
        WorkScheduler.enqueueEngineCheck(this)
        startupJob = applicationScope.launch {
            // Each step is isolated: one transient failure must not
            // skip recovery, watchdog, and the queue wakeup below.
            // Plaintext cookie files from jobs killed with the process
            // must not linger behind slower maintenance below. The
            // sweep only removes unleased files from before this
            // process started, so it is safe before anything else.
            runCatching {
                container.cookieVault.sweepStaleMaterializedFiles()
            }
            runCatching { container.privacyMigration.run() }
            runCatching { container.downloadManager.recoverInterrupted() }
            // Settle or requeue work that cannot make progress, bounded
            // per run; queued and paused downloads are left alone.
            runCatching {
                container.stabilityRuntime.runWatchdog()
            }
            runCatching {
                container.database.downloadTasks()
                    .releaseDueScheduled(System.currentTimeMillis())
            }
            // A queue left behind by process death, or scheduled work
            // that just became due, needs a trigger now; recovery and
            // the watchdog only settle interrupted work.
            runCatching {
                container.downloadManager.refreshQueueWakeup()
                if (container.downloadManager.queuedCount() > 0) {
                    WorkScheduler.enqueueQueueWakeupNow(this@CassandraApplication)
                }
            }
            runCatching {
                container.downloadManager.backfillCompletedMetadata()
            }
        }
    }
}
