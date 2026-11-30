package com.ecosense.app.feature.monitor

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import com.ecosense.app.core.model.PollutionType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

internal const val DEMO_WIDTH = 720f
internal const val DEMO_HEIGHT = 405f
internal const val DEMO_ASPECT = DEMO_WIDTH / DEMO_HEIGHT

private const val TAU = 6.2831855f
private val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 7f))
private val backgroundGrid by lazy {
    Path().apply {
        for (x in 24..696 step 24) {
            moveTo(x.toFloat(), 18f)
            lineTo(x.toFloat(), 387f)
        }
        for (y in 24..384 step 24) {
            moveTo(18f, y.toFloat())
            lineTo(702f, y.toFloat())
        }
    }
}

internal data class DemoPalette(
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val metal: Color,
    val ink: Color,
    val accent: Color,
    val secondary: Color
)

internal fun demoPalette(type: PollutionType, dark: Boolean): DemoPalette {
    val accent = when (type) {
        PollutionType.NOISE -> if (dark) Color(0xFF70E1D4) else Color(0xFF087F79)
        PollutionType.LIGHT -> if (dark) Color(0xFFFFC679) else Color(0xFFA86413)
        PollutionType.VIBRATION -> if (dark) Color(0xFF88D6F7) else Color(0xFF196E93)
        PollutionType.THERMAL -> if (dark) Color(0xFFFFA068) else Color(0xFFC14D29)
        PollutionType.ELECTROMAGNETIC -> if (dark) Color(0xFF72E6E3) else Color(0xFF00808C)
    }
    val secondary = when (type) {
        PollutionType.LIGHT -> if (dark) Color(0xFFE3A3BC) else Color(0xFF944B6C)
        PollutionType.THERMAL -> if (dark) Color(0xFF77C7F6) else Color(0xFF2577AB)
        PollutionType.ELECTROMAGNETIC -> if (dark) Color(0xFFC5A5FF) else Color(0xFF7448AA)
        else -> accent
    }
    return if (dark) {
        DemoPalette(Color(0xFF16222B), Color(0xFF0A1017), Color(0xFF3B4A55), Color(0xFFCFDEE6), accent, secondary)
    } else {
        DemoPalette(Color(0xFFF6F9FB), Color(0xFFDCE6EB), Color(0xFF9FABB5), Color(0xFF243D4B), accent, secondary)
    }
}

internal fun DrawScope.drawPollutionDemo(
    type: PollutionType,
    phase: Float,
    amount: Float,
    palette: DemoPalette
) {
    val uniformScale = minOf(size.width / DEMO_WIDTH, size.height / DEMO_HEIGHT)
    if (uniformScale <= 0f || !uniformScale.isFinite()) return
    val x = (size.width - DEMO_WIDTH * uniformScale) / 2f
    val y = (size.height - DEMO_HEIGHT * uniformScale) / 2f
    drawRect(palette.backgroundBottom)
    withTransform({
        translate(x, y)
        scale(uniformScale, uniformScale, pivot = Offset.Zero)
    }) {
        // Both axes and the line weights use the same authored units.
        clipRect(0f, 0f, DEMO_WIDTH, DEMO_HEIGHT) {
            drawDemoBackground(palette)
            when (type) {
                PollutionType.NOISE -> drawNoiseScene(phase, amount, palette)
                PollutionType.LIGHT -> drawLightScene(phase, amount, palette)
                PollutionType.VIBRATION -> drawVibrationScene(phase, amount, palette)
                PollutionType.THERMAL -> drawThermalScene(phase, amount, palette)
                PollutionType.ELECTROMAGNETIC -> drawFieldScene(phase, amount, palette)
            }
        }
    }
}

private fun DrawScope.drawDemoBackground(p: DemoPalette) {
    drawRect(
        Brush.linearGradient(listOf(p.backgroundTop, p.backgroundBottom), Offset(58f, 0f), Offset(663f, 405f)),
        size = Size(DEMO_WIDTH, DEMO_HEIGHT)
    )
    glow(Offset(344f, 171f), 340f, p.accent, 0.085f)
    drawPath(backgroundGrid, p.ink.copy(alpha = 0.065f), style = Stroke(0.8f))
    drawRoundRect(p.ink.copy(alpha = 0.105f), Offset(14f, 14f), Size(692f, 377f), CornerRadius(14f), style = Stroke(1f))
}

