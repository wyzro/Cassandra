package com.wyzro.cassandra.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.settings.AppSettings

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B4B8A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7DEFF),
    onPrimaryContainer = Color(0xFF21133F),
    secondary = Color(0xFF4F635F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8E8E3),
    onSecondaryContainer = Color(0xFF10201C),
    tertiary = Color(0xFF6B5A68),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8DDE6),
    onTertiaryContainer = Color(0xFF241A22),
    background = Color(0xFFF9F7FC),
    onBackground = Color(0xFF1C1B20),
    surface = Color(0xFFF9F7FC),
    onSurface = Color(0xFF1C1B20),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF49454F),
    outline = Color(0xFF7A7582),
    outlineVariant = Color(0xFFCAC4D0),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCDBDFF),
    onPrimary = Color(0xFF36265E),
    primaryContainer = Color(0xFF4D3D76),
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Color(0xFFA8C7C0),
    onSecondary = Color(0xFF17302B),
    secondaryContainer = Color(0xFF354A45),
    onSecondaryContainer = Color(0xFFD8E8E3),
    tertiary = Color(0xFFD8B8C8),
    onTertiary = Color(0xFF3A2532),
    tertiaryContainer = Color(0xFF4A3540),
    onTertiaryContainer = Color(0xFFE8DDE6),
    background = Color(0xFF141218),
    onBackground = Color(0xFFE6E0E9),
    surface = Color(0xFF141218),
    onSurface = Color(0xFFE6E0E9),
    surfaceVariant = Color(0xFF49454F),
    onSurfaceVariant = Color(0xFFCAC4D0),
    outline = Color(0xFF948F99),
    outlineVariant = Color(0xFF49454F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AmoledColors = DarkColors.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF1C1B20),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0A0E),
    surfaceContainer = Color(0xFF141218),
    surfaceContainerHigh = Color(0xFF1D1B20),
    surfaceContainerHighest = Color(0xFF28262C),
)

private val CassandraTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 48.sp,
        lineHeight = 56.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
)

private val CassandraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private data class SeedPalette(
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
)

private fun seedPalette(seedColorArgb: Long): SeedPalette {
    return when (seedColorArgb) {
        0xFF006A63 -> SeedPalette(
            lightPrimary = Color(0xFF006A63),
            lightOnPrimary = Color.White,
            lightPrimaryContainer = Color(0xFF9CF2E8),
            lightOnPrimaryContainer = Color(0xFF00201D),
            darkPrimary = Color(0xFF80D5CC),
            darkOnPrimary = Color(0xFF003733),
            darkPrimaryContainer = Color(0xFF00504B),
            darkOnPrimaryContainer = Color(0xFF9CF2E8),
        )
        0xFF315FA8 -> SeedPalette(
            lightPrimary = Color(0xFF315FA8),
            lightOnPrimary = Color.White,
            lightPrimaryContainer = Color(0xFFD6E3FF),
            lightOnPrimaryContainer = Color(0xFF001B3D),
            darkPrimary = Color(0xFFAAC7FF),
            darkOnPrimary = Color(0xFF0A305F),
            darkPrimaryContainer = Color(0xFF19477D),
            darkOnPrimaryContainer = Color(0xFFD6E3FF),
        )
        0xFF9C4368 -> SeedPalette(
            lightPrimary = Color(0xFF9C4368),
            lightOnPrimary = Color.White,
            lightPrimaryContainer = Color(0xFFFFD9E3),
            lightOnPrimaryContainer = Color(0xFF3E001D),
            darkPrimary = Color(0xFFFFB1C8),
            darkOnPrimary = Color(0xFF5E1132),
            darkPrimaryContainer = Color(0xFF7D2949),
            darkOnPrimaryContainer = Color(0xFFFFD9E3),
        )
        0xFF8A5A00 -> SeedPalette(
            lightPrimary = Color(0xFF8A5A00),
            lightOnPrimary = Color.White,
            lightPrimaryContainer = Color(0xFFFFDEA8),
            lightOnPrimaryContainer = Color(0xFF271900),
            darkPrimary = Color(0xFFFFBA43),
            darkOnPrimary = Color(0xFF432C00),
            darkPrimaryContainer = Color(0xFF614000),
            darkOnPrimaryContainer = Color(0xFFFFDEA8),
        )
        else -> SeedPalette(
            lightPrimary = Color(0xFF5B4B8A),
            lightOnPrimary = Color.White,
            lightPrimaryContainer = Color(0xFFE7DEFF),
            lightOnPrimaryContainer = Color(0xFF21133F),
            darkPrimary = Color(0xFFCDBDFF),
            darkOnPrimary = Color(0xFF36265E),
            darkPrimaryContainer = Color(0xFF4D3D76),
            darkOnPrimaryContainer = Color(0xFFE7DEFF),
        )
    }
}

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
    val palette = seedPalette(settings.seedColorArgb)
    val seededLightColors = LightColors.copy(
        primary = palette.lightPrimary,
        onPrimary = palette.lightOnPrimary,
        primaryContainer = palette.lightPrimaryContainer,
        onPrimaryContainer = palette.lightOnPrimaryContainer,
    )
    val seededDarkColors = DarkColors.copy(
        primary = palette.darkPrimary,
        onPrimary = palette.darkOnPrimary,
        primaryContainer = palette.darkPrimaryContainer,
        onPrimaryContainer = palette.darkOnPrimaryContainer,
    )
    val seededAmoledColors = AmoledColors.copy(
        primary = palette.darkPrimary,
        onPrimary = palette.darkOnPrimary,
        primaryContainer = palette.darkPrimaryContainer,
        onPrimaryContainer = palette.darkOnPrimaryContainer,
    )
    val dynamicColors = if (
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val highContrastColors = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFFFFD600),
            onPrimary = Color.Black,
            primaryContainer = Color(0xFF4D4300),
            onPrimaryContainer = Color(0xFFFFF59D),
            secondary = Color.White,
            onSecondary = Color.Black,
            secondaryContainer = Color(0xFF333333),
            onSecondaryContainer = Color.White,
            background = Color.Black,
            onBackground = Color.White,
            surface = Color.Black,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF1A1A1A),
            onSurfaceVariant = Color(0xFFF5F5F5),
            outline = Color.White,
            outlineVariant = Color(0xFFBDBDBD),
            error = Color(0xFFFF8A80),
            onError = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF0000CC),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD6D6FF),
            onPrimaryContainer = Color.Black,
            secondary = Color.Black,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE0E0E0),
            onSecondaryContainer = Color.Black,
            background = Color.White,
            onBackground = Color.Black,
            surface = Color.White,
            onSurface = Color.Black,
            surfaceVariant = Color(0xFFF0F0F0),
            onSurfaceVariant = Color(0xFF1A1A1A),
            outline = Color.Black,
            outlineVariant = Color(0xFF424242),
            error = Color(0xFFB00020),
            onError = Color.White,
        )
    }
    val colorScheme = when {
        settings.highContrast -> highContrastColors
        settings.themeMode == ThemeMode.AMOLED && dynamicColors != null -> dynamicColors.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0B0A0E),
            surfaceContainer = Color(0xFF141218),
            surfaceContainerHigh = Color(0xFF1D1B20),
            surfaceContainerHighest = Color(0xFF28262C),
        )
        settings.themeMode == ThemeMode.AMOLED -> seededAmoledColors
        dynamicColors != null -> dynamicColors
        darkTheme -> seededDarkColors
        else -> seededLightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CassandraTypography,
        shapes = CassandraShapes,
        content = content,
    )
}
