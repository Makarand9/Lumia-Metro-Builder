package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MetroDarkColorScheme = darkColorScheme(
    primary = MetroBlue,
    onPrimary = MetroWhite,
    primaryContainer = MetroBlueDark,
    onPrimaryContainer = MetroWhite,
    secondary = MetroCyan,
    onSecondary = MetroBlack,
    secondaryContainer = MetroSurfaceElevated,
    onSecondaryContainer = MetroWhite,
    tertiary = MetroGreenBright,
    onTertiary = MetroBlack,
    background = MetroBlack,
    onBackground = MetroWhite,
    surface = MetroSurface,
    onSurface = MetroWhite,
    surfaceVariant = MetroSurfaceElevated,
    onSurfaceVariant = MetroTextSecondary,
    surfaceContainerLowest = MetroBlack,
    surfaceContainerLow = MetroSurfaceSubtle,
    surfaceContainer = MetroSurface,
    surfaceContainerHigh = MetroSurfaceElevated,
    surfaceContainerHighest = MetroSurfaceElevated,
    outline = MetroBorder,
    outlineVariant = MetroBorderStrong,
    error = MetroRed,
    onError = MetroWhite,
    errorContainer = MetroRedDark,
    onErrorContainer = MetroWhite
)

// Strictly sharp 0dp corners across every Material 3 shape token
val MetroShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp)
)

@Composable
fun LumiaMetroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MetroDarkColorScheme,
        typography = MetroTypography,
        shapes = MetroShapes,
        content = content
    )
}
