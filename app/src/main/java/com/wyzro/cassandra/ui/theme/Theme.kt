package com.wyzro.cassandra.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AccentChoice(val name: String, val argb: Long)

val AccentChoices = listOf(
    AccentChoice("Violet", 0xFF6750A4),
    AccentChoice("Indigo", 0xFF3F51B5),
    AccentChoice("Blue", 0xFF0B57D0),
    AccentChoice("Teal", 0xFF006A63),
    AccentChoice("Green", 0xFF146C2E),
    AccentChoice("Amber", 0xFF8A5A00),
    AccentChoice("Orange", 0xFF9A4600),
    AccentChoice("Rose", 0xFF9C4368),
    AccentChoice("Red", 0xFFB3261E),
    AccentChoice("Slate", 0xFF4A5A6A),
)

private data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

private fun Color.toHsl(): Hsl {
    val maxChannel = max(red, max(green, blue))
    val minChannel = min(red, min(green, blue))
    val lightness = (maxChannel + minChannel) / 2f
    if (maxChannel == minChannel) return Hsl(260f, 0.25f, lightness)
    val delta = maxChannel - minChannel
    val saturation = if (lightness > 0.5f) {
        delta / (2f - maxChannel - minChannel)
    } else {
        delta / (maxChannel + minChannel)
    }
    val hue = when (maxChannel) {
        red -> 60f * (((green - blue) / delta) % 6f)
        green -> 60f * (((blue - red) / delta) + 2f)
        else -> 60f * (((red - green) / delta) + 4f)
    }
    return Hsl((hue + 360f) % 360f, saturation.coerceIn(0f, 1f), lightness)
}

private fun hslColor(hue: Float, saturation: Float, tone: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val l = (tone / 100f).coerceIn(0f, 1f)
    val chroma = (1f - abs(2f * l - 1f)) * s
    val x = chroma * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - chroma / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(chroma, x, 0f)
        h < 120f -> Triple(x, chroma, 0f)
        h < 180f -> Triple(0f, chroma, x)
        h < 240f -> Triple(0f, x, chroma)
        h < 300f -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}

