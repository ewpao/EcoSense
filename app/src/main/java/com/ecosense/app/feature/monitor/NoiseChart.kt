package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoiseChart(
    chartMode: ChartMode,
    trendSeries: List<Double>,
    waveformPreview: List<Float>,
    supportsWaveform: Boolean,
    isMonitoring: Boolean,
    limitValue: Double?,
    limitLabel: String?,
    onSelectMode: (ChartMode) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val showWave = supportsWaveform && chartMode == ChartMode.LIVE_WAVE

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (supportsWaveform) {
                Row(
                    Modifier.clip(CircleShape).background(colors.activeLens).padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ChartModePill("近期趋势", !showWave, "chart_mode_trend") { onSelectMode(ChartMode.TREND_24H) }
                    ChartModePill("实时波形", showWave, "chart_mode_wave") { onSelectMode(ChartMode.LIVE_WAVE) }
                }
            } else {
                Text("近期趋势", style = EcoSenseTypography.bodyMedium, color = colors.text)
            }
            if (!showWave && limitLabel != null) {
                Text(limitLabel, Modifier.align(Alignment.CenterVertically).padding(start = 4.dp),
                    style = EcoSenseTypography.tabularXs, color = colors.muted)
            }
        }

        if (showWave) {
            val waveform = waveformPreview.filter(Float::isFinite)
            if (!isMonitoring || waveform.isEmpty()) {
                ChartMessage(if (isMonitoring) "等待麦克风波形…" else "开始采集后显示实时波形")
            } else {
                LiveWaveform(waveform)
                Text("麦克风波形 · 相对振幅自动缩放", style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        } else {
            val readings = trendSeries.filter(Double::isFinite)
            if (readings.isEmpty()) {
                ChartMessage(if (isMonitoring) "等待首个采样读数…" else "暂无采样趋势")
            } else {
                val range = TrendRange(readings.min(), readings.max())
                SampleTrend(readings, range, limitValue)
                val count = readings.size
                val label = when {
                    count == 1 -> "单点读数"
                    limitValue != null && limitValue > range.high -> "$count 个采样点 · 参考线在图表上方"
                    limitValue != null && limitValue < range.low -> "$count 个采样点 · 参考线在图表下方"
                    else -> "$count 个采样点 · 按采样顺序"
                }
                Text(label, style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        }
    }
}

@Composable
private fun ChartMessage(text: String) {
    Box(Modifier.fillMaxWidth().height(108.dp), contentAlignment = Alignment.Center) {
        Text(text, style = EcoSenseTypography.labelXs, color = EcoSenseTheme.colors.muted)
    }
}

private class TrendRange(minimum: Double, maximum: Double) {
    private val padding = ((maximum - minimum).takeIf { it > 0 } ?: (abs(maximum) * 0.1).coerceAtLeast(1e-4)) * 0.14
    val low = minimum - padding
    val high = maximum + padding
}

@Composable
private fun SampleTrend(readings: List<Double>, range: TrendRange, limit: Double?) {
    val colors = EcoSenseTheme.colors
    Canvas(Modifier.fillMaxWidth().height(108.dp).testTag("monitor_trend_plot")) {
        val inset = 5.dp.toPx()
        val width = (size.width - 2 * inset).coerceAtLeast(0f)
        val height = (size.height - 2 * inset).coerceAtLeast(0f)
        fun y(value: Double) = inset + height * ((range.high - value) / (range.high - range.low)).toFloat()

        if (limit != null && limit in range.low..range.high) {
            val limitY = y(limit)
            drawLine(colors.text.copy(alpha = 0.36f), Offset(inset, limitY), Offset(inset + width, limitY),
                strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f))
        }
        if (readings.size == 1) {
            drawCircle(colors.chartStroke, 3.5.dp.toPx(), Offset(size.width / 2, y(readings.single())))
            return@Canvas
        }

        val line = Path()
        val fill = Path()
        readings.forEachIndexed { index, value ->
            val x = inset + width * index / readings.lastIndex
            val pointY = y(value)
            if (index == 0) {
                line.moveTo(x, pointY)
                fill.moveTo(x, pointY)
            } else {
                line.lineTo(x, pointY)
                fill.lineTo(x, pointY)
            }
        }
        fill.lineTo(inset + width, inset + height)
        fill.lineTo(inset, inset + height)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(colors.chartStroke.copy(alpha = 0.14f), Color.Transparent)))
        drawPath(line, colors.chartStroke, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(colors.chartStroke, 3.5.dp.toPx(), Offset(inset + width, y(readings.last())))
    }
}

@Composable
private fun LiveWaveform(samples: List<Float>) {
    val colors = EcoSenseTheme.colors
    val referencePeak = samples.maxOf { abs(it) }.coerceAtLeast(1f / 32_768)
    Canvas(Modifier.fillMaxWidth().height(108.dp).testTag("monitor_wave_plot")) {
        val midY = size.height / 2f
        drawLine(colors.divider, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.dp.toPx())
        val trace = Path()
        samples.forEachIndexed { index, sample ->
            val x = size.width * index / samples.lastIndex.coerceAtLeast(1)
            val y = midY - (sample / referencePeak) * (size.height * 0.42f)
            if (index == 0) trace.moveTo(x, y) else trace.lineTo(x, y)
        }
        if (samples.size > 1) {
            drawPath(trace, colors.chartStroke, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(colors.chartStroke, 2.dp.toPx(),
                Offset(size.width / 2, midY - samples.single() / referencePeak * size.height * 0.42f))
        }
    }
}

@Composable
private fun ChartModePill(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) colors.bg.copy(alpha = if (colors.isDark) 0.48f else 0.72f) else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp).testTag(tag)
    ) {
        Text(label, style = EcoSenseTypography.labelXs, color = if (selected) colors.text else colors.muted)
    }
}
