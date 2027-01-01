package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.SubtitleTrack
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.feature.downloads.TaskRow
import com.wyzro.cassandra.feature.home.PreviewPlaylistSection
import com.wyzro.cassandra.feature.options.FormatChoiceRow
import com.wyzro.cassandra.feature.options.SubtitleLanguageList
import com.wyzro.cassandra.feature.settings.CustomThemeColorRow
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Selection rows must be a single screen-reader stop that carries the
 * label, the radio or checkbox role, and the checked state. The inner
 * control contributes no separate stop.
 */
class SelectionRowSemanticsTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun formatRowCarriesLabelRoleAndSelectedState() {
        composeTestRule.setContent {
            CassandraTheme {
                var selected by remember { mutableStateOf(false) }
                FormatChoiceRow(
                    title = "720p",
                    detail = "MP4",
                    technicalId = "136+140",
                    selected = selected,
                    onClick = { selected = true },
                )
            }
        }

        composeTestRule.onAllNodes(isSelectable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        val row = composeTestRule.onNodeWithText("720p")
        row.assertIsNotSelected()
        row.performClick()
        row.assertIsSelected()
    }

    @Test
    fun subtitleLanguageRowCarriesLabelRoleAndCheckedState() {
        composeTestRule.setContent {
            CassandraTheme {
                var options by remember {
                    mutableStateOf(
                        DownloadOptions(subtitleLanguages = ""),
                    )
                }
                Column {
                    SubtitleLanguageList(
                        tracks = listOf(
                            SubtitleTrack(language = "en", name = "English"),
                        ),
                        options = options,
                        onOptionsChange = { options = it },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        val row = composeTestRule.onNodeWithText("English")
        row.assertIsOff()
        row.performClick()
        row.assertIsOn()
    }

    @Test
    fun playlistEntryRowCarriesLabelRoleAndCheckedState() {
        val entry = PlaylistEntry(
            id = "video-1",
            url = "https://example.test/watch?v=1",
            title = "First video",
            durationSeconds = 65,
            uploader = "Example channel",
            index = 1,
        )
        composeTestRule.setContent {
            CassandraTheme {
                val selectedIds = remember { mutableStateListOf<String>() }
                Column {
                    PreviewPlaylistSection(
                        metadata = MediaMetadata(
                            id = "playlist-1",
                            playlistEntries = listOf(entry),
                        ),
                        selectedIds = selectedIds,
                        playlistSearch = "",
                        onPlaylistSearchChange = {},
                        visibleEntries = listOf(entry),
                        selectedIdSet = selectedIds.toSet(),
                        selectedEntries = listOf(entry)
                            .filter { it.id in selectedIds },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
            useUnmergedTree = true,
        ).assertCountEquals(1)

        val row = composeTestRule.onNodeWithText("First video")
        row.assertIsOff()
        row.performClick()
        row.assertIsOn()
        // The per-item edit action stays its own stop while selected:
        // a different node from the row, with its own click action.
        val edit = composeTestRule
            .onNodeWithContentDescription("Edit item options")
            .assertExists()
            .assertHasClickAction()
        assertTrue(
            edit.fetchSemanticsNode().id != row.fetchSemanticsNode().id,
        )
        row.performClick()
        row.assertIsOff()
    }

    @Test
    fun downloadCardLongPressEntersSelectionWithCheckedState() {
        composeTestRule.setContent {
            CassandraTheme {
                var selectionMode by remember { mutableStateOf(false) }
                var selected by remember { mutableStateOf(false) }
                TaskRow(
                    task = TaskSummary(
                        id = "task-1",
                        url = "https://example.test/watch?v=1",
                        title = "Sample download",
                        status = TaskStatus.PAUSED,
                        phase = DownloadPhase.QUEUED,
                        createdAtMillis = 1,
                        updatedAtMillis = 1,
                    ),
                    selectionMode = selectionMode,
                    selected = selected,
                    onSelectionChange = { _, checked -> selected = checked },
                    onOpen = {},
                    onLongPress = {
                        selectionMode = true
                        selected = true
                    },
                    layout = AdaptiveLayout(
                        width = 400.dp,
                        height = 800.dp,
                        window = WindowLayout.COMPACT,
                        pagePadding = 16.dp,
                        contentMaxWidth = 640.dp,
                        isLandscape = false,
                    ),
                    compact = false,
                    showThumbnail = false,
                    onPause = {},
                    onResume = {},
                    onRetry = {},
                )
            }
        }

        // Outside selection mode the card is not a checkbox.
        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(0)

        val card = composeTestRule.onNodeWithText("Sample download")
        card.performTouchInput { longClick() }

        composeTestRule.onAllNodes(isToggleable(), useUnmergedTree = true)
            .assertCountEquals(1)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
            useUnmergedTree = true,
        ).assertCountEquals(1)
        card.assertIsOn()
        // Long-press remains available on the same node.
        assertTrue(
            card.fetchSemanticsNode().config
                .contains(SemanticsActions.OnLongClick),
        )

        card.performClick()
        card.assertIsOff()
    }

    @Test
    fun themeSwatchCarriesLabelRoleSelectedStateAndTargetSize() {
        composeTestRule.setContent {
            CassandraTheme {
                var argb by remember { mutableStateOf(0xFF6750A4L) }
                // Wide enough that the lazy row composes all 12 swatches
                // on a phone-width target too.
                Column(modifier = Modifier.requiredWidth(700.dp)) {
                    CustomThemeColorRow(
                        label = "Primary",
                        argb = argb,
                        onSelect = { argb = it },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(isSelectable(), useUnmergedTree = true)
            .assertCountEquals(12)
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            useUnmergedTree = true,
        ).assertCountEquals(12)

        val first = composeTestRule
            .onNodeWithContentDescription("Primary #6750A4")
        first.assertIsSelected()
        val bounds = first.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= 48f * composeTestRule.density.density)
        assertTrue(bounds.height >= 48f * composeTestRule.density.density)

        val second = composeTestRule
            .onNodeWithContentDescription("Primary #0B57D0")
        second.assertIsNotSelected()
        second.performClick()
        second.assertIsSelected()
        first.assertIsNotSelected()
    }
}
