package com.wyzro.cassandra.feature.changelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {
    @Test
    fun freshInstallRecordsSilently() {
        val (decision, record) = WhatsNewPolicy.evaluate(
            WhatsNewRecord(),
            currentVersionCode = 29,
        )
        assertEquals(WhatsNewDecision.NONE, decision)
        assertEquals(29, record.lastSeenVersionCode)
        assertNull(record.pendingNoticeVersionCode)
    }

    @Test
    fun updatedInstallWithoutRecordShowsPopup() {
        val (decision, _) = WhatsNewPolicy.evaluate(
            WhatsNewRecord(),
            currentVersionCode = 29,
            upgradedInstall = true,
        )
        assertEquals(WhatsNewDecision.POPUP, decision)
    }

    @Test
    fun upgradeShowsPopupOnce() {
        val (decision, _) = WhatsNewPolicy.evaluate(
            WhatsNewRecord(lastSeenVersionCode = 28),
            currentVersionCode = 29,
        )
        assertEquals(WhatsNewDecision.POPUP, decision)

        val acknowledged = WhatsNewPolicy.onAcknowledged(29)
        val (again, _) = WhatsNewPolicy.evaluate(acknowledged, 29)
        assertEquals(WhatsNewDecision.NONE, again)
    }

    @Test
    fun sameVersionAndDowngradeNeverPrompt() {
        val same = WhatsNewPolicy.evaluate(
            WhatsNewRecord(lastSeenVersionCode = 29),
            currentVersionCode = 29,
        )
        assertEquals(WhatsNewDecision.NONE, same.first)

        val downgrade = WhatsNewPolicy.evaluate(
            WhatsNewRecord(
                lastSeenVersionCode = 29,
                pendingNoticeVersionCode = 29,
            ),
            currentVersionCode = 28,
        )
        assertEquals(WhatsNewDecision.NONE, downgrade.first)
        assertNull(downgrade.second.pendingNoticeVersionCode)
    }

    @Test
    fun dismissedPopupLeavesNoticeUntilAcknowledged() {
        val dismissed = WhatsNewPolicy.onPopupDismissed(29)
        val (decision, _) = WhatsNewPolicy.evaluate(dismissed, 29)
        assertEquals(WhatsNewDecision.NOTICE, decision)
        assertTrue(
            WhatsNewPolicy.noticeVisible(
                dismissed,
                currentVersionCode = 29,
                updateBannerVisible = false,
            ),
        )

        val acknowledged = WhatsNewPolicy.onAcknowledged(29)
        assertFalse(
            WhatsNewPolicy.noticeVisible(
                acknowledged,
                currentVersionCode = 29,
                updateBannerVisible = false,
            ),
        )
    }

    @Test
    fun noticeWaitsBehindUpdateBanner() {
        val dismissed = WhatsNewPolicy.onPopupDismissed(29)
        assertFalse(
            WhatsNewPolicy.noticeVisible(
                dismissed,
                currentVersionCode = 29,
                updateBannerVisible = true,
            ),
        )
        assertTrue(
            WhatsNewPolicy.noticeVisible(
                dismissed,
                currentVersionCode = 29,
                updateBannerVisible = false,
            ),
        )
    }

    @Test
    fun bundledEntriesCoverRecentReleases() {
        assertEquals(
            "1.11.4",
            Changelog.entries.first().versionName,
        )
        assertTrue(Changelog.entryFor("1.8.0") != null)
        assertNull(Changelog.entryFor("9.9.9"))
        assertEquals(
            "https://github.com/wyzro/Cassandra/releases/tag/v1.8.1",
            Changelog.releaseUrl("1.8.1"),
        )
    }
}
