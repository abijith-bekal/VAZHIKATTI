package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PiSightDarkColorScheme = darkColorScheme(
    primary = OpticalCyan,
    onPrimary = OnOpticalCyan,
    primaryContainer = OpticalCyanContainer,
    onPrimaryContainer = OnOpticalCyanContainer,
    secondary = SignalEmerald,
    onSecondary = OnSignalEmerald,
    secondaryContainer = SignalEmeraldContainer,
    onSecondaryContainer = OnSignalEmeraldContainer,
    tertiary = AlertAmber,
    onTertiary = OnAlertAmber,
    tertiaryContainer = AlertAmberContainer,
    onTertiaryContainer = OnAlertAmberContainer,
    error = HazardCoral,
    onError = OnHazardCoral,
    errorContainer = HazardCoralContainer,
    onErrorContainer = OnHazardCoralContainer,
    background = ObsidianBg,
    onBackground = CrispInk,
    surface = ObsidianSurface,
    onSurface = CrispInk,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedInk,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF273B5B),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

private val PiSightLightColorScheme = lightColorScheme(
    primary = DaylightCyan,
    onPrimary = Color.White,
    primaryContainer = DaylightCyanContainer,
    onPrimaryContainer = Color(0xFF082F49),
    secondary = DaylightEmerald,
    onSecondary = Color.White,
    secondaryContainer = DaylightEmeraldContainer,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = DaylightAmber,
    onTertiary = Color.White,
    tertiaryContainer = DaylightAmberContainer,
    onTertiaryContainer = Color(0xFF78350F),
    error = DaylightCoral,
    onError = Color.White,
    errorContainer = DaylightCoralContainer,
    onErrorContainer = Color(0xFF7F1D1D),
    background = DaylightBg,
    onBackground = DaylightInk,
    surface = DaylightSurface,
    onSurface = DaylightInk,
    surfaceVariant = DaylightSurfaceHigh,
    onSurfaceVariant = DaylightMutedInk,
    outline = DaylightOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

val PiSightShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PiSightTheme(
    highContrastDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (highContrastDark) PiSightDarkColorScheme else PiSightLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = PiSightTypography,
        shapes = PiSightShapes,
        content = content
    )
}
