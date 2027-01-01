package com.wyzro.cassandra.ui.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.wyzro.cassandra.core.settings.AppearanceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomThemeTest {
    @Test
    fun hexParsingValidates() {
        assertEquals(0xFF6750A4, parseHexColor("#6750A4"))
        assertEquals(0xFF6750A4, parseHexColor("6750a4"))
        assertNull(parseHexColor("#6750A"))
        assertNull(parseHexColor("#GGGGGG"))
        assertNull(parseHexColor(""))
        assertEquals("#6750A4", formatHexColor(0xFF6750A4))
    }

    @Test
    fun clampsRadiusAndScales() {
        val clamped = AppearanceSettings(
            customRadiusDp = 99,
            customTitleScalePercent = 200,
            customBodyScalePercent = 10,
        ).clampedCustomTheme()
        assertEquals(32, clamped.customRadiusDp)
        assertEquals(130, clamped.customTitleScalePercent)
        assertEquals(85, clamped.customBodyScalePercent)
    }

    @Test
    fun storedColorsAreForcedOpaque() {
        val clamped = AppearanceSettings(
            customPrimaryArgb = 0x00112233,
            customSurfaceArgb = 0x80112233,
            customTextArgb = 0,
        ).clampedCustomTheme()
        assertEquals(0xFF112233, clamped.customPrimaryArgb)
        assertEquals(0xFF112233, clamped.customSurfaceArgb)
        assertEquals(0L, clamped.customTextArgb)
    }

    @Test
    fun customColorsOverrideOnlyChosenRoles() {
        val base = lightColorScheme()
        val themed = base.withCustomColors(
            AppearanceSettings(
                customThemeEnabled = true,
                customPrimaryArgb = 0xFF000000,
                customSurfaceArgb = 0xFFFFFFFF,
            ),
        )
        assertEquals(Color.Black, themed.primary)
        assertEquals(Color.White, themed.onPrimary)
        assertEquals(Color.White, themed.surface)
        assertEquals(Color.Black, themed.onSurface)
        assertEquals(base.secondary, themed.secondary)
        val disabled = base.withCustomColors(
            AppearanceSettings(customPrimaryArgb = 0xFF000000),
        )
        assertEquals(base.primary, disabled.primary)
    }

    @Test
    fun exportImportRoundTripsAndRejectsBadInput() {
        val original = AppearanceSettings(
            customThemeEnabled = true,
            customPrimaryArgb = 0xFF0B57D0,
            customSurfaceArgb = 0xFF101418,
            customTextArgb = 0xFFF2F0F7,
            customRadiusDp = 24,
            customTitleScalePercent = 110,
            customBodyScalePercent = 95,
        )
        val imported = AppearanceSettings()
            .importCustomTheme(original.exportCustomTheme())
        assertEquals(original, imported)
        assertNull(AppearanceSettings().importCustomTheme("not json"))
        assertNull(
            AppearanceSettings().importCustomTheme(
                """{"version":2,"primary":"#000000"}""",
            ),
        )
        assertNull(
            AppearanceSettings().importCustomTheme(
                """{"version":1,"primary":"red"}""",
            ),
        )
    }

    @Test
    fun importClampsOutOfRangeValues() {
        val imported = AppearanceSettings().importCustomTheme(
            """{"version":1,"radiusDp":99,"titleScalePercent":500}""",
        )
        assertEquals(32, imported?.customRadiusDp)
        assertEquals(130, imported?.customTitleScalePercent)
    }
}
