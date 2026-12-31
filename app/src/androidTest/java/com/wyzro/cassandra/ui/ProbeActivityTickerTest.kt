package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.wyzro.cassandra.feature.ProbeActivity
import com.wyzro.cassandra.feature.ProbeActivityKind
import com.wyzro.cassandra.feature.home.ProbeLoadingState
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The analyzing ticker shows real stages visually while TalkBack
 * gets one polite summary; individual lines are not separate
 * semantics stops, and cancel stays reachable.
 */
class ProbeActivityTickerTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun tickerLinesAreVisualOnlyAndSummaryIsPolite() {
        var canceled = false
        composeTestRule.setContent {
            CassandraTheme {
                ProbeLoadingState(
                    title = "Analyzing link",
                    detail = "youtube.com",
                    activity = listOf(
                        ProbeActivity(
                            ProbeActivityKind.ENGINE,
                            "2025.11.12",
                            "QuickJS",
                        ),
                        ProbeActivity(
                            ProbeActivityKind.RESOLVING,
                            "youtube",
                            "youtube.com",
                        ),
                        ProbeActivity(ProbeActivityKind.FORMATS, "1"),
                    ),
                    reduceMotion = true,
                    cancelLabel = "Cancel",
                    onCancel = { canceled = true },
                )
            }
        }

        // The summary merges title and latest stage into one polite
        // live region instead of announcing every ticker line.
        composeTestRule
            .onNodeWithContentDescription(
                "Analyzing link. Fetching 1 format",
            )
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ),
            )
        // Ticker lines are cleared from semantics.
        composeTestRule.onAllNodesWithText("yt-dlp 2025.11.12 · QuickJS")
            .assertCountEquals(0)
        composeTestRule.onAllNodesWithText("youtube extractor · youtube.com")
            .assertCountEquals(0)

        composeTestRule.onNodeWithText("Cancel").performClick()
        assertTrue(canceled)
    }
}
