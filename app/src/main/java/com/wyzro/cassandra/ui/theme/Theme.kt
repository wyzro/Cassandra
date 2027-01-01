package com.wyzro.cassandra.ui.theme

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppearanceSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A curated theme: three seed colors that become the primary,
 * secondary, and tertiary families. Surfaces stay near-neutral
 * Material light and dark tones with only a subtle primary-hue tint. The primary seed doubles as the stored preference, so
 * themes chosen before presets existed resolve to the matching preset
 * without a settings migration.
 */
data class ThemePreset(
    val nameRes: Int,
    val primaryArgb: Long,
    val secondaryArgb: Long,
    val tertiaryArgb: Long,
)

val ThemePresets = listOf(
    ThemePreset(R.string.accent_violet, 0xFF6750A4, 0xFF9C4368, 0xFF0B57D0),
    ThemePreset(R.string.accent_indigo, 0xFF3F51B5, 0xFF5E35B1, 0xFF00ACC1),
    ThemePreset(R.string.accent_blue, 0xFF0B57D0, 0xFF039BE5, 0xFFFB8C00),
    ThemePreset(R.string.accent_teal, 0xFF006A63, 0xFFC9A227, 0xFF7CB342),
    ThemePreset(R.string.accent_lime, 0xFF4A6B00, 0xFF37474F, 0xFF9E9D24),
    ThemePreset(R.string.accent_rose, 0xFF9C4368, 0xFF26A69A, 0xFF6D4C41),
    ThemePreset(R.string.accent_coffee, 0xFF6D4C41, 0xFF7D8C5C, 0xFFC68642),
)

/** The preset a stored seed belongs to; unknown seeds take the nearest hue. */
internal fun resolveThemePreset(seedArgb: Long): ThemePreset {
    ThemePresets.firstOrNull { it.primaryArgb == seedArgb }?.let { return it }
    // Seeds from retired palettes land on their closest curated theme.
    val retired = mapOf(
        0xFF006B7AL to R.string.accent_teal,
        0xFF146C2EL to R.string.accent_teal,
        0xFF8A5A00L to R.string.accent_coffee,
        0xFF9A4600L to R.string.accent_rose,
        0xFFB3261EL to R.string.accent_rose,
        0xFF4A5A6AL to R.string.accent_indigo,
    )
    retired[seedArgb]?.let { nameRes ->
        ThemePresets.firstOrNull { it.nameRes == nameRes }?.let { return it }
    }
    val seedHue = Color(seedArgb).toHsl().hue
    return ThemePresets.minBy { preset ->
        val delta = abs(Color(preset.primaryArgb).toHsl().hue - seedHue)
        min(delta, 360f - delta)
    }
}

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

internal fun cassandraColorScheme(seed: Color, darkTheme: Boolean, highContrast: Boolean = false): ColorScheme =
    cassandraColorScheme(resolveThemePreset(seed.toArgb().toLong() and 0xFFFFFFFFL), darkTheme, highContrast)

/** Scheme from an arbitrary seed (wallpaper high contrast), never snapped to a preset. */
internal fun cassandraSeedColorScheme(seed: Color, darkTheme: Boolean, highContrast: Boolean): ColorScheme {
    val hsl = seed.toHsl()
    fun argb(hue: Float, saturation: Float, tone: Float): Long =
        hslColor(hue, saturation, tone).toArgb().toLong() and 0xFFFFFFFFL
    return cassandraColorScheme(
        ThemePreset(
            nameRes = 0,
            primaryArgb = seed.toArgb().toLong() and 0xFFFFFFFFL,
            secondaryArgb = argb(hsl.hue + 40f, hsl.saturation * 0.6f, 40f),
            tertiaryArgb = argb(hsl.hue + 80f, hsl.saturation * 0.7f, 40f),
        ),
        darkTheme,
        highContrast,
    )
}

