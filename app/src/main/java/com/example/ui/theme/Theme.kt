package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ObsidianAmethystColorScheme = darkColorScheme(
    primary = AmethystPrimary,
    onPrimary = AmethystOnPrimary,
    primaryContainer = AmethystContainer,
    onPrimaryContainer = AmethystOnContainer,
    secondary = AmethystBright,
    onSecondary = AmethystOnPrimary,
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = TextFrost,
    tertiary = StatusEmerald,
    onTertiary = StatusEmeraldContainer,
    tertiaryContainer = StatusEmeraldContainer,
    onTertiaryContainer = StatusEmerald,
    background = ObsidianCanvas,
    onBackground = TextFrost,
    surface = ObsidianSurface,
    onSurface = TextFrost,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextMist,
    surfaceContainerLowest = ObsidianSurfaceLowest,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorderSubtle,
    error = StatusRose,
    onError = StatusRoseContainer,
    errorContainer = StatusRoseContainer,
    onErrorContainer = StatusRose,
)

private val MCForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MCForgeTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ObsidianAmethystColorScheme,
        typography = Typography,
        shapes = MCForgeShapes,
        content = content,
    )
}
