package com.wyzro.cassandra.feature.changelog

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.wyzro.cassandra.R

/**
 * One bundled release entry. Add a new entry at the top whenever the
 * version is bumped for a release, with a few short user-facing
 * highlights. Entries ship with the app, so What's New never needs
 * the network.
 */
data class ChangelogEntry(
    val versionName: String,
    @StringRes val highlights: List<Int>,
)

object Changelog {
    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            versionName = "1.11.6",
            highlights = listOf(
                R.string.changelog_1116_1,
                R.string.changelog_1116_2,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.5",
            highlights = listOf(
                R.string.changelog_1115_1,
                R.string.changelog_1115_2,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.4",
            highlights = listOf(
                R.string.changelog_1114_1,
                R.string.changelog_1114_2,
                R.string.changelog_1114_3,
                R.string.changelog_1114_4,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.3",
            highlights = listOf(
                R.string.changelog_1113_1,
                R.string.changelog_1113_2,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.2",
            highlights = listOf(
                R.string.changelog_1112_1,
                R.string.changelog_1112_2,
                R.string.changelog_1112_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.1",
            highlights = listOf(
                R.string.changelog_1111_1,
                R.string.changelog_1111_2,
            ),
        ),
        ChangelogEntry(
            versionName = "1.11.0",
            highlights = listOf(
                R.string.changelog_1110_1,
                R.string.changelog_1110_2,
                R.string.changelog_1110_3,
                R.string.changelog_1110_4,
            ),
        ),
        ChangelogEntry(
            versionName = "1.10.0",
            highlights = listOf(
                R.string.changelog_1100_1,
                R.string.changelog_1100_2,
                R.string.changelog_1100_3,
                R.string.changelog_1100_4,
            ),
        ),
        ChangelogEntry(
            versionName = "1.9.1",
            highlights = listOf(
                R.string.changelog_191_1,
                R.string.changelog_191_2,
                R.string.changelog_191_3,
                R.string.changelog_191_4,
            ),
        ),
        ChangelogEntry(
            versionName = "1.9.0",
            highlights = listOf(
                R.string.changelog_190_1,
                R.string.changelog_190_2,
                R.string.changelog_190_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.8.2",
            highlights = listOf(
                R.string.changelog_182_1,
                R.string.changelog_182_2,
                R.string.changelog_182_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.8.1",
            highlights = listOf(
                R.string.changelog_181_1,
                R.string.changelog_181_2,
                R.string.changelog_181_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.8.0",
            highlights = listOf(
                R.string.changelog_180_1,
                R.string.changelog_180_2,
                R.string.changelog_180_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.7.2",
            highlights = listOf(
                R.string.changelog_172_1,
                R.string.changelog_172_2,
                R.string.changelog_172_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.7.1",
            highlights = listOf(
                R.string.changelog_171_1,
                R.string.changelog_171_2,
                R.string.changelog_171_3,
            ),
        ),
        ChangelogEntry(
            versionName = "1.7.0",
            highlights = listOf(
                R.string.changelog_170_1,
                R.string.changelog_170_2,
                R.string.changelog_170_3,
            ),
        ),
    )

    /** Entry for [versionName], or null when none was bundled. */
    fun entryFor(versionName: String): ChangelogEntry? =
        entries.firstOrNull { it.versionName == versionName }

    fun releaseUrl(versionName: String): String =
        "https://github.com/wyzro/Cassandra/releases/tag/v$versionName"
}

/** Persisted What's New state, kept out of backups and settings. */
data class WhatsNewRecord(
    val lastSeenVersionCode: Int? = null,
    val pendingNoticeVersionCode: Int? = null,
)

enum class WhatsNewDecision { NONE, POPUP, NOTICE }

/**
 * Pure What's New rules. A fresh install records the current version
 * silently, an upgrade shows the popup once, and closing that popup
 * without confirming leaves a small Home notice instead. Downgrades
 * never prompt.
 */
object WhatsNewPolicy {
    fun evaluate(
        record: WhatsNewRecord,
        currentVersionCode: Int,
        upgradedInstall: Boolean = false,
    ): Pair<WhatsNewDecision, WhatsNewRecord> {
        val lastSeen = record.lastSeenVersionCode
        return when {
            // No record yet: a fresh install stays silent, but an
            // install that was updated in place is exactly the
            // audience for What's New.
            lastSeen == null && upgradedInstall ->
                WhatsNewDecision.POPUP to record
            lastSeen == null -> WhatsNewDecision.NONE to
                WhatsNewRecord(lastSeenVersionCode = currentVersionCode)
            currentVersionCode > lastSeen ->
                WhatsNewDecision.POPUP to record
            record.pendingNoticeVersionCode == currentVersionCode ->
                WhatsNewDecision.NOTICE to record
            else -> WhatsNewDecision.NONE to
                record.copy(pendingNoticeVersionCode = null)
        }
    }

    /** Popup closed with back or scrim: keep a quiet Home notice. */
    fun onPopupDismissed(currentVersionCode: Int): WhatsNewRecord =
        WhatsNewRecord(
            lastSeenVersionCode = currentVersionCode,
            pendingNoticeVersionCode = currentVersionCode,
        )

    /** Popup confirmed, or the notice dismissed: stay quiet. */
    fun onAcknowledged(currentVersionCode: Int): WhatsNewRecord =
        WhatsNewRecord(lastSeenVersionCode = currentVersionCode)

    /**
     * The notice never stacks under the update banner. It waits
     * until that banner is gone, then appears on its own.
     */
    fun noticeVisible(
        record: WhatsNewRecord,
        currentVersionCode: Int,
        updateBannerVisible: Boolean,
    ): Boolean =
        record.pendingNoticeVersionCode == currentVersionCode &&
            !updateBannerVisible
}

class WhatsNewStore(context: Context) {
    private val preferences = context.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun load(): WhatsNewRecord = WhatsNewRecord(
        lastSeenVersionCode = preferences
            .getInt(KEY_LAST_SEEN, NO_VERSION)
            .takeIf { it != NO_VERSION },
        pendingNoticeVersionCode = preferences
            .getInt(KEY_PENDING_NOTICE, NO_VERSION)
            .takeIf { it != NO_VERSION },
    )

    // Synchronous: an acknowledged popup must not repeat after an
    // immediate process death before an async flush lands.
    @SuppressLint("ApplySharedPref")
    fun save(record: WhatsNewRecord) {
        preferences.edit(commit = true) {
            putInt(
                KEY_LAST_SEEN,
                record.lastSeenVersionCode ?: NO_VERSION,
            )
            putInt(
                KEY_PENDING_NOTICE,
                record.pendingNoticeVersionCode ?: NO_VERSION,
            )
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "whats_new"
        const val KEY_LAST_SEEN = "last_seen_version_code"
        const val KEY_PENDING_NOTICE = "pending_notice_version_code"
        const val NO_VERSION = -1
    }
}
