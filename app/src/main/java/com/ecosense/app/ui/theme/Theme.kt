package com.ecosense.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.dp

object EcoSenseRadii {
    val HeroCard = 30.dp
    val ControlCard = 28.dp
    val AssistantBubble = 26.dp
    val Tile = 24.dp
    val Composer = 24.dp
    val UserBubble = 22.dp
    val OverlaySheet = 32.dp
    val MenuItem = 16.dp
    val Pill = 9999.dp
}

private val LightMaterialColorScheme = lightColorScheme(
    primary = LightEcoSenseColors.inverseBg,
    onPrimary = LightEcoSenseColors.inverseFg,
    background = LightEcoSenseColors.bg,
    onBackground = LightEcoSenseColors.text,
    surface = LightEcoSenseColors.bg,
    onSurface = LightEcoSenseColors.text,
    surfaceVariant = LightEcoSenseColors.glassCardBg,
    onSurfaceVariant = LightEcoSenseColors.muted,
    outline = LightEcoSenseColors.glassCardBorder,
    error = LightEcoSenseColors.alert
)

private val DarkMaterialColorScheme = darkColorScheme(
    primary = DarkEcoSenseColors.inverseBg,
    onPrimary = DarkEcoSenseColors.inverseFg,
    background = DarkEcoSenseColors.bg,
    onBackground = DarkEcoSenseColors.text,
    surface = DarkEcoSenseColors.bg,
    onSurface = DarkEcoSenseColors.text,
    surfaceVariant = DarkEcoSenseColors.glassCardBg,
    onSurfaceVariant = DarkEcoSenseColors.muted,
    outline = DarkEcoSenseColors.glassCardBorder,
    error = DarkEcoSenseColors.alert
)

object EcoSenseTheme {
    val colors: EcoSenseColors
        @Composable
        @ReadOnlyComposable
        get() = LocalEcoSenseColors.current
}

@Composable
fun EcoSenseTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val ecoColors = if (darkTheme) DarkEcoSenseColors else LightEcoSenseColors
    val m3Colors = if (darkTheme) DarkMaterialColorScheme else LightMaterialColorScheme

    CompositionLocalProvider(LocalEcoSenseColors provides ecoColors) {
        MaterialTheme(
            colorScheme = m3Colors,
            content = content
        )
    }
}
