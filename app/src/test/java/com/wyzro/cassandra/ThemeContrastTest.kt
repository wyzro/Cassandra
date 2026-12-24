package com.wyzro.cassandra

import androidx.compose.ui.graphics.Color
import com.wyzro.cassandra.ui.theme.AccentChoices
import com.wyzro.cassandra.ui.theme.cassandraColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastTest {
    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val channel = value.toDouble()
            return if (channel <= 0.04045) {
                channel / 12.92
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(foreground: Color, background: Color): Double {
        val first = luminance(foreground)
        val second = luminance(background)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    @Test
    fun everyAccentKeepsReadableTextAndProgress() {
        AccentChoices.forEach { accent ->
            listOf(false, true).forEach { dark ->
                val scheme = cassandraColorScheme(Color(accent.argb), darkTheme = dark)
                val textPairs = listOf(
                    scheme.onPrimary to scheme.primary,
                    scheme.onPrimaryContainer to scheme.primaryContainer,
                    scheme.onSecondaryContainer to scheme.secondaryContainer,
                    scheme.onTertiaryContainer to scheme.tertiaryContainer,
                    scheme.onSurface to scheme.background,
                    scheme.onSurfaceVariant to scheme.surfaceContainerLow,
                    scheme.onErrorContainer to scheme.errorContainer,
                )
                textPairs.forEach { (foreground, background) ->
                    assertTrue(
                        "${accent.name} dark=$dark contrast ${contrast(foreground, background)}",
                        contrast(foreground, background) >= 4.5,
                    )
                }
                assertTrue(
                    "${accent.name} dark=$dark progress contrast",
                    contrast(scheme.primary, scheme.surfaceContainerHighest) >= 3.0,
                )
            }
        }
    }
}