private fun DrawScope.drawNoiseScene(phase: Float, amount: Float, p: DemoPalette) {
    val strength = 0.15f + 0.85f * amount
    val source = Offset(176f, 164f)
    val receiver = Offset(588f, 164f)
    val response = sin(TAU * (phase * 4f - 0.26f))
    drawLine(p.ink.copy(alpha = 0.22f), Offset(44f, source.y), Offset(672f, source.y), 1f, pathEffect = dash)
    glow(source, 152f, p.accent, 0.24f * strength)
    clipRect(36f, 32f, 696f, 272f) {
        for (index in 0 until 7) {
            val travel = (phase + index / 7f) % 1f
            val radius = 17f + travel * 525f
            val fade = minOf(travel * 12f, 1f) * (1f - travel) * (0.32f + strength * 0.68f)
            val bounds = Size(radius * 2f, radius * 2f)
            val from = source - Offset(radius, radius)
            drawArc(p.accent.copy(alpha = fade * 0.18f), -48f, 96f, false, from, bounds, style = stroke(12f))
            drawArc(p.accent.copy(alpha = fade), -48f, 96f, false, from, bounds, style = stroke(2.35f))
        }
    }

    plate(p, Offset(57f, 75f), Size(117f, 177f), 20f)
    val woofer = Offset(115f, 181f)
    drawCircle(p.backgroundBottom, 42f, woofer)
    drawCircle(p.ink.copy(alpha = 0.43f), 39f, woofer, style = Stroke(2.6f))
    drawCircle(
        Brush.radialGradient(listOf(p.ink.copy(alpha = 0.23f), p.backgroundBottom), woofer - Offset(9f, 10f), 34f),
        radius = 33f, center = woofer
    )
    drawCircle(p.accent.copy(alpha = (0.20f + strength * 0.37f) * (0.74f + 0.26f * abs(response))), 18f, woofer)
    drawCircle(p.ink.copy(alpha = 0.48f), 10f, Offset(115f, 113f), style = Stroke(2f))
    drawCircle(p.backgroundBottom, 5.5f, Offset(115f, 113f))
    drawRoundRect(p.accent.copy(alpha = strength * 0.85f), Offset(166f, 145f), Size(9f, 38f), CornerRadius(4f))
    screw(75f, 92f, p)
    screw(156f, 92f, p)
    screw(75f, 235f, p)
    screw(156f, 235f, p)

    plate(p, Offset(553f, 124f), Size(70f, 81f), 16f)
    glow(receiver, 42f, p.accent, (0.16f + 0.22f * abs(response)) * strength)
    drawCircle(p.ink.copy(alpha = 0.31f), 20f, receiver, style = Stroke(1.8f))
    drawCircle(p.accent, 5f + 5f * strength * abs(response), receiver)
    drawLine(p.ink.copy(alpha = 0.29f), Offset(588f, 209f), Offset(588f, 280f), 1.25f, pathEffect = dash)

    plate(p, Offset(50f, 282f), Size(620f, 79f), 14f)
    drawLine(p.ink.copy(alpha = 0.30f), Offset(67f, 321f), Offset(650f, 321f), 1f, pathEffect = dash)
    fun signal(t: Float): Offset {
        val amplitude = (5f + strength * 21f) * (0.74f + 0.26f * cos(TAU * (t * 1.7f + phase)))
        return Offset(68f + 580f * t, 321f - amplitude * sin(TAU * (t * 8f - phase * 4f)))
    }
    val trace = samplePath(155, ::signal)
    drawPath(trace, p.accent.copy(alpha = 0.15f), style = stroke(9f))
    drawPath(trace, p.accent, style = stroke(2.2f))
    drawCircle(p.accent, 3.4f, signal(1f))
}