internal fun cassandraColorScheme(seed: Color, darkTheme: Boolean, highContrast: Boolean = false): ColorScheme {
    val base = seed.toHsl()
    val hue = base.hue
    val chroma = max(base.saturation, 0.42f)
    // HSL lightness is not perceptual: yellow, green, and cyan hues need a
    // lower lightness to keep white text and progress indicators readable.
    fun readableTone(colorHue: Float, tone: Float): Float {
        val normalized = ((colorHue % 360f) + 360f) % 360f
        return when {
            normalized in 25f..80f -> tone * 0.60f
            normalized in 80f..150f -> tone * 0.66f
            normalized in 150f..190f -> tone * 0.56f
            normalized in 190f..235f -> tone * 0.86f
            else -> tone
        }
    }
    fun primary(tone: Float) = hslColor(
        hue,
        chroma,
        if (tone in 25f..45f) readableTone(hue, tone) else tone,
    )
    fun secondary(tone: Float) = hslColor(
        hue,
        chroma * 0.38f,
        if (tone in 25f..45f) readableTone(hue, tone) else tone,
    )
    fun tertiary(tone: Float) = hslColor(
        hue + 60f,
        chroma * 0.55f,
        if (tone in 25f..45f) readableTone(hue + 60f, tone) else tone,
    )
    fun neutral(tone: Float) = hslColor(hue, if (highContrast) 0.02f else 0.10f, tone)
    fun neutralVariant(tone: Float) = hslColor(hue, if (highContrast) 0.04f else 0.20f, tone)
    fun error(tone: Float) = hslColor(4f, 0.72f, tone)

    return if (!darkTheme) {
        lightColorScheme(
            primary = primary(if (highContrast) 30f else 40f),
            onPrimary = neutral(100f),
            primaryContainer = primary(if (highContrast) 82f else 90f),
            onPrimaryContainer = primary(if (highContrast) 8f else 14f),
            inversePrimary = primary(80f),
            secondary = secondary(if (highContrast) 28f else 40f),
            onSecondary = neutral(100f),
            secondaryContainer = secondary(if (highContrast) 84f else 90f),
            onSecondaryContainer = secondary(12f),
            tertiary = tertiary(if (highContrast) 28f else 40f),
            onTertiary = neutral(100f),
            tertiaryContainer = tertiary(if (highContrast) 84f else 90f),
            onTertiaryContainer = tertiary(12f),
            background = neutral(98f),
            onBackground = neutral(if (highContrast) 4f else 10f),
            surface = neutral(98f),
            onSurface = neutral(if (highContrast) 4f else 10f),
            surfaceVariant = neutralVariant(90f),
            onSurfaceVariant = neutralVariant(if (highContrast) 16f else 30f),
            surfaceTint = primary(40f),
            inverseSurface = neutral(20f),
            inverseOnSurface = neutral(95f),
            error = error(if (highContrast) 32f else 40f),
            onError = neutral(100f),
            errorContainer = error(90f),
            onErrorContainer = error(12f),
            outline = neutralVariant(if (highContrast) 28f else 50f),
            outlineVariant = neutralVariant(if (highContrast) 62f else 80f),
            scrim = neutral(0f),
            surfaceBright = neutral(98f),
            surfaceDim = neutral(90f),
            surfaceContainerLowest = neutral(100f),
            surfaceContainerLow = neutral(96f),
            surfaceContainer = neutral(94f),
            surfaceContainerHigh = neutral(92f),
            surfaceContainerHighest = neutral(90f),
            primaryFixed = primary(90f),
            primaryFixedDim = primary(80f),
            onPrimaryFixed = primary(10f),
            onPrimaryFixedVariant = primary(30f),
            secondaryFixed = secondary(90f),
            secondaryFixedDim = secondary(80f),
            onSecondaryFixed = secondary(10f),
            onSecondaryFixedVariant = secondary(30f),
            tertiaryFixed = tertiary(90f),
            tertiaryFixedDim = tertiary(80f),
            onTertiaryFixed = tertiary(10f),
            onTertiaryFixedVariant = tertiary(30f),
        )
    } else {
        darkColorScheme(
            primary = primary(if (highContrast) 88f else 80f),
            onPrimary = primary(if (highContrast) 12f else 20f),
            primaryContainer = primary(if (highContrast) 36f else 30f),
            onPrimaryContainer = primary(96f),
            inversePrimary = primary(40f),
            secondary = secondary(if (highContrast) 88f else 80f),
            onSecondary = secondary(18f),
            secondaryContainer = secondary(if (highContrast) 36f else 30f),
            onSecondaryContainer = secondary(96f),
            tertiary = tertiary(if (highContrast) 88f else 80f),
            onTertiary = tertiary(18f),
            tertiaryContainer = tertiary(if (highContrast) 36f else 30f),
            onTertiaryContainer = tertiary(96f),
            background = neutral(if (highContrast) 0f else 7f),
            onBackground = neutral(if (highContrast) 100f else 90f),
            surface = neutral(if (highContrast) 0f else 7f),
            onSurface = neutral(if (highContrast) 100f else 90f),
            surfaceVariant = neutralVariant(30f),
            onSurfaceVariant = neutralVariant(if (highContrast) 92f else 80f),
            surfaceTint = primary(80f),
            inverseSurface = neutral(90f),
            inverseOnSurface = neutral(20f),
            error = error(80f),
            onError = error(20f),
            errorContainer = error(30f),
            onErrorContainer = error(90f),
            outline = neutralVariant(if (highContrast) 84f else 60f),
            outlineVariant = neutralVariant(if (highContrast) 46f else 30f),
            scrim = neutral(0f),
            surfaceBright = neutral(24f),
            surfaceDim = neutral(7f),
            surfaceContainerLowest = neutral(4f),
            surfaceContainerLow = neutral(11f),
            surfaceContainer = neutral(13f),
            surfaceContainerHigh = neutral(18f),
            surfaceContainerHighest = neutral(23f),
            primaryFixed = primary(90f),
            primaryFixedDim = primary(80f),
            onPrimaryFixed = primary(10f),
            onPrimaryFixedVariant = primary(30f),
            secondaryFixed = secondary(90f),
            secondaryFixedDim = secondary(80f),
            onSecondaryFixed = secondary(10f),
            onSecondaryFixedVariant = secondary(30f),
            tertiaryFixed = tertiary(90f),
            tertiaryFixedDim = tertiary(80f),
            onTertiaryFixed = tertiary(10f),
            onTertiaryFixedVariant = tertiary(30f),
        )
    }
}

private fun ColorScheme.withAmoledSurfaces(seed: Color): ColorScheme {
    val hue = seed.toHsl().hue
    fun neutral(tone: Float) = hslColor(hue, 0.10f, tone)
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceBright = neutral(18f),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = neutral(6f),
        surfaceContainer = neutral(9f),
        surfaceContainerHigh = neutral(13f),
        surfaceContainerHighest = neutral(18f),
        surfaceVariant = neutral(16f),
    )
}

private val CassandraTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
)

private val CassandraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun CassandraTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val context = LocalContext.current
    val dynamicSeed = if (
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        // Derive one coherent scheme from the wallpaper primary instead of mixing
        // unrelated secondary/tertiary families across components.
        if (darkTheme) dynamicDarkColorScheme(context).primary
        else dynamicLightColorScheme(context).primary
    } else {
        null
    }
    val seed = dynamicSeed ?: Color(settings.seedColorArgb)
    val baseScheme = cassandraColorScheme(seed, darkTheme, settings.highContrast)
    val colorScheme = if (settings.themeMode == ThemeMode.AMOLED && !settings.highContrast) {
        baseScheme.withAmoledSurfaces(seed)
    } else {
        baseScheme
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CassandraTypography,
        shapes = CassandraShapes,
        content = content,
    )
}
