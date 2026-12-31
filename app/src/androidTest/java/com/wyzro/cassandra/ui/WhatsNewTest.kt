package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.feature.changelog.WhatsNewDialog
import com.wyzro.cassandra.feature.changelog.WhatsNewNotice
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WhatsNewTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun popupShowsHighlightsAndActions() {
        var gotIt = 0
        var full = 0
        composeTestRule.setContent {
            CassandraTheme {
                WhatsNewDialog(
                    versionName = "1.8.0",
                    onGotIt = { gotIt++ },
                    onDismiss = {},
                    onViewFullChangelog = { full++ },
                )
            }
        }
        composeTestRule.onNodeWithText("What's new in 1.8.0")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "After an update, a short What's new popup " +
                "shows the highlights once.",
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText("Full changelog").performClick()
        composeTestRule.onNodeWithText("Got it").performClick()
        assertEquals(1, full)
        assertEquals(1, gotIt)
    }

    @Test
    fun noticeShowsViewAndDismiss() {
        var viewed = 0
        var dismissed = 0
        composeTestRule.setContent {
            CassandraTheme {
                WhatsNewNotice(
                    versionName = "1.8.0",
                    onView = { viewed++ },
                    onDismiss = { dismissed++ },
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        composeTestRule.onNodeWithText("What's new in 1.8.0")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Dismiss").performClick()
        composeTestRule.onNodeWithText("View").performClick()
        assertEquals(1, dismissed)
        assertEquals(1, viewed)
    }
}