private fun DrawScope.drawLightScene(phase: Float, shield: Float, p: DemoPalette) {
    val ground = 319f
    val lamp = Offset(232f, 106f)
    val left = 103f + shield * 66f
    val right = 672f - shield * 279f
    val exposure = ((right - 493f) / 157f).coerceIn(0f, 1f)
    drawRect(p.ink.copy(alpha = 0.075f), Offset(33f, ground), Size(654f, 58f))
    for (x in 58..678 step 44) {
        drawLine(p.ink.copy(alpha = 0.10f), Offset(x.toFloat(), ground), Offset(x - 27f, 373f), 1f)
    }
    drawLine(p.ink.copy(alpha = 0.46f), Offset(38f, ground), Offset(682f, ground), 1.5f)

    val beam = polygon(lamp, Offset(left, ground), Offset(right, ground))
    drawPath(beam, Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.64f), p.accent.copy(alpha = 0.09f)), 96f, ground))
    val preferredArea = polygon(lamp, Offset(left + 24f, ground), Offset(left + (right - left) * 0.62f, ground))
    drawPath(preferredArea, Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.23f), p.accent.copy(alpha = 0.03f)), 108f, ground))
    drawLine(p.accent.copy(alpha = 0.57f), lamp, Offset(left, ground), 1.45f)
    drawLine(p.accent.copy(alpha = 0.52f), lamp, Offset(right, ground), 1.45f)
    glow(Offset((left + right) * 0.5f, ground), (right - left) * 0.42f, p.accent, 0.16f)
    drawOval(
        p.accent.copy(alpha = 0.22f), Offset(left, ground - 8f), Size(right - left, 16f)
    )
    drawPath(
        polygon(lamp - Offset(0f, 5f), Offset(458f, 55f), Offset(590f, 84f)),
        Brush.horizontalGradient(listOf(p.secondary.copy(alpha = 0.27f * (1f - shield)), Color.Transparent), 230f, 590f)
    )

    for (index in 0 until 20) {
        val t = (phase + index * 0.091f) % 1f
        val lane = (index * 17 % 31) / 31f
        val end = Offset(left + (right - left) * lane, ground)
        val alpha = 0.70f * sin(PI.toFloat() * t)
        drawCircle(p.accent.copy(alpha = alpha), if (index % 3 == 0) 2.5f else 1.6f, lamp + (end - lamp) * t)
    }
    val column = Path().apply {
        moveTo(119f, ground - 1f)
        lineTo(119f, 113f)
        quadraticTo(119f, 90f, 144f, 90f)
        lineTo(221f, 90f)
    }
    drawPath(column, p.ink.copy(alpha = 0.60f), style = stroke(9f))
    drawPath(column, p.metal, style = stroke(3.5f))
    plate(p, Offset(197f, 80f), Size(70f, 26f), 8f)
    drawRoundRect(p.accent, Offset(210f, 101f), Size(43f, 7f), CornerRadius(3.5f))
    glow(lamp, 42f, p.accent, 0.35f)

    plate(p, Offset(492f, 141f), Size(147f, 176f), 9f)
    drawLine(p.ink.copy(alpha = 0.36f), Offset(482f, 140f), Offset(649f, 140f), 3f)
    drawRoundRect(p.backgroundBottom, Offset(521f, 177f), Size(88f, 79f), CornerRadius(7f))
    drawRoundRect(p.secondary.copy(alpha = 0.25f + exposure * 0.48f), Offset(526f, 182f), Size(78f, 69f), CornerRadius(4f))
    glow(Offset(568f, 218f), 76f, p.secondary, exposure * 0.53f)
    drawRoundRect(p.ink.copy(alpha = 0.56f), Offset(521f, 177f), Size(88f, 79f), CornerRadius(7f), style = Stroke(2.1f))
    drawLine(p.ink.copy(alpha = 0.50f), Offset(565f, 182f), Offset(565f, 251f), 2f)
    drawLine(p.ink.copy(alpha = 0.50f), Offset(525f, 215f), Offset(605f, 215f), 2f)
    repeat(4) { index ->
        val y = 273f + index * 8f
        drawLine(p.ink.copy(alpha = 0.16f), Offset(508f, y), Offset(623f, y), 1f)
    }
}

