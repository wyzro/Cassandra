package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.UpdateInfo

/**
 * Persisted state for the Home update banner: when the last automatic
 * check ran, the update it found (so the banner shows between checks
 * without another request), and which version was dismissed until
 * when. Kept apart from user settings so it never enters backups.
 * The cached download is still fully verified before installing.
 */
data class UpdateBannerRecord(
    val lastCheckMillis: Long = 0,
    val channel: AppUpdateChannel? = null,
    val info: UpdateInfo? = null,
    val snoozedVersion: String = "",
    val snoozedUntilMillis: Long = 0,
)

interface UpdateBannerStore {
    fun load(): UpdateBannerRecord
    fun save(record: UpdateBannerRecord)
}

/** In-memory store for tests and previews. */
class InMemoryUpdateBannerStore(
    initial: UpdateBannerRecord = UpdateBannerRecord(),
) : UpdateBannerStore {
    private var record = initial

    override fun load(): UpdateBannerRecord = record

    override fun save(record: UpdateBannerRecord) {
        this.record = record
    }
}
