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
import com.wyzro.cassandra.feature.home.ProbeSkeleton
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The analyzing state shows one human stage line, replaced in
 * place, with the same phrase as a polite live region for
 * TalkBack. Engine names, hosts, and counts never appear, and
 * cancel stays reachable.
 */
class ProbeActivityTickerTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun singleStageLineIsPoliteAndClean() {
        var canceled = false
        composeTestRule.setContent {
            CassandraTheme {
                ProbeLoadingState(
                    fallbackStage = "Resolving link",
                    activity = listOf(
                        ProbeActivity(ProbeActivityKind.FORMATS, "137"),
                    ),
                    skeleton = ProbeSkeleton.PREVIEW,
                    reduceMotion = true,
                    cancelLabel = "Cancel",
                    onCancel = { canceled = true },
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription("Checking formats")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ),
            )
        composeTestRule.onAllNodesWithText("Resolving link")
            .assertCountEquals(0)
        composeTestRule.onAllNodesWithText("137", substring = true)
            .assertCountEquals(0)

        composeTestRule.onNodeWithText("Cancel").performClick()
        assertTrue(canceled)
    }
}