private fun DrawScope.drawVibrationScene(phase: Float, amount: Float, p: DemoPalette) {
    val strength = 0.14f + 0.86f * amount
    fun groundY(x: Float, depth: Float): Float {
        val distance = ((x - 166f) / 490f).coerceAtLeast(0f)
        val wave = sin(TAU * (3.8f * distance - phase * 4f + depth * 0.006f))
        return 258f + depth + wave * exp(-3.25f * distance - depth * 0.011f) * (2f + strength * 17f)
    }
    val surface = samplePath(116) { t -> Offset(42f + 636f * t, groundY(42f + 636f * t, 0f)) }
    val soil = Path().apply {
        addPath(surface)
        lineTo(678f, 374f)
        lineTo(42f, 374f)
        close()
    }
    drawPath(soil, Brush.verticalGradient(listOf(p.metal.copy(alpha = 0.50f), p.metal.copy(alpha = 0.08f)), 235f, 375f))
    clipRect(42f, 237f, 679f, 374f) {
        listOf(23f, 48f, 75f, 101f).forEachIndexed { index, depth ->
            val layer = samplePath(116) { t -> Offset(42f + 636f * t, groundY(42f + 636f * t, depth)) }
            drawPath(layer, p.accent.copy(alpha = 0.32f - index * 0.053f), style = stroke(if (index == 0) 2.8f else 1.4f))
        }
        for (index in 0 until 30) {
            val position = Offset(49f + (index * 83 % 617), 277f + (index * 19 % 88))
            drawLine(p.ink.copy(alpha = 0.13f), position, position + Offset(9f, -5f), 1.5f)
        }
    }
    drawPath(surface, p.accent.copy(alpha = 0.20f), style = stroke(10f))
    drawPath(surface, p.ink.copy(alpha = 0.67f), style = stroke(2.1f))

    val displacement = sin(TAU * phase * 4f) * 14f * strength
    val top = 76f + displacement
    plate(p, Offset(65f, top), Size(193f, 112f), 18f)
    for (index in 0..4) {
        val x = 85f + index * 11f
        drawRoundRect(p.backgroundBottom.copy(alpha = 0.92f), Offset(x, top + 28f), Size(5f, 43f), CornerRadius(2.5f))
    }
    val driver = Offset(194f, top + 58f)
    drawCircle(p.backgroundBottom, 31f, driver)
    drawCircle(p.accent.copy(alpha = 0.55f), 26f, driver, style = Stroke(2f))
    val rotor = driver + Offset(cos(TAU * phase * 4f), sin(TAU * phase * 4f)) * 16f
    drawLine(p.accent, driver, rotor, 2.8f, cap = StrokeCap.Round)
    drawCircle(p.accent, 4.4f, rotor)
    screw(242f, top + 16f, p)
    screw(242f, top + 96f, p)
    val footing = groundY(160f, 0f) - 16f
    spring(104f, top + 111f, footing + 2f, p)
    spring(219f, top + 111f, footing + 2f, p)
    plate(p, Offset(78f, footing), Size(168f, 16f), 5f)

    val sensorGround = groundY(558f, 0f)
    plate(p, Offset(500f, sensorGround - 69f), Size(124f, 65f), 13f)
    drawRoundRect(p.backgroundBottom, Offset(512f, sensorGround - 59f), Size(100f, 43f), CornerRadius(7f))
    val signal = samplePath(55) { t ->
        Offset(520f + t * 83f, sensorGround - 38f - strength * 9f * sin(TAU * (2.5f * t - 4f * phase)))
    }
    drawPath(signal, p.accent, style = stroke(1.9f))
    drawLine(p.accent.copy(alpha = 0.54f), Offset(562f, sensorGround), Offset(562f, sensorGround + 64f), 1.3f, pathEffect = dash)
}

