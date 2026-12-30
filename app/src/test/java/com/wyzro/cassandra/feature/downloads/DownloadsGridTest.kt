package com.wyzro.cassandra.feature.downloads

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.ui.AdaptiveLayout
import com.wyzro.cassandra.ui.WindowLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadsGridTest {
    private fun layout(window: WindowLayout) = AdaptiveLayout(
        width = 800.dp,
        height = 600.dp,
        window = window,
        pagePadding = 24.dp,
        contentMaxWidth = 640.dp,
        isLandscape = true,
    )

    // Mirrors GridCells.Adaptive with the grid's 12 dp spacing, as a
    // regression lock on the minimum size. With the 80 dp rail, two
    // medium columns start at about a 700 dp window width.
    private fun columns(gridWidth: Dp, minSize: Dp): Int =
        maxOf(1, ((gridWidth + 12.dp) / (minSize + 12.dp)).toInt())

    @Test
    fun mediumGridFitsTwoColumnsAtCappedContentWidth() {
        val minSize = downloadsGridMinSize(layout(WindowLayout.MEDIUM))
        assertEquals(280.dp, minSize)
        // Content caps at 640 dp with 24 dp page padding, so the
        // widest medium grid is 592 dp and must still get two
        // columns; two columns start once the grid reaches 572 dp.
        assertEquals(2, columns(592.dp, minSize))
        assertEquals(2, columns(572.dp, minSize))
        assertEquals(1, columns(571.dp, minSize))
    }

    @Test
    fun expandedGridKeepsWiderCards() {
        val minSize = downloadsGridMinSize(layout(WindowLayout.EXPANDED))
        assertEquals(320.dp, minSize)
        // 720 dp content cap with 32 dp page padding.
        assertEquals(2, columns(656.dp, minSize))
    }

    @Test
    fun compactGridStaysSingleColumn() {
        val minSize = downloadsGridMinSize(layout(WindowLayout.COMPACT))
        // Widest compact grid: 599 dp window, 20 dp page padding.
        assertEquals(1, columns(559.dp, minSize))
    }
}
