package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.wyzro.cassandra.feature.options.SwitchOption
import com.wyzro.cassandra.feature.settings.EditorSwitch
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Rule
import org.junit.Test

/**
 * Switch rows must be a single screen-reader stop that carries the
 * label, the switch role, and the on/off state. The thumb itself
 * contributes no separate stop.
 */
class SwitchRowSemanticsTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun switchOptionRowCarriesLabelRoleAndState() {
        composeTestRule.setContent {
            CassandraTheme {
                var checked by remember { mutableStateOf(false) }
                SwitchOption(
                    title = "Embed thumbnail",
                    checked = checked,
                    onCheckedChange = { checked = it },
                )
            }
        }

        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        val row = composeTestRule.onNodeWithText("Embed thumbnail")
        row.assertIsOff()
        row.performClick()
        row.assertIsOn()
    }

    @Test
    fun editorSwitchRowCarriesLabelRoleAndState() {
        composeTestRule.setContent {
            CassandraTheme {
                var checked by remember { mutableStateOf(true) }
                Column {
                    EditorSwitch(
                        title = "Use proxy",
                        checked = checked,
                        onCheckedChange = { checked = it },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        val row = composeTestRule.onNodeWithText("Use proxy")
        row.assertIsOn()
        row.performClick()
        row.assertIsOff()
    }
}
