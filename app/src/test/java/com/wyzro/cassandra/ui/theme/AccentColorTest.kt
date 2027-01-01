package com.wyzro.cassandra.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccentColorTest {
    @Test
    fun hexColorParsesAndFormats() {
        assertEquals(0xFF6750A4L, parseHexColor("#6750A4"))
        assertEquals(0xFF6750A4L, parseHexColor("6750a4"))
        assertEquals("#6750A4", formatHexColor(0xFF6750A4L))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("not-a-color"))
    }
}
