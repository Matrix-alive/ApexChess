package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ChessDarkColorScheme = darkColorScheme(
    primary = SagePrimary,
    onPrimary = SageOnPrimary,
    primaryContainer = SagePrimaryContainer,
    onPrimaryContainer = IvoryText,
    secondary = BrassAccent,
    onSecondary = ObsidianBg,
    secondaryContainer = BrassContainer,
    onSecondaryContainer = BrassAccent,
    tertiary = CrimsonDanger,
    onTertiary = IvoryText,
    tertiaryContainer = CrimsonContainer,
    onTertiaryContainer = CrimsonDanger,
    background = ObsidianBg,
    onBackground = IvoryText,
    surface = ObsidianSurface,
    onSurface = IvoryText,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = MutedSlateText,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = CrimsonDanger,
    onError = IvoryText,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonDanger,
)

val ChessShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

@Composable
fun ChessTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ChessDarkColorScheme,
        typography = AppTypography,
        shapes = ChessShapes,
        content = content,
    )
}
