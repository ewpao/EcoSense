package com.ecosense.app.feature.monitor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlParams
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlResult
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
internal fun NoiseLabScreen(viewModel: NoiseLabViewModel, padding: PaddingValues, onClose: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val history by viewModel.history.collectAsState()
    val colors = EcoSenseTheme.colors
    val opened = state.opened
    BackHandler { if (opened == null) onClose() else viewModel.closeHistory() }

    key(opened?.id) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("noise_lab_screen"),
            contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassDialogButton(
                        if (opened == null) "返回分析" else "返回实验",
                        if (opened == null) onClose else viewModel::closeHistory,
                        modifier = Modifier.testTag("noise_lab_back")
                    )
                    Text(if (opened == null) "噪声治理实验" else "实验结果", style = EcoSenseTypography.pageTitle,
                        color = colors.text)
                    Text(opened?.title ?: "教学模拟 · 理想自由声场点声源",
                        style = EcoSenseTypography.labelXs, color = colors.muted)
                }
            }

            if (opened == null) {
                item {
                    LabCard {
                        val params = state.parameters
                        Text("实验参数", style = EcoSenseTypography.stationCapsule, color = colors.text)
                        LabSlider("参考声级（1 m）", "dB", params.l0Db, 60..110, "lab_l0", !state.saving) {
                            viewModel.setParameters(params.copy(l0Db = it))
                        }
                        LabSlider("接收距离", "m", params.rMeters, 2..50, "lab_distance", !state.saving) {
                            viewModel.setParameters(params.copy(rMeters = it))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("隔声屏障", style = EcoSenseTypography.bodyMedium, color = colors.text)
                            Switch(params.barrierOn, { viewModel.setParameters(params.copy(barrierOn = it)) },
                                enabled = !state.saving, modifier = Modifier.testTag("lab_barrier"))
                        }
                        LabSlider("屏障插入损失", "dB", params.insertionLossDb, 0..20, "lab_loss",
                            params.barrierOn && !state.saving) {
                            viewModel.setParameters(params.copy(insertionLossDb = it))
                        }
                        GlassDialogButton("恢复默认", viewModel::reset, enabled = !state.saving,
                            modifier = Modifier.testTag("lab_reset"))
                    }
                }
                item { LabResults(state.parameters, state.result) }
                item {
                    LabCard {
                        GlassDialogButton(
                            when { state.saving -> "保存中…"; state.saved -> "已保存"; else -> "保存实验" },
                            viewModel::save, enabled = !state.saving && !state.saved, primary = true,
                            modifier = Modifier.testTag("lab_save")
                        )
                        state.error?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.alert) }
                    }
                }
                item {
                    Text("历史实验", Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 4.dp),
                        style = EcoSenseTypography.stationCapsule, color = colors.text)
                }
                if (history.isEmpty()) item {
                    LabCard { Text("暂无已保存的实验", style = EcoSenseTypography.labelXs, color = colors.muted) }
                }
                items(history, key = { it.id }) { experiment ->
                    LabCard {
                        Text(experiment.title, style = EcoSenseTypography.bodyMedium, color = colors.text)
                        Text("${number(experiment.beforeValue)} → ${number(experiment.afterValue)} ${experiment.unit}",
                            style = EcoSenseTypography.labelXs, color = colors.muted)
                        GlassDialogButton("查看结果", { viewModel.open(experiment) },
                            modifier = Modifier.testTag("lab_history_${experiment.id}"))
                    }
                }
            } else {
                val params = opened.noiseLabParameters()
                if (params != null) {
                    item {
                        val result = remember(opened.id, params) { NoiseControlModel.evaluate(params) }
                        LabResults(params, result, opened.beforeValue, opened.afterValue,
                            -opened.deltaValue, opened.assumptionsNote, opened.unit)
                    }
                } else item {
                    LabCard {
                        LabMetrics(opened.beforeValue, opened.afterValue, -opened.deltaValue, opened.unit)
                        if (opened.assumptionsNote.isNotBlank()) {
                            Text(opened.assumptionsNote, style = EcoSenseTypography.labelXs, color = colors.muted)
                        }
                    }
                }
                item {
                    LabCard {
                        Text("已保存参数", style = EcoSenseTypography.stationCapsule, color = colors.text)
                        opened.parameters.forEach {
                            val value = if (it.paramKey == "barrier") {
                                if (it.paramValue == 1.0) "开启" else "关闭"
                            } else "${number(it.paramValue)} ${it.unit}".trimEnd()
                            Text("${it.paramLabel} · $value", style = EcoSenseTypography.bodyMedium, color = colors.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = 720.dp).fillMaxWidth().glassCard().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content
    )
}

@Composable
private fun LabSlider(
    label: String, unit: String, value: Double, range: IntRange, tag: String, enabled: Boolean,
    onChange: (Double) -> Unit
) {
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = EcoSenseTypography.bodyMedium, color = colors.text)
        Text("${value.roundToInt()} $unit", style = EcoSenseTypography.labelXs, color = colors.muted)
    }
    Slider(
        value.toFloat(), { onChange(it.roundToInt().toDouble()) }, modifier = Modifier.testTag(tag),
        enabled = enabled, valueRange = range.first.toFloat()..range.last.toFloat(),
        colors = SliderDefaults.colors(thumbColor = colors.text, activeTrackColor = colors.text,
            inactiveTrackColor = colors.track)
    )
}