private fun DrawScope.drawThermalScene(phase: Float, amount: Float, p: DemoPalette) {
    val heat = 0.12f + 0.88f * amount
    val mid = 345f
    val rise = 139f + heat * 95f
    plate(p, Offset(61f, 48f), Size(561f, 306f), 20f)
    clipRect(77f, 62f, 605f, 337f) {
        drawRect(p.backgroundTop, Offset(76f, 61f), Size(530f, 277f))
        glow(Offset(mid, 278f), 214f, p.accent, 0.57f * heat)
        glow(Offset(104f, 124f), 174f, p.secondary, 0.18f)
        glow(Offset(572f, 122f), 174f, p.secondary, 0.18f)
        for (band in 0..4) {
            val halfWidth = 34f + band * 19f
            val plume = Path().apply {
                for (step in 0..32) {
                    val t = step / 32f
                    val x = mid + 21f * t * sin(TAU * (phase - t)) - halfWidth * t * heat
                    val y = 296f - t * rise
                    if (step == 0) moveTo(x - 13f, y) else lineTo(x - 13f, y)
                }
                for (step in 32 downTo 0) {
                    val t = step / 32f
                    val x = mid + 21f * t * sin(TAU * (phase - t)) + halfWidth * t * heat
                    lineTo(x + 13f, 296f - t * rise)
                }
                close()
            }
            drawPath(
                plume,
                Brush.verticalGradient(
                    listOf(p.accent.copy(alpha = 0f), p.accent.copy(alpha = 0.14f * heat), p.accent.copy(alpha = 0.21f * heat)),
                    296f - rise, 296f
                )
            )
        }

        for (side in listOf(-1f, 1f)) {
            for (lane in 0..2) {
                val radius = 96f + lane * 22f
                val height = 71f + lane * 15f + 13f * heat
                fun particle(t: Float): Offset {
                    val turn = TAU * t
                    return Offset(mid + side * (16f + radius * (1f - cos(turn))), 194f - height * sin(turn))
                }
                val current = samplePath(74, ::particle)
                drawPath(current, p.secondary.copy(alpha = 0.32f - lane * 0.056f), style = stroke(1.35f))
                repeat(5) { index ->
                    val t = (phase + index / 5f + lane * 0.07f) % 1f
                    val warmth = ((cos(TAU * (t - 0.015f)) + 0.15f) / 1.15f).coerceIn(0f, 1f)
                    val color = lerp(p.secondary, p.accent, warmth)
                    val position = particle(t)
                    drawCircle(color.copy(alpha = 0.24f * heat), 6f, position)
                    drawCircle(color.copy(alpha = 0.45f + heat * 0.45f), 2.6f, position)
                }
            }
        }
        drawLine(p.ink.copy(alpha = 0.30f), Offset(82f, 320f), Offset(601f, 320f), 1f)
    }
    plate(p, Offset(270f, 297f), Size(149f, 38f), 10f)
    for (index in 0..8) {
        val start = Offset(284f + index * 14.8f, 306f)
        drawLine(p.accent.copy(alpha = 0.45f + heat * 0.51f), start, start + Offset(6f, 19f), 3.8f, cap = StrokeCap.Round)
    }
    drawRoundRect(
        Brush.verticalGradient(listOf(p.accent, p.accent.copy(alpha = 0.17f), p.secondary), 95f, 309f),
        Offset(647f, 95f), Size(13f, 214f), CornerRadius(6.5f)
    )
    repeat(7) { index ->
        val y = 99f + index * 34.4f
        drawLine(p.ink.copy(alpha = 0.40f), Offset(664f, y), Offset(675f, y), 1.2f)
    }
    val marker = 301f - heat * 195f
    drawPath(polygon(Offset(640f, marker), Offset(630f, marker - 5f), Offset(630f, marker + 5f)), p.ink)
}

