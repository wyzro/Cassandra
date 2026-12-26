package com.wyzro.cassandra

import android.app.Application
import androidx.work.Configuration
import com.wyzro.cassandra.worker.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CassandraApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifications.createChannels()
        WorkScheduler.schedulePeriodic(this)
        WorkScheduler.enqueueEngineCheck(this)
        applicationScope.launch {
            container.privacyMigration.run()
            container.downloadManager.recoverInterrupted()
            container.database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
            runCatching {
                container.downloadManager.backfillCompletedMetadata()
            }
            // Plaintext cookie files from jobs killed with the process
            // must not linger until the next boot/daily cleanup.
            runCatching {
                container.cookieVault.sweepStaleMaterializedFiles()
            }
        }
    }
}