@Composable
private fun LabResults(
    params: NoiseControlParams, result: NoiseControlResult,
    before: Double = result.lpBeforeDb, after: Double = result.lpAfterDb,
    reduction: Double = result.reductionDb, assumptions: String = result.assumptionsNote, unit: String = "dB"
) {
    val colors = EcoSenseTheme.colors
    val accent = if (colors.isDark) Color(0xff62dac4) else Color(0xff007d70)
    LabCard {
        LabMetrics(before, after, reduction, unit)
        Text("距离与声级", style = EcoSenseTypography.stationCapsule, color = colors.text)
        Text("实线 · 治理前    虚线 · 治理后", style = EcoSenseTypography.labelXs, color = colors.muted)
        LabCurve(params, result, colors.chartStroke, accent)
        Text("声场示意", style = EcoSenseTypography.stationCapsule, color = colors.text)
        LabScene(params, result, accent)
        Text("声源 · ${if (params.barrierOn) "屏障开启" else "屏障关闭"} · 接收点 ${params.rMeters.roundToInt()} m",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(assumptions, style = EcoSenseTypography.labelXs, color = colors.muted)
    }
}

@Composable
private fun LabMetrics(before: Double, after: Double, reduction: Double, unit: String) {
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple("治理前", before, "before"), Triple("治理后", after, "after"),
            Triple("降低量", reduction, "reduction")).forEach { (label, value, key) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = EcoSenseTypography.labelXs, color = colors.muted)
                Text("${number(value)} $unit", style = EcoSenseTypography.bodyMedium, color = colors.text,
                    modifier = Modifier.testTag("lab_$key"))
            }
        }
    }
}

@Composable
private fun LabCurve(params: NoiseControlParams, result: NoiseControlResult, before: Color, after: Color) {
    val colors = EcoSenseTheme.colors
    val low = floor(result.curve.minOf { it.lpAfterDb } / 10) * 10
    val high = ceil(result.curve.maxOf { it.lpBeforeDb } / 10) * 10
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.height(136.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("${high.roundToInt()} dB", color = colors.muted, style = EcoSenseTypography.labelXs)
            Text("${low.roundToInt()} dB", color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(136.dp).testTag("lab_curve")) {
                val inset = 6.dp.toPx()
                val w = (size.width - inset * 2).coerceAtLeast(1f)
                val h = size.height - inset * 2
                fun x(distance: Double) = inset + w * ((distance - 2) / 48).toFloat()
                fun y(level: Double) = inset + h * ((high - level) / (high - low)).toFloat()
                repeat(4) { row ->
                    val gridY = inset + h * row / 3
                    drawLine(colors.divider, Offset(inset, gridY), Offset(inset + w, gridY))
                }
                val marker = x(params.rMeters)
                drawLine(colors.muted.copy(alpha = 0.66f), Offset(marker, inset), Offset(marker, inset + h))
                val beforePath = Path()
                val afterPath = Path()
                result.curve.forEachIndexed { index, point ->
                    val px = x(point.distanceM)
                    if (index == 0) {
                        beforePath.moveTo(px, y(point.lpBeforeDb))
                        afterPath.moveTo(px, y(point.lpAfterDb))
                    } else {
                        beforePath.lineTo(px, y(point.lpBeforeDb))
                        afterPath.lineTo(px, y(point.lpAfterDb))
                    }
                }
                drawPath(beforePath, before, style = Stroke(1.8.dp.toPx()))
                drawPath(afterPath, after, style = Stroke(1.8.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
                drawCircle(before, 3.dp.toPx(), Offset(marker, y(result.lpBeforeDb)))
                drawCircle(after, 2.5.dp.toPx(), Offset(marker, y(result.lpAfterDb)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("2 m", color = colors.muted, style = EcoSenseTypography.labelXs)
                Text("50 m", color = colors.muted, style = EcoSenseTypography.labelXs)
            }
        }
    }
}

@Composable
private fun LabScene(params: NoiseControlParams, result: NoiseControlResult, accent: Color) {
    val colors = EcoSenseTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().aspectRatio(3.1f).clip(shape).background(colors.activeLens)) {
        Canvas(Modifier.fillMaxSize().testTag("lab_scene")) {
            val center = size.height * 0.5f
            val source = Offset(size.width * 0.12f, center)
            val receiverX = size.width * (0.32f + 0.56f * ((params.rMeters - 2) / 48).toFloat())
            val shield = (source.x + receiverX) / 2f
            drawLine(colors.divider, Offset(source.x, center), Offset(size.width * 0.93f, center), 1.dp.toPx())
            val transmission = Math.pow(10.0, -result.reductionDb / 20.0).toFloat()
            repeat(10) { index ->
                val waveX = source.x + (size.width * 0.075f * (index + 1))
                val loss = if (params.barrierOn && waveX > shield) transmission else 1f
                val alpha = ((0.7f - index * 0.047f) * loss).coerceIn(0.04f, 1f)
                val halfHeight = size.height * (0.13f + index * 0.022f)
                drawArc(accent.copy(alpha = alpha), -46f, 92f, false,
                    topLeft = Offset(waveX - size.width * 0.068f, center - halfHeight),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.068f, halfHeight * 2),
                    style = Stroke(2.dp.toPx()))
            }
            if (params.barrierOn) drawLine(colors.chartStroke, Offset(shield, center - size.height * 0.32f),
                Offset(shield, center + size.height * 0.32f), 4.dp.toPx(), StrokeCap.Round)
            drawCircle(accent, 5.dp.toPx(), source)
            drawCircle(accent, 6.dp.toPx(), Offset(receiverX, center), style = Stroke(2.dp.toPx()))
        }
    }
}

private fun number(value: Double) = String.format(Locale.ROOT, "%.1f", value)
