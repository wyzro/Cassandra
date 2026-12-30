package com.wyzro.cassandra.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveLayoutTest {
    @Test
    fun topBarKeepsStockHeightWhenTextFits() {
        assertEquals(64.dp, pageTopBarHeight(28.dp))
        assertEquals(64.dp, pageTopBarHeight(44.dp))
    }

    @Test
    fun topBarGrowsWithMeasuredText() {
        // Title plus a wrapped subtitle at a large font scale: the
        // bar must hold both instead of clipping the second line.
        assertEquals(100.dp, pageTopBarHeight(92.dp))
        assertEquals(224.dp, pageTopBarHeight(216.dp))
    }
}
