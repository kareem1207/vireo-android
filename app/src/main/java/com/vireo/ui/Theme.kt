package com.vireo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val LightColors = lightColorScheme(
    primary = Color(0xFF16654B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3F0E2),
    onPrimaryContainer = Color(0xFF00281B),
    secondary = Color(0xFF4A6358),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4EEE8),
    onSecondaryContainer = Color(0xFF0B1F17),
    tertiary = Color(0xFF3B6785),
    tertiaryContainer = Color(0xFFD2E8F8),
    onTertiaryContainer = Color(0xFF001E2F),
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF1B1C1A),
    surface = Color(0xFFFAF9F6),
    onSurface = Color(0xFF1B1C1A),
    surfaceVariant = Color(0xFFE9EAE4),
    onSurfaceVariant = Color(0xFF585C57),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F4F0),
    surfaceContainer = Color(0xFFF0EFEB),
    surfaceContainerHigh = Color(0xFFEBEAE5),
    surfaceContainerHighest = Color(0xFFE5E4DF),
    outline = Color(0xFF8B8F89),
    outlineVariant = Color(0xFFDADBD5),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF86D9B5),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0F4A38),
    onPrimaryContainer = Color(0xFFB4F0D3),
    secondary = Color(0xFFB0CCBE),
    onSecondary = Color(0xFF1B352A),
    secondaryContainer = Color(0xFF2C4A3D),
    onSecondaryContainer = Color(0xFFCBE9DA),
    tertiary = Color(0xFF9FCAEB),
    tertiaryContainer = Color(0xFF1F4D6B),
    onTertiaryContainer = Color(0xFFCDE5F8),
    background = Color(0xFF131314),
    onBackground = Color(0xFFE6E6E3),
    surface = Color(0xFF131314),
    onSurface = Color(0xFFE6E6E3),
    surfaceVariant = Color(0xFF2B2D2C),
    onSurfaceVariant = Color(0xFFB5B9B3),
    surfaceContainerLowest = Color(0xFF0E0E0F),
    surfaceContainerLow = Color(0xFF1A1B1C),
    surfaceContainer = Color(0xFF1E1F20),
    surfaceContainerHigh = Color(0xFF282A2B),
    surfaceContainerHighest = Color(0xFF333536),
    outline = Color(0xFF8A8E88),
    outlineVariant = Color(0xFF3A3C3B),
    error = Color(0xFFF2B8B5),
    errorContainer = Color(0xFF601410),
    onErrorContainer = Color(0xFFF9DEDC),
)

private val VireoTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

private val VireoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun VireoTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDark(mode)) DarkColors else LightColors,
        typography = VireoTypography,
        shapes = VireoShapes,
        content = content,
    )
}
