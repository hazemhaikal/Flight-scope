package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val FlightScopeDarkColorScheme = darkColorScheme(
    primary = HudCyan,
    onPrimary = ObsidianBg,
    primaryContainer = HudCyanDim.copy(alpha = 0.25f),
    onPrimaryContainer = HudCyan,
    secondary = AmberCaution,
    onSecondary = ObsidianBg,
    secondaryContainer = AmberCaution.copy(alpha = 0.18f),
    onSecondaryContainer = AmberCaution,
    tertiary = AvionicsGreen,
    onTertiary = ObsidianBg,
    tertiaryContainer = AvionicsGreen.copy(alpha = 0.18f),
    onTertiaryContainer = AvionicsGreen,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = AvionicsSlate,
    onSurface = TextPrimary,
    surfaceVariant = HudPanelSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = AvionicsSlate,
    surfaceContainer = HudPanelSurface,
    surfaceContainerHigh = HudPanelElevated,
    outline = RadarGridLine,
    outlineVariant = RadarGridBright,
    error = BanditCrimson,
    onError = ObsidianBg
)

val FlightScopeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun FlightScopeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = FlightScopeDarkColorScheme,
        typography = FlightScopeTypography,
        shapes = FlightScopeShapes,
        content = content
    )
}
