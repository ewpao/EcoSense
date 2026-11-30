package com.ecosense.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class EcoSenseColors(
    val isDark: Boolean,
    val bg: Color,
    val text: Color,
    val muted: Color,
    val inverseBg: Color,
    val inverseFg: Color,
    val chartStroke: Color,
    val ok: Color,
    val warn: Color,
    val alert: Color,
    val unable: Color,
    val glassCardBg: Color,
    val glassCardBgActive: Color,
    val glassCardBorder: Color,
    val glassCardBorderActive: Color,
    val glassCardHighlight: Color,
    val glassPillBg: Color,
    val glassPillBorder: Color,
    val glassPillHighlight: Color,
    val glassSheetBg: Color,
    val activeLens: Color,
    val activeLensHighlight: Color,
    val divider: Color,
    val track: Color,
    val scrim: Color
)

val LightEcoSenseColors = EcoSenseColors(
    isDark = false,
    bg = Color(0xFFFFFFFF),
    text = Color(0xFF0D0D0D),
    muted = Color(0xFF6E6E73),
    inverseBg = Color(0xFF0D0D0D),
    inverseFg = Color(0xFFFFFFFF),
    chartStroke = Color(0xFF0D0D0D),
    ok = Color(0xFF10A37F),
    warn = Color(0xFFD97706),
    alert = Color(0xFFE11D48),
    unable = Color(0xFF8E8E93),
    glassCardBg = Color(0x73F5F5F7),
    glassCardBgActive = Color(0x9EEBEBEF),
    glassCardBorder = Color(0x14000000),
    glassCardBorderActive = Color(0x47000000),
    glassCardHighlight = Color(0xE6FFFFFF),
    glassPillBg = Color(0x7AFFFFFF),
    glassPillBorder = Color(0x17000000),
    glassPillHighlight = Color(0xF2FFFFFF),
    glassSheetBg = Color(0xFFFAFAFB),
    activeLens = Color(0x0F000000),
    activeLensHighlight = Color(0xD9FFFFFF),
    divider = Color(0x12000000),
    track = Color(0x21000000),
    scrim = Color(0x40000000)
)

val DarkEcoSenseColors = EcoSenseColors(
    isDark = true,
    bg = Color(0xFF000000),
    text = Color(0xFFF5F5F7),
    muted = Color(0xFF8E8E93),
    inverseBg = Color(0xFFFFFFFF),
    inverseFg = Color(0xFF000000),
    chartStroke = Color(0xFFF5F5F7),
    ok = Color(0xFF34D399),
    warn = Color(0xFFFBBF24),
    alert = Color(0xFFFB7185),
    unable = Color(0xFF6E6E73),
    glassCardBg = Color(0x0EFFFFFF),
    glassCardBgActive = Color(0x1CFFFFFF),
    glassCardBorder = Color(0x24FFFFFF),
    glassCardBorderActive = Color(0x61FFFFFF),
    glassCardHighlight = Color(0x26FFFFFF),
    glassPillBg = Color(0x7518181A),
    glassPillBorder = Color(0x2EFFFFFF),
    glassPillHighlight = Color(0x38FFFFFF),
    glassSheetBg = Color(0xFF141416),
    activeLens = Color(0x24FFFFFF),
    activeLensHighlight = Color(0x33FFFFFF),
    divider = Color(0x1AFFFFFF),
    track = Color(0x2EFFFFFF),
    scrim = Color(0x40000000)
)

val LocalEcoSenseColors = staticCompositionLocalOf { LightEcoSenseColors }
