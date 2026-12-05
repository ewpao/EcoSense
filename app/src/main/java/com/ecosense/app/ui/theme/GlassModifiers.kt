package com.ecosense.app.ui.theme

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tier 1: Light-Frost Clear Glass Cards & Tiles.
 * NEVER applies Modifier.blur() to foreground text/content; uses tuned translucent fill,
 * 1dp hairline border, 1dp top inner specular highlight, and soft shadow.
 */
fun Modifier.glassCard(
    selected: Boolean = false,
    cornerRadius: Dp = EcoSenseRadii.HeroCard,
    surfaceOpacity: Float? = null
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val fill = if (selected) colors.glassCardBgActive else colors.glassCardBg
    val bg by animateColorAsState(
        targetValue = fill.copy(alpha = surfaceOpacity ?: fill.alpha),
        animationSpec = tween(220),
        label = "glassCardBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) colors.glassCardBorderActive else colors.glassCardBorder,
        animationSpec = tween(220),
        label = "glassCardBorder"
    )
    this
        .shadow(
            elevation = if (colors.isDark) 6.dp else 4.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.45f else 0.08f),
            spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.55f else 0.10f)
        )
        .clip(shape)
        .background(bg, shape)
        .border(1.dp, border, shape)
        .topSpecularHighlight(colors.glassCardHighlight)
}

/**
 * Compact rows and chips have one opaque face and no platform elevation layer.
 * Compose the tint against the intended base to retain the original palette.
 * Floating panels and full glass cards use glassPill/glassCard instead.
 */
internal fun Modifier.flatGlassControl(
    selected: Boolean = false,
    cornerRadius: Dp = EcoSenseRadii.MenuItem,
    onSheet: Boolean = false
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    flatGlassFace(
        shape = RoundedCornerShape(cornerRadius),
        tint = if (selected) colors.glassCardBgActive else colors.glassCardBg,
        base = if (onSheet) colors.glassSheetBg else colors.bg,
        border = if (selected) colors.glassCardBorderActive else colors.glassCardBorder,
        highlight = colors.glassCardHighlight
    )
}

internal fun Modifier.recordTileSurface(selected: Boolean): Modifier =
    flatGlassControl(selected = selected, onSheet = true)

internal fun Modifier.flatGlassButton(
    shape: Shape = CircleShape,
    surfaceOpacity: Float? = null,
    onSheet: Boolean = false
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    flatGlassFace(
        shape = shape,
        tint = colors.glassPillBg.copy(alpha = surfaceOpacity ?: colors.glassPillBg.alpha),
        base = if (onSheet) colors.glassSheetBg else colors.bg,
        border = colors.glassPillBorder,
        highlight = colors.glassPillHighlight
    )
}

@Composable
private fun Modifier.flatGlassFace(
    shape: Shape, tint: Color, base: Color, border: Color, highlight: Color
): Modifier {
    val face by animateColorAsState(tint.compositeOver(base), tween(220), label = "flatGlassFace")
    val rim by animateColorAsState(border, tween(220), label = "flatGlassBorder")
    return clip(shape).background(face).border(1.dp, rim, shape).topSpecularHighlight(highlight)
}

/**
 * Tier 2: Floating Clear Liquid Glass Pills (Header, Bottom Bar, Composer, Toast).
 */
fun Modifier.glassPill(
    shape: Shape = CircleShape,
    surfaceOpacity: Float? = null
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    val bg by animateColorAsState(
        targetValue = colors.glassPillBg.copy(alpha = surfaceOpacity ?: colors.glassPillBg.alpha),
        animationSpec = tween(220),
        label = "glassPillBg"
    )
    val border by animateColorAsState(
        targetValue = colors.glassPillBorder,
        animationSpec = tween(220),
        label = "glassPillBorder"
    )
    this
        .shadow(
            elevation = if (colors.isDark) 10.dp else 8.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.65f else 0.12f),
            spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.70f else 0.14f)
        )
        .clip(shape)
        .background(bg, shape)
        .border(1.dp, border, shape)
        .topSpecularHighlight(colors.glassPillHighlight)
}

/**
 * Tier 3: Opaque overlays with an outline shared by the tint, bevel, and shadow.
 */
fun Modifier.glassSheet(
    shape: Shape = RoundedCornerShape(EcoSenseRadii.OverlaySheet)
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    val bg by animateColorAsState(
        targetValue = colors.glassSheetBg.copy(alpha = 1f),
        animationSpec = tween(220),
        label = "glassSheetBg"
    )
    val border by animateColorAsState(
        targetValue = colors.glassPillBorder,
        animationSpec = tween(220),
        label = "glassSheetBorder"
    )
    val rim = Brush.verticalGradient(
        0f to colors.glassPillHighlight.copy(alpha = if (colors.isDark) 0.38f else 0.95f),
        0.2f to border,
        1f to border
    )
    this
        .shadow(
            elevation = 12.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.56f else 0.11f),
            spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.65f else 0.18f)
        )
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            onDrawWithContent {
                clipPath(path) { this@onDrawWithContent.drawContent() }
            }
        }
        .background(bg, shape)
        .border(1.dp, rim, shape)
}

@Composable
fun Modifier.frostedBackdrop(enabled: Boolean, radius: Dp): Modifier {
    val view = LocalView.current
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !view.isHardwareAccelerated ||
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    ) return this
    val pixels = with(LocalDensity.current) { radius.toPx() }
    val blur = remember(pixels) {
        RenderEffect.createBlurEffect(pixels, pixels, Shader.TileMode.CLAMP).asComposeRenderEffect()
    }
    return graphicsLayer {
        renderEffect = blur
    }
}

/**
 * Active tab / item lens inside floating capsules and site pickers.
 */
fun Modifier.glassActiveLens(
    shape: Shape = CircleShape
): Modifier = composed {
    val colors = EcoSenseTheme.colors
    this
        .clip(shape)
        .background(colors.activeLens, shape)
        .topSpecularHighlight(colors.activeLensHighlight)
}

private fun Modifier.topSpecularHighlight(highlightColor: Color): Modifier =
    this.drawWithContent {
        drawContent()
        val strokePx = 1.dp.toPx()
        drawLine(
            color = highlightColor,
            start = Offset(x = strokePx, y = strokePx * 0.5f),
            end = Offset(x = size.width - strokePx, y = strokePx * 0.5f),
            strokeWidth = strokePx
        )
    }

/**
 * Dedicated backdrop layer beneath crisp foreground content.
 * On API 31+ hardware-accelerated devices (excluding Robolectric), applies RenderEffect blur
 * ONLY to the backdrop layer itself so foreground text and controls stay razor-sharp.
 */
@Composable
fun BackdropBlurSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    blurRadius: Dp = 10.dp,
    backdropColor: Color = EcoSenseTheme.colors.glassPillBg,
    content: @Composable BoxScope.() -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val canApplyRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        view.isHardwareAccelerated &&
        !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    Box(modifier = modifier.clip(shape)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (canApplyRenderEffect) {
                        val radiusPx = with(density) { blurRadius.toPx().coerceAtLeast(1f) }
                        Modifier.graphicsLayer {
                            renderEffect = RenderEffect.createBlurEffect(
                                radiusPx,
                                radiusPx,
                                Shader.TileMode.CLAMP
                            ).asComposeRenderEffect()
                        }
                    } else {
                        Modifier
                    }
                )
                .background(backdropColor, shape)
        )
        content()
    }
}
