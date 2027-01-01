package com.wyzro.cassandra.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun hexDraftIsInvalidOnlyWhenTypingMoreCannotFixIt() {
        // Partial drafts still being typed are not errors.
        assertFalse(isHexColorDraftInvalid(""))
        assertFalse(isHexColorDraftInvalid("#"))
        assertFalse(isHexColorDraftInvalid("#67"))
        assertFalse(isHexColorDraftInvalid("6750a"))
        assertFalse(isHexColorDraftInvalid("#6750A4"))
        // Non-hex characters and overlong drafts can never parse.
        assertTrue(isHexColorDraftInvalid("#6750AG"))
        assertTrue(isHexColorDraftInvalid("xyz"))
        assertTrue(isHexColorDraftInvalid("#6750A41"))
    }
}
