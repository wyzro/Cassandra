package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.NavigationRailLabel
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.feature.downloads.TaskRow
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Large-font and screen-reader behavior for shared page chrome and
 * form fields. These run on the emulator; TalkBack traversal and
 * OEM font scaling on a physical device still need confirmation.
 */
class AdaptiveAccessibilityTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Composable
    private fun LargeFont(content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(
                density = density.density,
                fontScale = 2f,
            ),
            content = content,
        )
    }

    @Test
    fun topBarSubtitleIsNotClippedAtLargeFontScale() {
        composeTestRule.setContent {
            CassandraTheme {
                LargeFont {
                    Box(
                        modifier = Modifier.width(320.dp)
                            .testTag("pageTopBar"),
                    ) {
                        PageTopBar(
                            title = "Advanced options",
                            subtitle = "Defaults for every download",
                            navigationIcon = {
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back",
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
        val title = composeTestRule.onNodeWithText("Advanced options")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val subtitle = composeTestRule
            .onNodeWithText("Defaults for every download")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val bar = composeTestRule.onNodeWithTag("pageTopBar")
            .fetchSemanticsNode().boundsInRoot
        val stockHeightPx = with(composeTestRule.density) { 64.dp.toPx() }
        val singleLinePx = with(composeTestRule.density) { 32.dp.toPx() }
        assertTrue(bar.height > stockHeightPx)
        // The subtitle wrapped past one line and is fully inside.
        assertTrue(subtitle.height > singleLinePx)
        assertTrue(title.bottom <= subtitle.top + 1f)
        assertTrue(subtitle.bottom <= bar.bottom + 1f)
    }

    @Test
    fun topBarTitleWrapsBesideManyActionsAtLargeFontScale() {
        composeTestRule.setContent {
            CassandraTheme {
                LargeFont {
                    Box(
                        modifier = Modifier.width(360.dp)
                            .testTag("pageTopBar"),
                    ) {
                        PageTopBar(
                            title = "Downloads",
                            navigationIcon = {
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back",
                                    )
                                }
                            },
                            actions = {
                                repeat(4) {
                                    IconButton(onClick = {}) {
                                        Icon(
                                            Icons.Filled.Search,
                                            contentDescription = null,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        val title = composeTestRule.onNodeWithText("Downloads")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val bar = composeTestRule.onNodeWithTag("pageTopBar")
            .fetchSemanticsNode().boundsInRoot
        val stockHeightPx = with(composeTestRule.density) { 64.dp.toPx() }
        assertTrue(bar.height > stockHeightPx)
        assertTrue(title.bottom <= bar.bottom + 1f)
        assertTrue(title.top >= bar.top - 1f)
    }

    @Test
    fun railLabelWrapsInsideRailAtLargeFontScale() {
        composeTestRule.setContent {
            CassandraTheme {
                LargeFont {
                    NavigationRail {
                        NavigationRailItem(
                            selected = true,
                            onClick = {},
                            icon = {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = null,
                                )
                            },
                            label = { NavigationRailLabel("Preferences") },
                            alwaysShowLabel = true,
                        )
                    }
                }
            }
        }
        val label = composeTestRule.onNodeWithText("Preferences")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val railWidthPx = with(composeTestRule.density) { 80.dp.toPx() }
        val singleLinePx = with(composeTestRule.density) { 32.dp.toPx() }
        assertTrue(label.width <= railWidthPx + 1f)
        assertTrue(label.height > singleLinePx)
    }

    @Test
    fun dropdownLabelIsNotADuplicateStopButStillOpens() {
        composeTestRule.setContent {
            CassandraTheme {
                var value by remember { mutableStateOf("Stable") }
                Column(modifier = Modifier.padding(16.dp)) {
                    DropdownField(
                        label = "Update channel",
                        value = value,
                        options = listOf("Stable", "Beta"),
                        optionLabel = { it },
                        onValueChange = { value = it },
                    )
                }
            }
        }
        // The field carries the label; the visible label above it is
        // not a second screen-reader stop.
        val field = composeTestRule
            .onNodeWithContentDescription("Update channel")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        composeTestRule.onNodeWithText("Update channel").assertDoesNotExist()
        // Tapping where the visible label sits still opens the menu.
        val labelTap = with(composeTestRule.density) {
            Offset(field.left + 8.dp.toPx(), field.top - 26.dp.toPx())
        }
        composeTestRule.onRoot().performTouchInput { click(labelTap) }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Beta")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Beta").assertIsDisplayed()
        // The menu announces which option is current, not only the
        // visual check icon. The field also shows "Stable", so match
        // the selected menu item by its state.
        composeTestRule.onAllNodes(
            SemanticsMatcher.expectValue(
                SemanticsProperties.Selected,
                true,
            ),
        ).assertCountEquals(1)
        composeTestRule.onNodeWithText("Beta").assertIsNotSelected()
    }

    @Test
    fun sliderAnnouncesTitleAndValueAndSectionTitleIsHeading() {
        composeTestRule.setContent {
            CassandraTheme {
                Column(modifier = Modifier.padding(16.dp)) {
                    SectionTitle("Queue", subtitle = "Runs in order")
                    SettingSlider(
                        icon = Icons.Filled.Search,
                        title = "Concurrent downloads",
                        valueLabel = "3",
                        value = 3f,
                        onValueChange = {},
                        valueRange = 1f..5f,
                        steps = 3,
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Queue").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.Heading,
                true,
            ),
        )
        composeTestRule.onNodeWithContentDescription(
            "Concurrent downloads",
        ).assert(hasStateDescription("3"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
    }

    @Test
    fun incognitoCardDoesNotAnnounceRealTitle() {
        composeTestRule.setContent {
            CassandraTheme {
                TaskRow(
                    task = TaskSummary(
                        id = "incognito-1",
                        url = "https://example.test/watch?v=1",
                        title = "Private title",
                        status = TaskStatus.PAUSED,
                        phase = DownloadPhase.QUEUED,
                        incognito = true,
                        createdAtMillis = 1,
                        updatedAtMillis = 1,
                    ),
                    selectionMode = false,
                    selected = false,
                    onSelectionChange = { _, _ -> },
                    onOpen = {},
                    onLongPress = {},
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
        composeTestRule.onNodeWithText("Untitled media").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Private title", substring = true)
            .assertCountEquals(0)
        composeTestRule
            .onAllNodesWithContentDescription("Private title", substring = true)
            .assertCountEquals(0)
        composeTestRule.onNodeWithContentDescription("Resume download")
            .assertIsDisplayed()
    }
}