private fun DrawScope.drawFieldScene(phase: Float, amount: Float, p: DemoPalette) {
    val strength = 0.17f + 0.83f * amount
    val start = Offset(103f, 236f)
    val end = Offset(636f, 183f)
    val axis = end - start
    val electric = Offset(0f, -117f)
    val magnetic = Offset(41f, 64f)
    fun onAxis(t: Float) = start + axis * t
    fun wave(t: Float) = strength * sin(TAU * (2.8f * t - phase))
    for ((vector, color) in listOf(magnetic to p.secondary, electric to p.accent)) {
        val plane = polygon(start - vector, end - vector, end + vector, start + vector)
        drawPath(plane, color.copy(alpha = 0.072f))
        drawPath(plane, color.copy(alpha = 0.27f), style = stroke(1.1f))
        for (index in 1..11) {
            val point = onAxis(index / 12f)
            drawLine(color.copy(alpha = 0.18f), point - vector, point + vector, 1f)
        }
        drawLine(color.copy(alpha = 0.17f), start - vector * 0.5f, end - vector * 0.5f, 1f, pathEffect = dash)
        drawLine(color.copy(alpha = 0.17f), start + vector * 0.5f, end + vector * 0.5f, 1f, pathEffect = dash)
        for (index in 0..23) {
            val t = index / 23f
            val sample = onAxis(t)
            val tip = sample + vector * wave(t)
            drawLine(color.copy(alpha = 0.42f), sample, tip, 1.35f, cap = StrokeCap.Round)
            drawCircle(color.copy(alpha = 0.61f), 1.7f, tip)
        }
        val trace = samplePath(155) { t -> onAxis(t) + vector * wave(t) }
        val fill = Path().apply {
            addPath(trace)
            lineTo(end.x, end.y)
            lineTo(start.x, start.y)
            close()
        }
        drawPath(fill, color.copy(alpha = 0.125f))
        drawPath(trace, color.copy(alpha = 0.22f), style = stroke(9f))
        drawPath(trace, color, style = stroke(2.9f))
    }
    val arrow = end + Offset(38f, -3.8f)
    drawLine(p.ink.copy(alpha = 0.63f), start, arrow, 1.4f)
    drawPath(polygon(arrow, arrow - Offset(13f, -6f), arrow - Offset(14f, 4f)), p.ink)
    plate(p, Offset(58f, 151f), Size(40f, 159f), 14f)
    drawLine(p.ink.copy(alpha = 0.50f), Offset(78f, 174f), Offset(78f, 288f), 3f, cap = StrokeCap.Round)
    drawCircle(p.accent, 7f, Offset(78f, 235f))
    glow(Offset(78f, 235f), 47f, p.accent, 0.32f * strength)
}

private fun DrawScope.plate(p: DemoPalette, at: Offset, bounds: Size, radius: Float) {
    val corners = CornerRadius(radius)
    drawRoundRect(Color.Black.copy(alpha = 0.13f), at + Offset(0f, 4f), bounds, corners)
    drawRoundRect(
        Brush.linearGradient(listOf(p.backgroundTop, p.metal, p.backgroundBottom), at, at + Offset(bounds.width, bounds.height)),
        at, bounds, corners
    )
    drawRoundRect(p.ink.copy(alpha = 0.37f), at, bounds, corners, style = Stroke(1.65f))
}

private fun DrawScope.spring(x: Float, top: Float, bottom: Float, p: DemoPalette) {
    val coil = Path().apply {
        moveTo(x, top)
        for (index in 1..10) {
            lineTo(x + if (index % 2 == 0) 8f else -8f, top + (bottom - top) * index / 11f)
        }
        lineTo(x, bottom)
    }
    drawPath(coil, p.backgroundBottom, style = stroke(6f))
    drawPath(coil, p.accent.copy(alpha = 0.89f), style = stroke(2.45f))
}

private fun DrawScope.screw(x: Float, y: Float, p: DemoPalette) {
    val center = Offset(x, y)
    drawCircle(p.backgroundBottom, 4.1f, center)
    drawCircle(p.ink.copy(alpha = 0.40f), 3.6f, center, style = Stroke(1f))
    drawLine(p.ink.copy(alpha = 0.56f), center - Offset(1.8f, 0.6f), center + Offset(1.8f, 0.6f), 0.95f)
}

private fun DrawScope.glow(center: Offset, radius: Float, color: Color, alpha: Float) {
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center, radius),
        radius = radius,
        center = center
    )
}

private fun stroke(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun samplePath(segments: Int, point: (Float) -> Offset): Path = Path().apply {
    val start = point(0f)
    moveTo(start.x, start.y)
    for (index in 1..segments) {
        val next = point(index.toFloat() / segments)
        lineTo(next.x, next.y)
    }
}

private fun polygon(a: Offset, b: Offset, c: Offset, d: Offset? = null): Path = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    if (d != null) lineTo(d.x, d.y)
    close()
}
