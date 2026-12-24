package com.wyzro.cassandra

import android.content.Context
import androidx.room.Room
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.ProbeParser
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.security.PrivacyMigration
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.notification.NotificationHelper
import kotlinx.serialization.json.Json

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val database: CassandraDatabase = Room.databaseBuilder(
        appContext,
        CassandraDatabase::class.java,
        "cassandra.db",
    ).build()

    val settingsStore = SettingsStore(appContext, json)
    val privacyMigration = PrivacyMigration(database, settingsStore, json)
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
    )
}
