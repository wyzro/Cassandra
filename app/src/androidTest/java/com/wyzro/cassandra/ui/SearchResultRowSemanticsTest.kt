package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.SearchState
import com.wyzro.cassandra.feature.home.searchResultsSection
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * A search result without a usable link stays visible as a disabled
 * button that announces why, instead of a live row that silently does
 * nothing. Results with a link stay enabled and clickable.
 */
class SearchResultRowSemanticsTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun resultWithoutLinkIsDisabledWithReason() {
        val analyzed = mutableListOf<String>()
        composeTestRule.setContent {
            CassandraTheme {
                LazyColumn {
                    searchResultsSection(
                        state = SearchState.Results(
                            source = SearchSource.SOUNDCLOUD,
                            query = "test",
                            entries = listOf(
                                PlaylistEntry(
                                    id = "1",
                                    url = "https://example.test/track",
                                    title = "Playable result",
                                    index = 0,
                                ),
                                PlaylistEntry(
                                    id = "",
                                    url = "",
                                    title = "Linkless result",
                                    index = 1,
                                ),
                            ),
                        ),
                        showThumbnails = false,
                        onSubmit = { _, _ -> },
                        onClearResults = {},
                        onAnalyze = { target, _ -> analyzed += target },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(
                SemanticsProperties.Role,
                Role.Button,
            ),
            useUnmergedTree = true,
        ).assertCountEquals(2)

        val unavailable = composeTestRule.activity.getString(
            R.string.search_result_no_link,
        )
        // The reason sits on the disabled button node itself, so a
        // screen reader announces it with the row, not separately.
        composeTestRule.onNode(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                unavailable,
            ),
            useUnmergedTree = true,
        ).assertIsNotEnabled()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.Role,
                    Role.Button,
                ),
            )

        composeTestRule.onNodeWithText("Linkless result")
            .assertIsNotEnabled()
        composeTestRule.onNodeWithText("Playable result")
            .assertIsEnabled()
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("https://example.test/track"), analyzed)
    }
}
