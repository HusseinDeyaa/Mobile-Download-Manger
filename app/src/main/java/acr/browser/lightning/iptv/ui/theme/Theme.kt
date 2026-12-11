package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val RetroDarkColorScheme = darkColorScheme(
    primary = BrassMid,
    onPrimary = BrassTextOnGold,
    primaryContainer = TvChassisPanel,
    onPrimaryContainer = BrassAccentText,
    secondary = CrtPhosphorGreen,
    onSecondary = CrtGlassEdge,
    tertiary = BrassLight,
    background = TvBackgroundOuter,
    onBackground = TextSilver,
    surface = TvChassisDark,
    onSurface = TextSilver,
    surfaceVariant = TvChassisSurface,
    onSurfaceVariant = TextEngraved,
    outline = TvGrooveBorder,
    error = StatusErrorRed,
    onError = TvBackgroundOuter
)

@Composable
fun RetroTvTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = RetroDarkColorScheme,
        typography = RetroTvTypography,
        content = content
    )
}
