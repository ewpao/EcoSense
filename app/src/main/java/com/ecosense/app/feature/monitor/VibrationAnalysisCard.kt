package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.physics.VibrationWindow
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun VibrationAnalysisCard(window: VibrationWindow?, capturing: Boolean) {
    val colors = EcoSenseTheme.colors
    var frequencyMode by rememberSaveable { mutableStateOf(false) }
    var selectedAxis by rememberSaveable { mutableIntStateOf(0) }
    val spectrum = window?.spectrum
    val axis = "XYZ"[selectedAxis]
    Column(Modifier.fillMaxWidth().glassCard().padding(18.dp).testTag("vibration_analysis"),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("振动波形与频谱", style = EcoSenseTypography.stationCapsule, color = colors.text)
        if (window == null) {
            Text(if (capturing) "正在等待连续加速度样本…" else "开始采集后可查看三轴波形和主频。",
                style = EcoSenseTypography.bodyMedium, color = colors.muted)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("轴向波形", { frequencyMode = false }, primary = !frequencyMode,
                modifier = Modifier.testTag("vibration_waveform_tab"))
            GlassDialogButton("频谱", { frequencyMode = true }, primary = frequencyMode,
                modifier = Modifier.testTag("vibration_spectrum_tab"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..2).forEach { index ->
                GlassDialogButton("${"XYZ"[index]} 轴", { selectedAxis = index }, primary = selectedAxis == index)
            }
        }
        if (spectrum != null) {
            val peak = spectrum.peakHz
            val peakAxis = spectrum.peakAxis
            if (peak != null && peakAxis != null) {
                Text("主频 ${formatHz(peak)} Hz · ${"XYZ"[peakAxis]} 轴", style = EcoSenseTypography.bodyMedium,
                    color = colors.text, modifier = Modifier.testTag("vibration_peak"))
            }
            Text("实测采样率 ${formatHz(spectrum.sampleRateHz)} Hz · 频率分辨率 ${formatHz(spectrum.resolutionHz)} Hz",
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        window.unavailable?.let { Text(it, color = colors.muted, style = EcoSenseTypography.labelXs) }
        val values = if (frequencyMode) spectrum?.axes?.get(selectedAxis).orEmpty()
            else window.samples.map { it.axis(selectedAxis) }
        if (values.isEmpty()) return@Column
        val times = if (frequencyMode) emptyList() else window.samples.map { it.timeNanos }
        val span = if (frequencyMode) (values.size - 1) * requireNotNull(spectrum).resolutionHz
            else ((times.last() - times.first()).coerceAtLeast(0L)) / 1e9
        val bound = values.maxOf { abs(it) }.coerceAtLeast(0.000001)
        Text("$axis 轴 · ${if (frequencyMode) "幅值" else "线加速度"} (m/s²)",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(if (frequencyMode) "0 至 ${formatAxis(bound)}" else "−${formatAxis(bound)} 至 +${formatAxis(bound)}",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Canvas(Modifier.fillMaxWidth().height(132.dp).testTag(if (frequencyMode) "vibration_fft" else "vibration_wave")) {
            val inset = 6.dp.toPx()
            val w = (size.width - 2 * inset).coerceAtLeast(0f)
            val h = (size.height - 2 * inset).coerceAtLeast(0f)
            repeat(3) { index ->
                val y = inset + h * index / 2
                drawLine(colors.divider, Offset(inset, y), Offset(inset + w, y), 1.dp.toPx())
            }
            val path = Path()
            values.forEachIndexed { index, value ->
                val fraction = when {
                    values.size == 1 -> 0.5
                    !frequencyMode && span > 0 -> (times[index] - times.first()) / 1e9 / span
                    else -> index.toDouble() / (values.size - 1)
                }.coerceIn(0.0, 1.0)
                val height = if (frequencyMode) value / bound else (value / bound + 1) / 2
                val position = Offset(inset + w * fraction.toFloat(), inset + h * (1 - height.toFloat()))
                if (index == 0) path.moveTo(position.x, position.y) else path.lineTo(position.x, position.y)
                if (values.size == 1) drawCircle(colors.chartStroke, 3.dp.toPx(), position)
            }
            drawPath(path, colors.chartStroke, style = Stroke(1.7.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0", style = EcoSenseTypography.labelXs, color = colors.muted)
            Text("${formatHz(span)} ${if (frequencyMode) "Hz" else "s"}",
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
    }
}

private fun formatAxis(value: Double) = String.format(Locale.ROOT, "%.3g", value)
private fun formatHz(value: Double) = String.format(Locale.ROOT, "%.2f", value)
