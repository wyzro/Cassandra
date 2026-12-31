package com.wyzro.cassandra.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wyzro.cassandra.core.settings.AppearanceSettings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * User custom theme overrides on top of the stock Material scheme.
 * Only tokens change: primary, surface, and text colors, corner
 * radius, and title/body text scale. Layout, flow, and component
 * behavior stay stock, so a custom theme can never break a screen.
 * A zero color keeps the scheme color for that role.
 */
internal object CustomThemeLimits {
    const val MIN_RADIUS_DP = 0
    const val MAX_RADIUS_DP = 32
    const val MIN_SCALE_PERCENT = 85
    const val MAX_SCALE_PERCENT = 130
}

/** Stored colors are opaque; zero keeps the scheme color for the role. */
private fun opaqueArgb(argb: Long): Long {
    val masked = argb and 0xFFFFFFFFL
    return if (masked == 0L) 0L else 0xFF000000L or masked
}

internal fun AppearanceSettings.clampedCustomTheme(): AppearanceSettings =
    copy(
        customPrimaryArgb = opaqueArgb(customPrimaryArgb),
        customSurfaceArgb = opaqueArgb(customSurfaceArgb),
        customTextArgb = opaqueArgb(customTextArgb),
        customRadiusDp = customRadiusDp.coerceIn(
            CustomThemeLimits.MIN_RADIUS_DP,
            CustomThemeLimits.MAX_RADIUS_DP,
        ),
        customTitleScalePercent = customTitleScalePercent.coerceIn(
            CustomThemeLimits.MIN_SCALE_PERCENT,
            CustomThemeLimits.MAX_SCALE_PERCENT,
        ),
        customBodyScalePercent = customBodyScalePercent.coerceIn(
            CustomThemeLimits.MIN_SCALE_PERCENT,
            CustomThemeLimits.MAX_SCALE_PERCENT,
        ),
    )

/** Parses "#RRGGBB" or "RRGGBB" (alpha forced opaque); null if invalid. */
internal fun parseHexColor(text: String): Long? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
        return null
    }
    return 0xFF000000L or hex.toLong(16)
}

internal fun formatHexColor(argb: Long): String =
    "#%06X".format(argb and 0xFFFFFFL)

/** Black or white, whichever reads better on [background]. */
internal fun contrastingOnColor(background: Color): Color {
    val luminance = 0.2126f * background.red +
        0.7152f * background.green +
        0.0722f * background.blue
    return if (luminance > 0.55f) Color.Black else Color.White
}

internal fun ColorScheme.withCustomColors(
    appearance: AppearanceSettings,
): ColorScheme {
    if (!appearance.customThemeEnabled) return this
    val primary = appearance.customPrimaryArgb
        .takeIf { it != 0L }?.let { Color(it) }
    val surface = appearance.customSurfaceArgb
        .takeIf { it != 0L }?.let { Color(it) }
    val text = appearance.customTextArgb
        .takeIf { it != 0L }?.let { Color(it) }
    return copy(
        primary = primary ?: this.primary,
        onPrimary = primary?.let { contrastingOnColor(it) } ?: onPrimary,
        surface = surface ?: this.surface,
        background = surface ?: background,
        onSurface = text ?: surface?.let { contrastingOnColor(it) } ?: onSurface,
        onBackground = text ?: surface?.let { contrastingOnColor(it) }
            ?: onBackground,
    )
}

/** Stock shape scale derived from one corner radius. */
internal fun customShapes(radiusDp: Int): Shapes {
    val radius = radiusDp.coerceIn(
        CustomThemeLimits.MIN_RADIUS_DP,
        CustomThemeLimits.MAX_RADIUS_DP,
    )
    return Shapes(
        extraSmall = RoundedCornerShape((radius / 4).dp),
        small = RoundedCornerShape((radius / 2).dp),
        medium = RoundedCornerShape(radius.dp),
        large = RoundedCornerShape((radius * 3 / 2).dp),
        extraLarge = RoundedCornerShape((radius * 2).dp),
    )
}

private fun TextStyle.scaled(percent: Int): TextStyle {
    val factor = percent.coerceIn(
        CustomThemeLimits.MIN_SCALE_PERCENT,
        CustomThemeLimits.MAX_SCALE_PERCENT,
    ) / 100f
    return copy(
        fontSize = (fontSize.value * factor).sp,
        lineHeight = (lineHeight.value * factor).sp,
    )
}

/** Title styles take the title scale; body and label take body scale. */
internal fun customTypography(
    titleScalePercent: Int,
    bodyScalePercent: Int,
): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.scaled(titleScalePercent),
        displayMedium = base.displayMedium.scaled(titleScalePercent),
        displaySmall = base.displaySmall.scaled(titleScalePercent),
        headlineLarge = base.headlineLarge.scaled(titleScalePercent),
        headlineMedium = base.headlineMedium.scaled(titleScalePercent),
        headlineSmall = base.headlineSmall.scaled(titleScalePercent),
        titleLarge = base.titleLarge.scaled(titleScalePercent),
        titleMedium = base.titleMedium.scaled(titleScalePercent),
        titleSmall = base.titleSmall.scaled(titleScalePercent),
        bodyLarge = base.bodyLarge.scaled(bodyScalePercent),
        bodyMedium = base.bodyMedium.scaled(bodyScalePercent),
        bodySmall = base.bodySmall.scaled(bodyScalePercent),
        labelLarge = base.labelLarge.scaled(bodyScalePercent),
        labelMedium = base.labelMedium.scaled(bodyScalePercent),
        labelSmall = base.labelSmall.scaled(bodyScalePercent),
    )
}

@Serializable
internal data class CustomThemeExport(
    val version: Int = 1,
    val primary: String = "",
    val surface: String = "",
    val text: String = "",
    val radiusDp: Int = 16,
    val titleScalePercent: Int = 100,
    val bodyScalePercent: Int = 100,
)

private val customThemeJson = Json { ignoreUnknownKeys = true }

internal fun AppearanceSettings.exportCustomTheme(): String =
    customThemeJson.encodeToString(
        CustomThemeExport.serializer(),
        CustomThemeExport(
            primary = customPrimaryArgb.takeIf { it != 0L }
                ?.let { formatHexColor(it) } ?: "",
            surface = customSurfaceArgb.takeIf { it != 0L }
                ?.let { formatHexColor(it) } ?: "",
            text = customTextArgb.takeIf { it != 0L }
                ?.let { formatHexColor(it) } ?: "",
            radiusDp = customRadiusDp,
            titleScalePercent = customTitleScalePercent,
            bodyScalePercent = customBodyScalePercent,
        ),
    )

/**
 * Applies an exported theme after validating every field; returns
 * null for malformed input so a bad paste changes nothing.
 */
internal fun AppearanceSettings.importCustomTheme(
    text: String,
): AppearanceSettings? {
    val parsed = runCatching {
        customThemeJson.decodeFromString(
            CustomThemeExport.serializer(),
            text.trim(),
        )
    }.getOrNull() ?: return null
    if (parsed.version != 1) return null
    fun color(value: String): Long? =
        if (value.isBlank()) 0L else parseHexColor(value)
    val primary = color(parsed.primary) ?: return null
    val surface = color(parsed.surface) ?: return null
    val textColor = color(parsed.text) ?: return null
    return copy(
        customThemeEnabled = true,
        customPrimaryArgb = primary,
        customSurfaceArgb = surface,
        customTextArgb = textColor,
        customRadiusDp = parsed.radiusDp,
        customTitleScalePercent = parsed.titleScalePercent,
        customBodyScalePercent = parsed.bodyScalePercent,
    ).clampedCustomTheme()
}
