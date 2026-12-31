package com.wyzro.cassandra

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.wyzro.cassandra.core.data.AndroidBackupFileStore
import com.wyzro.cassandra.core.data.AndroidPlatformActions
import com.wyzro.cassandra.core.data.AndroidTemporaryFileCleaner
import com.wyzro.cassandra.core.data.AppUpdateGatewayAdapter
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.CookieRepositoryAdapter
import com.wyzro.cassandra.core.data.DownloadGatewayAdapter
import com.wyzro.cassandra.core.data.EngineGatewayAdapter
import com.wyzro.cassandra.core.data.ObservedSourceRepositoryAdapter
import com.wyzro.cassandra.core.data.SettingsRepositoryAdapter
import com.wyzro.cassandra.core.data.TaskRepositoryAdapter
import com.wyzro.cassandra.core.data.TemplateRepositoryAdapter
import com.wyzro.cassandra.core.data.cassandraDatabase
import com.wyzro.cassandra.core.domain.BackupManager
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.secretProtectionModule
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.security.PrivacyMigration
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.security.SharedPreferencesPrivacyMigrationFlagStore
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.notification.NotificationHelper
import com.wyzro.cassandra.service.DownloadService
import com.wyzro.cassandra.stability.StabilityFiles
import com.wyzro.cassandra.stability.StabilityRuntime
import com.wyzro.cassandra.worker.WorkScheduler
import java.io.File
import kotlinx.serialization.json.Json

/**
 * Composition root. Concrete storage, engine, notification, and service
 * types are wired here; feature code receives only the repository and
 * gateway seams in [CassandraViewModel.Dependencies].
 */
class AppContainer(
    context: Context,
    val stabilityFiles: StabilityFiles = StabilityFiles(
        File(context.applicationContext.filesDir, "stability"),
    ),
) {
    private val appContext = context.applicationContext

    val secretVault: SecretVault = SecretVault.keystore()

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        serializersModule = secretProtectionModule(secretVault)
    }

    val database: CassandraDatabase = cassandraDatabase(appContext)
    val settingsStore = SettingsStore(appContext, json)
    val privacyMigration = PrivacyMigration(
        database,
        settingsStore,
        json,
        secretVault,
        SharedPreferencesPrivacyMigrationFlagStore(appContext),
    )
    val cookieVault = CookieVault(appContext, database.cookieProfiles(), json)
    val storagePublisher = StoragePublisher(appContext)
    val engine = YtDlpEngine(appContext, ProbeParser(json))
    val notifications = NotificationHelper(appContext)
    val downloadManager = DownloadManager(
        context = appContext,
        database = database,
        settingsStore = settingsStore,
        cookieVault = cookieVault,
        storagePublisher = storagePublisher,
        engine = engine,
        notifications = notifications,
        json = json,
        serviceStarter = {
            val intent = Intent(appContext, DownloadService::class.java)
            // Background starts can be refused on Android 12+; fall
            // back to a persistent wakeup instead of stranding the
            // queue with no owner and no trigger.
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }.onFailure {
                WorkScheduler.enqueueQueueWakeupNow(appContext)
            }
        },
        wakeupScheduler = { scheduledAtMillis, unmeteredOnly, chargingOnly ->
            WorkScheduler.scheduleDownload(
                appContext,
                scheduledAtMillis,
                unmeteredOnly,
                chargingOnly,
            )
        },
        wakeupCanceler = { WorkScheduler.cancelScheduledDownload(appContext) },
    )

    val stabilityRuntime = StabilityRuntime(
        context = appContext,
        files = stabilityFiles,
        database = database,
        downloadManager = downloadManager,
        engine = engine,
    )

    private val backupManager = BackupManager(
        settings = SettingsRepositoryAdapter(settingsStore),
        templates = TemplateRepositoryAdapter(database, json, secretVault),
        observedSources = ObservedSourceRepositoryAdapter(database, json),
        json = json,
    )

    val viewModelDependencies = CassandraViewModel.Dependencies(
        settings = SettingsRepositoryAdapter(settingsStore),
        tasks = TaskRepositoryAdapter(appContext, database, storagePublisher, json),
        cookies = CookieRepositoryAdapter(cookieVault),
        templates = TemplateRepositoryAdapter(database, json, secretVault),
        observedSources = ObservedSourceRepositoryAdapter(database, json),
        engine = EngineGatewayAdapter(engine),
        downloads = DownloadGatewayAdapter(downloadManager),
        backupManager = backupManager,
        backupFiles = AndroidBackupFileStore(appContext),
        temporaryFiles = AndroidTemporaryFileCleaner(appContext) {
            cookieVault.clearUnleasedMaterializedFiles()
        },
        appUpdates = AppUpdateGatewayAdapter(appContext, backupManager),
        updateBannerStore = com.wyzro.cassandra.core.update
            .SharedPreferencesUpdateBannerStore(appContext),
        platform = AndroidPlatformActions(appContext),
        stability = stabilityFiles,
    )
}
