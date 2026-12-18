package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode(val key: String) {
    SYSTEM("SYSTEM"),
    LIGHT("LIGHT"),
    DARK("DARK");

    companion object {
        fun fromKey(raw: String?): ThemeMode =
            entries.firstOrNull { it.key == raw } ?: SYSTEM
    }
}

private val LightColorScheme = lightColorScheme(
    primary = MataanPrimary,
    onPrimary = Color.White,
    primaryContainer = MataanPrimaryContainerLight,
    onPrimaryContainer = MataanOnPrimaryContainerLight,
    secondary = MataanSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = MataanSecondaryContainerLight,
    onSecondaryContainer = MataanOnSecondaryContainerLight,
    background = MataanBackgroundLight,
    onBackground = MataanOnSurfaceLight,
    surface = MataanBackgroundLight,
    onSurface = MataanOnSurfaceLight,
    surfaceVariant = MataanSecondaryBackgroundLight,
    onSurfaceVariant = MataanOnSurfaceVariantLight,
    surfaceContainerLowest = MataanBackgroundLight,
    surfaceContainerLow = MataanSecondaryBackgroundLight,
    surfaceContainer = MataanSurfaceContainerLight,
    surfaceContainerHigh = MataanSurfaceContainerHighLight,
    outline = MataanOutlineLight,
    outlineVariant = MataanOutlineVariantLight,
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = MataanPrimaryDark,
    onPrimary = Color(0xFF003917),
    primaryContainer = MataanPrimaryContainerDark,
    onPrimaryContainer = MataanOnPrimaryContainerDark,
    secondary = MataanSecondaryDark,
    onSecondary = Color(0xFF213527),
    secondaryContainer = MataanSecondaryContainerDark,
    onSecondaryContainer = MataanOnSecondaryContainerDark,
    background = MataanBackgroundDark,
    onBackground = MataanOnSurfaceDark,
    surface = MataanBackgroundDark,
    onSurface = MataanOnSurfaceDark,
    surfaceVariant = MataanSecondaryBackgroundDark,
    onSurfaceVariant = MataanOnSurfaceVariantDark,
    surfaceContainerLowest = Color(0xFF070C09),
    surfaceContainerLow = MataanSecondaryBackgroundDark,
    surfaceContainer = MataanSurfaceContainerDark,
    surfaceContainerHigh = MataanSurfaceContainerHighDark,
    outline = MataanOutlineDark,
    outlineVariant = MataanOutlineVariantDark,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

private val MataanShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MataanChatTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    isArabic: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
        typography = mataanTypography(isArabic = isArabic),
        shapes = MataanShapes,
        content = content
    )
}
