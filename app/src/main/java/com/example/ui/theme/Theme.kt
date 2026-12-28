package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val OneUiDarkScheme = darkColorScheme(
    primary = ProAmber,
    onPrimary = OneUiBlack,
    primaryContainer = ProAmberDim,
    onPrimaryContainer = ProAmber,
    secondary = OneUiBlue,
    onSecondary = OneUiBlack,
    secondaryContainer = OneUiBlueDim,
    onSecondaryContainer = OneUiBlue,
    tertiary = HdrEmerald,
    onTertiary = OneUiBlack,
    tertiaryContainer = HdrEmeraldDim,
    onTertiaryContainer = HdrEmerald,
    background = OneUiBlack,
    onBackground = TextPrimary,
    surface = OneUiSurface,
    onSurface = TextPrimary,
    surfaceVariant = OneUiSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerHigh = OneUiSurfaceHigh,
    outline = OneUiOutline,
    outlineVariant = OneUiOutline,
    error = RecRed,
    onError = TextPrimary
)

private val OneUiShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun A52sProCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OneUiDarkScheme,
        typography = Typography,
        shapes = OneUiShapes,
        content = content
    )
}
