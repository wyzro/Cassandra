package com.wyzro.cassandra.core.update

import android.content.Context
import androidx.core.content.edit
import com.wyzro.cassandra.core.domain.UpdateBannerRecord
import com.wyzro.cassandra.core.domain.UpdateBannerStore
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.UpdateInfo

class SharedPreferencesUpdateBannerStore(context: Context) : UpdateBannerStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(): UpdateBannerRecord {
        val version = prefs.getString(KEY_VERSION, "").orEmpty()
        val info = if (version.isBlank()) {
            null
        } else {
            UpdateInfo(
                version = version,
                notes = prefs.getString(KEY_NOTES, "").orEmpty(),
                apkUrl = prefs.getString(KEY_APK_URL, "").orEmpty(),
                apkName = prefs.getString(KEY_APK_NAME, "").orEmpty(),
                checksumUrl = prefs.getString(KEY_CHECKSUM_URL, "")
                    ?.takeIf { it.isNotBlank() },
                expectedSha256 = prefs.getString(KEY_SHA256, "")
                    ?.takeIf { it.isNotBlank() },
                publishedAtMillis = prefs.getLong(KEY_PUBLISHED_AT, 0),
                installedPublishedAtMillis = prefs.getLong(
                    KEY_INSTALLED_PUBLISHED_AT,
                    0,
                ),
            )
        }
        return UpdateBannerRecord(
            lastCheckMillis = prefs.getLong(KEY_LAST_CHECK, 0),
            channel = prefs.getString(KEY_CHANNEL, "")
                ?.let { name ->
                    AppUpdateChannel.entries.firstOrNull { it.name == name }
                },
            info = info,
            snoozedVersion = prefs.getString(KEY_SNOOZED_VERSION, "")
                .orEmpty(),
            snoozedUntilMillis = prefs.getLong(KEY_SNOOZED_UNTIL, 0),
        )
    }

    override fun save(record: UpdateBannerRecord) {
        val info = record.info
        prefs.edit {
            putLong(KEY_LAST_CHECK, record.lastCheckMillis)
            putString(KEY_CHANNEL, record.channel?.name.orEmpty())
            putString(KEY_VERSION, info?.version.orEmpty())
            putString(KEY_NOTES, info?.notes.orEmpty())
            putString(KEY_APK_URL, info?.apkUrl.orEmpty())
            putString(KEY_APK_NAME, info?.apkName.orEmpty())
            putString(KEY_CHECKSUM_URL, info?.checksumUrl.orEmpty())
            putString(KEY_SHA256, info?.expectedSha256.orEmpty())
            putLong(KEY_PUBLISHED_AT, info?.publishedAtMillis ?: 0)
            putLong(
                KEY_INSTALLED_PUBLISHED_AT,
                info?.installedPublishedAtMillis ?: 0,
            )
            putString(KEY_SNOOZED_VERSION, record.snoozedVersion)
            putLong(KEY_SNOOZED_UNTIL, record.snoozedUntilMillis)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "update_banner"
        const val KEY_LAST_CHECK = "last_check_millis"
        const val KEY_CHANNEL = "channel"
        const val KEY_VERSION = "version"
        const val KEY_NOTES = "notes"
        const val KEY_APK_URL = "apk_url"
        const val KEY_APK_NAME = "apk_name"
        const val KEY_CHECKSUM_URL = "checksum_url"
        const val KEY_SHA256 = "sha256"
        const val KEY_PUBLISHED_AT = "published_at_millis"
        const val KEY_INSTALLED_PUBLISHED_AT = "installed_published_at_millis"
        const val KEY_SNOOZED_VERSION = "snoozed_version"
        const val KEY_SNOOZED_UNTIL = "snoozed_until_millis"
    }
}
