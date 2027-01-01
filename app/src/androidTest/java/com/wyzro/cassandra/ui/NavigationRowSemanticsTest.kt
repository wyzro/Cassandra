package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.wyzro.cassandra.feature.downloads.DetailRow
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Rows that navigate somewhere must announce the button role, so a
 * screen reader says they can be activated instead of reading them as
 * plain text. Rows without an action carry no role.
 */
class NavigationRowSemanticsTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun detailRowWithActionCarriesButtonRole() {
        var clicks = 0
        composeTestRule.setContent {
            CassandraTheme {
                DetailRow(
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    title = "Source",
                    subtitle = "example.test",
                    onClick = { clicks += 1 },
                )
            }
        }

        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        composeTestRule.onNodeWithText("Source")
            .assertHasClickAction()
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun detailRowWithoutActionCarriesNoRole() {
        composeTestRule.setContent {
            CassandraTheme {
                DetailRow(
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    title = "Created",
                    subtitle = "1 Jan 2027",
                )
            }
        }

        composeTestRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Role),
            useUnmergedTree = true,
        ).assertCountEquals(0)
    }
}
