package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import kotlin.math.ln
import kotlin.math.sqrt

@Composable
internal fun SimulationVisuals(lab: TeachingSimulation, result: SimulationResult) {
    val colors = EcoSenseTheme.colors
    val afterColor = if (colors.isDark) Color(0xff62dac4) else Color(0xff007d70)
    val curve = result.curve
    Text("${curve.xLabel}与${curve.yLabel}", color = colors.text, style = EcoSenseTypography.stationCapsule)
    Text(if (curve.paired) "实线 · ${lab.beforeLabel}　虚线 · ${lab.afterLabel}" else "圆点 · ${lab.beforeLabel}　方点 · ${lab.afterLabel}",
        color = colors.muted, style = EcoSenseTypography.labelXs)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.height(151.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("${simulationNumber(curve.highY)} ${curve.yUnit}", color = colors.muted, style = EcoSenseTypography.labelXs)
            Text("0 ${curve.yUnit}", color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(151.dp).testTag("simulation_curve")) {
                val inset = 5.dp.toPx()
                val width = (size.width - 2 * inset).coerceAtLeast(1f)
                val height = (size.height - 2 * inset).coerceAtLeast(1f)
                fun x(value: Double) = inset + width * ((value - curve.firstX) / (curve.lastX - curve.firstX)).toFloat()
                fun y(value: Double) = inset + height * (1 - value / curve.highY).toFloat()
                repeat(4) { row ->
                    val gridY = inset + height * row / 3
                    drawLine(colors.divider, Offset(inset, gridY), Offset(inset + width, gridY))
                }
                fun series(after: Boolean) {
                    var connected = false
                    val path = Path()
                    curve.samples.forEach { sample ->
                        val value = if (after) sample.after else sample.before
                        if (value == null) connected = false
                        else {
                            if (connected) path.lineTo(x(sample.x), y(value)) else path.moveTo(x(sample.x), y(value))
                            connected = true
                        }
                    }
                    val dash = if (after) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
                    drawPath(path, if (after) afterColor else colors.chartStroke,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
                }
                series(false)
                if (curve.paired) series(true)
                curve.markers.forEach { marker ->
                    val position = Offset(x(marker.x), y(marker.y))
                    if (marker.after) {
                        val edge = 7.dp.toPx()
                        drawRect(afterColor, position - Offset(edge / 2, edge / 2), Size(edge, edge),
                            style = Stroke(1.5.dp.toPx()))
                    } else drawCircle(colors.chartStroke, 3.dp.toPx(), position)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${simulationNumber(curve.firstX)} ${curve.xUnit}", color = colors.muted, style = EcoSenseTypography.labelXs)
                Text("${simulationNumber(curve.lastX)} ${curve.xUnit}", color = colors.muted, style = EcoSenseTypography.labelXs)
            }
        }
    }

    val sceneTitle = when (result.scene) {
        is SimulationScene.Light -> "直射光分布 · 圆点为目标点，方点为非目标点"
        is SimulationScene.Vibration -> "支座与受力方向示意"
        is SimulationScene.Thermal -> "热流方向示意 · A 面在左，B 面在右"
        is SimulationScene.Radio -> "测点与屏蔽位置示意"
    }
    Text(sceneTitle, color = colors.muted, style = EcoSenseTypography.labelXs)
    Canvas(Modifier.fillMaxWidth().height(126.dp).clip(RoundedCornerShape(15.dp)).background(colors.track)
        .testTag("simulation_scene")) {
        val panel = Size(size.width / 2, size.height)
        repeat(2) { index ->
            val after = index == 1
            val ink = if (after) afterColor else colors.chartStroke
            translate(left = panel.width * index) {
                clipRect(right = panel.width, bottom = panel.height) {
                    when (val scene = result.scene) {
                        is SimulationScene.Light -> drawIlluminancePanel(panel, scene, curve, after, ink, colors.muted)
                        is SimulationScene.Vibration -> drawSupportPanel(panel, scene, after, ink, colors.muted)
                        is SimulationScene.Thermal -> drawSlabPanel(panel, scene, after, ink)
                        is SimulationScene.Radio -> drawRadioPanel(panel, scene, after, ink, colors.muted)
                    }
                }
            }
        }
        drawLine(colors.divider, Offset(panel.width, 0f), Offset(panel.width, panel.height), 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(lab.beforeLabel, Modifier.weight(1f), color = colors.muted, style = EcoSenseTypography.labelXs,
            textAlign = TextAlign.Center)
        Text(lab.afterLabel, Modifier.weight(1f), color = afterColor, style = EcoSenseTypography.labelXs,
            textAlign = TextAlign.Center)
    }
}

private fun DrawScope.drawIlluminancePanel(
    panel: Size, scene: SimulationScene.Light, curve: SimulationCurve, after: Boolean, ink: Color, grid: Color
) {
    val ground = panel.height * 0.79f
    val center = panel.width / 2
    val scale = minOf(panel.width * 0.88 / (curve.lastX - curve.firstX), panel.height * 0.57 / scene.heightM).toFloat()
    fun x(meters: Double) = center + meters.toFloat() * scale
    val lamp = Offset(center, ground - scene.heightM.toFloat() * scale)
    drawLine(grid.copy(alpha = 0.4f), Offset(x(curve.firstX), ground), Offset(x(curve.lastX), ground), 1.dp.toPx())
    curve.samples.zipWithNext().forEach { (current, next) ->
        val intensity = if (after) current.after ?: 0.0 else current.before
        if (intensity <= 0.0) return@forEach
        val alpha = sqrt(intensity / curve.highY).toFloat()
        val ray = Path().apply {
            moveTo(lamp.x, lamp.y)
            lineTo(x(current.x), ground)
            lineTo(x(next.x), ground)
            close()
        }
        drawPath(ray, ink.copy(alpha = 0.47f * alpha))
        drawLine(ink.copy(alpha = alpha), Offset(x(current.x), ground), Offset(x(next.x), ground), 2.dp.toPx())
    }
    drawCircle(ink, 3.5.dp.toPx(), lamp)
    drawCircle(grid, 2.8.dp.toPx(), Offset(x(scene.targetM), ground))
    val edge = 5.dp.toPx()
    drawRect(grid, Offset(x(scene.strayM) - edge / 2, ground - edge / 2), Size(edge, edge))
}

private fun DrawScope.drawSupportPanel(panel: Size, scene: SimulationScene.Vibration, after: Boolean, ink: Color, grid: Color) {
    val center = panel.width / 2
    val upper = panel.height * 0.36f
    val bodyFloor = panel.height * 0.56f
    val floor = panel.height * 0.76f
    val block = Size(panel.width * 0.34f, bodyFloor - upper)
    drawRoundRect(ink.copy(alpha = 0.25f), Offset(center - block.width / 2, upper), block, CornerRadius(5.dp.toPx()))
    drawLine(grid, Offset(panel.width * 0.2f, floor), Offset(panel.width * 0.8f, floor), 1.5.dp.toPx())
    if (after) {
        val spring = Path().apply {
            moveTo(center, bodyFloor)
            for (bend in 1..7) lineTo(center + (if (bend % 2 == 0) -1 else 1) * 5.dp.toPx(),
                bodyFloor + (floor - bodyFloor) * bend / 8)
            lineTo(center, floor)
        }
        drawPath(spring, ink, style = Stroke(1.6.dp.toPx()))
    } else drawLine(ink, Offset(center, bodyFloor), Offset(center, floor), 4.dp.toPx())
    val transmitted = if (after) scene.transmission else 1.0
    transmitted?.let {
        val amount = (it / (1 + it)).toFloat()
        drawFlowArrow(ink, Offset(center, floor + 3.dp.toPx()), Offset(center, floor + panel.height * amount * 0.2f + 3.dp.toPx()))
    }
}

private fun DrawScope.drawSlabPanel(panel: Size, scene: SimulationScene.Thermal, after: Boolean, ink: Color) {
    val center = panel.width / 2
    val middle = panel.height / 2
    val thickness = if (after) scene.thicknessAfterCm else scene.thicknessBeforeCm
    val width = panel.width * (0.14f + 0.36f * (thickness / maxOf(scene.thicknessAfterCm, scene.thicknessBeforeCm)).toFloat())
    val top = panel.height * 0.22f
    val slab = Size(width, panel.height * 0.56f)
    drawRoundRect(ink.copy(alpha = 0.18f), Offset(center - width / 2, top), slab, CornerRadius(4.dp.toPx()))
    if (scene.direction != 0) {
        val start = Offset(center - scene.direction * panel.width * 0.36f, middle)
        val end = Offset(center + scene.direction * panel.width * 0.36f, middle)
        drawFlowArrow(ink, start, end)
    }
}

private fun DrawScope.drawRadioPanel(panel: Size, scene: SimulationScene.Radio, after: Boolean, ink: Color, grid: Color) {
    val antenna = Offset(panel.width * 0.16f, panel.height * 0.53f)
    val projectedDistance = (ln(1 + scene.distanceM) / ln(501.0)).toFloat()
    val receiver = Offset(panel.width * (0.64f + 0.24f * projectedDistance), antenna.y)
    val shield = (antenna.x + receiver.x) / 2
    drawLine(grid, Offset(antenna.x, antenna.y + 17.dp.toPx()), Offset(antenna.x, antenna.y - 17.dp.toPx()), 2.dp.toPx())
    if (after && scene.shieldingDb > 0) {
        drawLine(grid, Offset(shield, antenna.y - panel.height * 0.28f), Offset(shield, antenna.y + panel.height * 0.28f), 2.5.dp.toPx())
    }
    for (ring in 1..6) {
        val radius = (receiver.x - antenna.x) * ring / 7
        val alpha = if (after && antenna.x + radius > shield) sqrt(scene.transmission).toFloat() else 1f
        drawArc(ink.copy(alpha = alpha * 0.8f), -31f, 62f, false, antenna - Offset(radius, radius),
            Size(radius * 2, radius * 2), style = Stroke(1.5.dp.toPx()))
    }
    drawCircle(ink, 3.dp.toPx(), receiver)
}

private fun DrawScope.drawFlowArrow(color: Color, start: Offset, end: Offset) {
    val length = (end - start).getDistance()
    if (length <= 0.01f) return
    val forward = (end - start) / length
    val wing = Offset(-forward.y, forward.x) * minOf(3.dp.toPx(), length / 3)
    val base = end - forward * minOf(5.dp.toPx(), length / 2)
    drawLine(color, start, end, 1.7.dp.toPx(), StrokeCap.Round)
    drawLine(color, end, base + wing, 1.7.dp.toPx(), StrokeCap.Round)
    drawLine(color, end, base - wing, 1.7.dp.toPx(), StrokeCap.Round)
}
