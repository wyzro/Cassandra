package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.domain.UpdateSeverity
import com.wyzro.cassandra.feature.home.UpdateBanner
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.UpdateBannerState
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The Home update banner renders its version copy and forwards the
 * Later and Update actions. State is supplied directly here; the
 * production banner only appears from a real release check.
 */
class UpdateBannerTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    // The banner can take a frame to settle into the window on slow
    // emulators; wait for the copy to be displayed instead of
    // asserting on the first layout pass.
    private fun assertDisplayed(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            try {
                composeTestRule.onNodeWithText(text).assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

    private fun showBanner(
        severity: UpdateSeverity,
        onLater: () -> Unit = {},
        onDownload: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            CassandraTheme {
                UpdateBanner(
                    banner = UpdateBannerState(
                        version = "1.7.0",
                        currentVersion = "1.6.0",
                        severity = severity,
                    ),
                    appUpdate = AppUpdateState(phase = "available"),
                    onLater = onLater,
                    onDownload = { _, _, _ -> onDownload() },
                    onInstallFailed = {},
                    canInstallPackages = { true },
                    openPackageInstaller = { true },
                    openInstallPermissionSettings = { true },
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    @Test
    fun normalBannerShowsVersionsAndActions() {
        var laterClicks = 0
        var downloadClicks = 0
        showBanner(
            UpdateSeverity.NORMAL,
            onLater = { laterClicks++ },
            onDownload = { downloadClicks++ },
        )
        assertDisplayed("Update available")
        assertDisplayed("Cassandra 1.7.0 is ready. You're on 1.6.0.")
        composeTestRule.onNodeWithText("Later").performClick()
        composeTestRule.onNodeWithText("Update").performClick()
        assertEquals(1, laterClicks)
        assertEquals(1, downloadClicks)
    }

    @Test
    fun veryOldBannerUsesStrongerCopy() {
        showBanner(UpdateSeverity.VERY_OLD)
        assertDisplayed("Time to update")
        assertDisplayed(
            "Cassandra 1.7.0 is out and 1.6.0 is well behind. " +
                "Update to get the latest fixes and improvements.",
        )
    }
}
