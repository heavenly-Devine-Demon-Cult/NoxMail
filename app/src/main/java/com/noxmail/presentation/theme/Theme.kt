package com.noxmail.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val NoxLightColors = lightColorScheme(
    primary = NoxPrimary,
    onPrimary = Color.White,
    primaryContainer = NoxPrimarySoft,
    onPrimaryContainer = NoxTextPrimary,
    inversePrimary = NoxPrimarySoftStrong,
    secondary = NoxTextSecondary,
    onSecondary = Color.White,
    secondaryContainer = NoxPrimarySoft,
    onSecondaryContainer = NoxTextPrimary,
    tertiary = NoxPrimary,
    onTertiary = Color.White,
    background = NoxBackground,
    onBackground = NoxTextPrimary,
    surface = NoxSurface,
    onSurface = NoxTextPrimary,
    surfaceVariant = NoxSurfaceMuted,
    onSurfaceVariant = NoxTextSecondary,
    surfaceTint = Color.Transparent,
    inverseSurface = NoxTextPrimary,
    inverseOnSurface = NoxBackground,
    error = NoxError,
    onError = Color.White,
    errorContainer = NoxErrorSoft,
    onErrorContainer = NoxError,
    outline = NoxBorderStrong,
    outlineVariant = NoxBorder,
    scrim = NoxTextPrimary,
    surfaceBright = NoxSurface,
    surfaceDim = NoxBackground,
    surfaceContainerLowest = NoxSurface,
    surfaceContainerLow = NoxSurface,
    surfaceContainer = NoxSurface,
    surfaceContainerHigh = NoxSurface,
    surfaceContainerHighest = NoxSurfaceMuted,
)

val NoxShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** NoxMail is intentionally light-theme only for its first release. */
@Composable
fun NoxMailTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NoxLightColors,
        typography = NoxTypography,
        shapes = NoxShapes,
        content = content,
    )
}