internal fun cassandraColorScheme(preset: ThemePreset, darkTheme: Boolean, highContrast: Boolean = false): ColorScheme {
    val hue = Color(preset.primaryArgb).toHsl().hue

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
    fun family(seedArgb: Long, minSaturation: Float, maxSaturation: Float): (Float) -> Color {
        val seedHsl = Color(seedArgb).toHsl()
        val saturation = seedHsl.saturation.coerceIn(minSaturation, maxSaturation)
        return { tone ->
            hslColor(
                seedHsl.hue,
                saturation,
                if (tone in 25f..45f) readableTone(seedHsl.hue, tone) else tone,
            )
        }
    }
    val primary = family(preset.primaryArgb, 0.10f, 0.38f)
    val secondary = family(preset.secondaryArgb, 0.05f, 0.20f)
    val tertiary = family(preset.tertiaryArgb, 0.06f, 0.30f)

    // Material loyalty first: surfaces follow the stock light and dark
    // tonal tiers. Tint chroma is capped at a fixed, subtle level at
    // every tier, so no theme washes the surface in color and the
    // three accent families read as accents only.
    fun tinted(tone: Float, chroma: Float): Color {
        val lightness = tone / 100f
        val saturation = (chroma / (1f - abs(2f * lightness - 1f))).coerceIn(0.02f, 0.32f)
        return hslColor(hue, saturation, tone)
    }
    fun neutral(tone: Float) = if (highContrast) hslColor(hue, 0.01f, tone) else tinted(tone, 0.030f)
    fun neutralVariant(tone: Float) = if (highContrast) hslColor(hue, 0.02f, tone) else tinted(tone, 0.042f)
    fun error(tone: Float) = hslColor(4f, 0.55f, tone)

    return if (!darkTheme) {
        lightColorScheme(
            primary = primary(if (highContrast) 30f else 40f),
            onPrimary = neutral(100f),
            primaryContainer = primary(if (highContrast) 86f else 90f),
            onPrimaryContainer = primary(if (highContrast) 8f else 12f),
            inversePrimary = primary(80f),
            secondary = secondary(if (highContrast) 28f else 40f),
            onSecondary = neutral(100f),
            secondaryContainer = secondary(if (highContrast) 88f else 90f),
            onSecondaryContainer = secondary(10f),
            tertiary = tertiary(if (highContrast) 28f else 40f),
            onTertiary = neutral(100f),
            tertiaryContainer = tertiary(if (highContrast) 88f else 90f),
            onTertiaryContainer = tertiary(10f),
            background = neutral(96f),
            onBackground = neutral(if (highContrast) 4f else 10f),
            surface = neutral(97f),
            onSurface = neutral(if (highContrast) 4f else 10f),
            surfaceVariant = neutralVariant(90f),
            onSurfaceVariant = neutralVariant(if (highContrast) 16f else 28f),
            surfaceTint = primary(40f),
            inverseSurface = neutral(20f),
            inverseOnSurface = neutral(95f),
            error = error(if (highContrast) 32f else 40f),
            onError = neutral(100f),
            errorContainer = error(90f),
            onErrorContainer = error(12f),
            outline = neutralVariant(if (highContrast) 28f else 50f),
            outlineVariant = neutralVariant(if (highContrast) 62f else 76f),
            scrim = neutral(0f),
            surfaceBright = neutral(98f),
            surfaceDim = neutral(88f),
            surfaceContainerLowest = neutral(100f),
            surfaceContainerLow = neutral(95f),
            surfaceContainer = neutral(93f),
            surfaceContainerHigh = neutral(91f),
            surfaceContainerHighest = neutral(89f),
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
            primaryContainer = primary(if (highContrast) 36f else 26f),
            onPrimaryContainer = primary(94f),
            inversePrimary = primary(40f),
            secondary = secondary(if (highContrast) 88f else 80f),
            onSecondary = secondary(18f),
            secondaryContainer = secondary(if (highContrast) 34f else 24f),
            onSecondaryContainer = secondary(96f),
            tertiary = tertiary(if (highContrast) 88f else 80f),
            onTertiary = tertiary(18f),
            tertiaryContainer = tertiary(if (highContrast) 34f else 24f),
            onTertiaryContainer = tertiary(96f),
            background = neutral(if (highContrast) 0f else 7f),
            onBackground = neutral(if (highContrast) 100f else 92f),
            surface = neutral(if (highContrast) 0f else 7f),
            onSurface = neutral(if (highContrast) 100f else 92f),
            surfaceVariant = neutralVariant(30f),
            onSurfaceVariant = neutralVariant(if (highContrast) 94f else 82f),
            surfaceTint = primary(80f),
            inverseSurface = neutral(90f),
            inverseOnSurface = neutral(20f),
            error = error(80f),
            onError = error(20f),
            errorContainer = error(30f),
            onErrorContainer = error(90f),
            outline = neutralVariant(if (highContrast) 86f else 58f),
            outlineVariant = neutralVariant(if (highContrast) 48f else 34f),
            scrim = neutral(0f),
            surfaceBright = neutral(24f),
            surfaceDim = neutral(7f),
            surfaceContainerLowest = neutral(4f),
            surfaceContainerLow = neutral(10f),
            surfaceContainer = neutral(12f),
            surfaceContainerHigh = neutral(17f),
            surfaceContainerHighest = neutral(22f),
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
    fun neutral(tone: Float) = hslColor(hue, 0.04f, tone)
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceBright = neutral(26f),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = neutral(10f),
        surfaceContainer = neutral(14f),
        surfaceContainerHigh = neutral(18f),
        surfaceContainerHighest = neutral(24f),
        surfaceVariant = neutral(24f),
    )
}

/** Spacing scale for page padding, section rhythm, and row gaps. */
object CassandraSpacing {
    val page = 20.dp
    val sectionTop = 24.dp
    val sectionBottom = 4.dp
    val rowGap = 4.dp
    val itemGap = 12.dp
    val inlineGap = 8.dp
}

/**
 * Dynamic color follows the official Material 3 guidance: the whole
 * system scheme is used unchanged, preserving every primary,
 * secondary, tertiary, container, and surface-tier role. The curated
 * theme scheme is only the fallback when dynamic color is off or the
 * platform predates it. High contrast and AMOLED are explicit user
 * modes: high contrast derives a contrast-raised scheme from the
 * dynamic primary, and AMOLED moves only the surface tiers to black.
 */
internal fun selectColorScheme(
    dynamicScheme: ColorScheme?,
    seedColor: Color,
    darkTheme: Boolean,
    highContrast: Boolean,
    amoled: Boolean,
): ColorScheme {
    val baseScheme = when {
        dynamicScheme != null && !highContrast -> dynamicScheme
        dynamicScheme != null -> cassandraSeedColorScheme(
            seed = dynamicScheme.primary,
            darkTheme = darkTheme,
            highContrast = true,
        )
        else -> cassandraColorScheme(
            seed = seedColor,
            darkTheme = darkTheme,
            highContrast = highContrast,
        )
    }
    return if (amoled && !highContrast) {
        baseScheme.withAmoledSurfaces(baseScheme.primary)
    } else {
        baseScheme
    }
}

@Composable
fun CassandraTheme(
    appearance: AppearanceSettings = AppearanceSettings(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val context = LocalContext.current
    val useDynamicColor = appearance.dynamicColor &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Scheme construction walks every color role; keep the result
    // until an input actually changes instead of rebuilding it on
    // each recomposition of the root.
    val dynamicScheme = remember(context, useDynamicColor, darkTheme) {
        if (useDynamicColor) {
            if (darkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        } else {
            null
        }
    }
    val colorScheme = remember(
        dynamicScheme,
        appearance.seedColorArgb,
        darkTheme,
        appearance.highContrast,
        appearance.themeMode,
    ) {
        selectColorScheme(
            dynamicScheme = dynamicScheme,
            seedColor = Color(appearance.seedColorArgb),
            darkTheme = darkTheme,
            highContrast = appearance.highContrast,
            amoled = appearance.themeMode == ThemeMode.AMOLED,
        )
    }
    // System bar icons follow the app theme actually in use, not only
    // the system theme: the default enableEdgeToEdge style detects the
    // system dark mode, which leaves dark icons on a dark surface when
    // the app is forced dark (or AMOLED/high contrast) on a light
    // system. Re-applying with an explicit style on every theme change
    // keeps status and navigation icons white in dark mode and dark
    // in light mode; the bars stay transparent over the theme surface.
    val activity = context as? ComponentActivity
    LaunchedEffect(activity, darkTheme) {
        val host = activity ?: return@LaunchedEffect
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (darkTheme) {
            SystemBarStyle.dark(transparent)
        } else {
            SystemBarStyle.light(transparent, transparent)
        }
        runCatching {
            host.enableEdgeToEdge(
                statusBarStyle = style,
                navigationBarStyle = style,
            )
        }
    }
    // Stock Material 3 components and defaults. A custom theme only
    // overrides color, shape, and typography tokens.
    val custom = appearance.clampedCustomTheme()
    if (custom.customThemeEnabled) {
        val customScheme = remember(colorScheme, custom) {
            colorScheme.withCustomColors(custom)
        }
        val shapes = remember(custom.customRadiusDp) {
            customShapes(custom.customRadiusDp)
        }
        val typography = remember(
            custom.customTitleScalePercent,
            custom.customBodyScalePercent,
        ) {
            customTypography(
                custom.customTitleScalePercent,
                custom.customBodyScalePercent,
            )
        }
        MaterialTheme(
            colorScheme = customScheme,
            shapes = shapes,
            typography = typography,
            content = content,
        )
    } else {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
