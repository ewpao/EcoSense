package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlParams
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlResult
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MonitorExperimentCard(
    unifiedNoise: Boolean,
    point: MonitoringPoint?,
    openRequested: Boolean,
    onOpened: () -> Unit,
    onOpenGuide: () -> Unit,
    title: String = if (unifiedNoise) "噪声治理实验" else "实验与记录对比",
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = EcoSenseTheme.colors
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(openRequested, title) {
        if (openRequested) {
            expanded = true
            requester.bringIntoView()
            onOpened()
        }
    }

    val tag = if (unifiedNoise) "noise_lab" else "monitor_experiment"
    LabCard(Modifier.testTag("${tag}_card")) {
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title,
                    style = EcoSenseTypography.stationCapsule, color = colors.text)
                Text(point?.name ?: "未归属地点",
                    style = EcoSenseTypography.labelXs, color = colors.muted)
            }
            GlassDialogButton(if (expanded) "收起" else "展开", { expanded = !expanded },
                modifier = Modifier.testTag("${tag}_expand"))
        }
        if (expanded) {
            TextButton(onClick = onOpenGuide, modifier = Modifier.testTag("governance_open")) {
                Text("治理资料", color = colors.text, style = EcoSenseTypography.bodyMedium)
            }
            HorizontalDivider(color = colors.divider)
            content()
        }
    }
}

@Composable
internal fun NoiseExperimentEvaluationCard(
    experiment: Experiment,
    loadRecord: suspend (String) -> MonitoringRecord?,
    onContinue: ((Experiment) -> Unit)?
) {
    val colors = EcoSenseTheme.colors
    val params = remember(experiment) { experiment.noiseLabParameters() }
    val result = remember(params, experiment.modelName, experiment.usesDistanceModel) {
        params?.let { if (experiment.usesMeasuredBaseline) estimateNoiseFromRecord(it, experiment.usesDistanceModel)
            else NoiseControlModel.evaluate(it) }
    }
    val change = experiment.beforeValue - experiment.afterValue
    var verification by remember(experiment) { mutableStateOf<NoiseVerification?>(null) }
    LaunchedEffect(experiment) {
        val baseline = experiment.baselineRecordId ?: return@LaunchedEffect
        val retest = experiment.retestRecordId ?: return@LaunchedEffect
        verification = try {
            experiment.noiseVerification(loadRecord(baseline)?.noiseContext(), loadRecord(retest)?.noiseContext())
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            null
        }
    }
    LabCard(Modifier.testTag("experiment_evaluation_card")) {
        Text("实验评价", style = EcoSenseTypography.stationCapsule, color = colors.text)
        Text("${experiment.title} · ${if (experiment.usesMeasuredBaseline) "实测基线" else "教学预设"}",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(experiment.evaluationOutcome(), Modifier.testTag("experiment_evaluation_outcome"),
            style = EcoSenseTypography.bodyMedium, color = colors.text)
        if (!experiment.usesMeasuredBaseline && params != null && result != null) {
            Text(noiseExperimentExplanation(params, result), style = EcoSenseTypography.bodyMedium, color = colors.muted)
        }
        LabMetrics(experiment.beforeValue, experiment.afterValue, change, experiment.unit, experiment.usesMeasuredBaseline)
        if (params != null && result != null && result.curve.isNotEmpty()) {
            LabVisuals(params, result, showScene = false, measured = experiment.usesMeasuredBaseline)
        }
        if (experiment.assumptionsNote.isNotBlank()) {
            Text(experiment.assumptionsNote, style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        verification?.let { NoiseVerificationDetails(it) }
        if (experiment.usesMeasuredBaseline && experiment.baselineRecordId == null) {
            Text("原始基线记录已不可用。", color = colors.muted, style = EcoSenseTypography.labelXs)
        } else if (experiment.usesMeasuredBaseline && experiment.retestRecordId == null) {
            Text("尚未关联复测记录。", color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        Text("现场达标评价需依据实测数据和适用标准。", style = EcoSenseTypography.labelXs, color = colors.muted)

        if (experiment.parameters.isNotEmpty()) {
            HorizontalDivider(color = colors.divider)
            Text("已保存参数", style = EcoSenseTypography.stationCapsule, color = colors.text)
            experiment.parameters.forEach {
                Text("${it.paramLabel} · ${it.displayExperimentValue()}",
                    style = EcoSenseTypography.bodyMedium, color = colors.text)
            }
        }
        if (experiment.usesMeasuredBaseline && onContinue != null) LabContinueButton { onContinue(experiment) }
    }
}

@Composable
internal fun LabContinueButton(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = CircleShape,
        border = BorderStroke(1.dp, EcoSenseTheme.colors.divider),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Color(0xff101010)),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("lab_continue")) {
        Text("打开治理工作台", style = EcoSenseTypography.bodyMedium)
    }
}

@Composable
internal fun LabCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().glassCard().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp), content = content
        )
    }
}

@Composable
internal fun LabSlider(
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
internal fun LabVisuals(
    params: NoiseControlParams, result: NoiseControlResult, showScene: Boolean, measured: Boolean = false
) {
    val colors = EcoSenseTheme.colors
    val accent = if (colors.isDark) Color(0xff62dac4) else Color(0xff007d70)
    Text("距离与声级", style = EcoSenseTypography.stationCapsule, color = colors.text)
    Text(if (measured) "实线 · 基线外推    虚线 · 方案预测" else "实线 · 治理前    虚线 · 治理后",
        style = EcoSenseTypography.labelXs, color = colors.muted)
    LabCurve(params, result, colors.chartStroke, accent, if (measured) "dB(A)" else "dB")
    if (showScene) {
        Text("声场示意", style = EcoSenseTypography.stationCapsule, color = colors.text)
        LabScene(params, result, accent)
        Text("声源 · ${if (params.barrierOn) "屏障开启" else "屏障关闭"} · 接收点 ${params.rMeters.roundToInt()} m",
            style = EcoSenseTypography.labelXs, color = colors.muted)
    }
}

@Composable
internal fun LabMetrics(before: Double, after: Double, reduction: Double, unit: String, measured: Boolean = false) {
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(if (measured) "实测基线" else "治理前", before, "before"),
            Triple(if (measured) "预测复测" else "治理后", after, "after"),
            Triple(if (measured) "预测降低量" else "降低量", reduction, "reduction")).forEach { (label, value, key) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = EcoSenseTypography.labelXs, color = colors.muted)
                Text("${number(value)} ${if (key == "reduction" && measured) "dB" else unit}",
                    style = EcoSenseTypography.bodyMedium, color = colors.text,
                    modifier = Modifier.testTag("lab_$key"))
            }
        }
    }
}

@Composable
private fun LabCurve(params: NoiseControlParams, result: NoiseControlResult, before: Color, after: Color, unit: String) {
    val colors = EcoSenseTheme.colors
    val low = floor(result.curve.minOf { it.lpAfterDb } / 10) * 10
    val high = (ceil(result.curve.maxOf { it.lpBeforeDb } / 10) * 10).coerceAtLeast(low + 10)
    val firstDistance = result.curve.first().distanceM
    val lastDistance = result.curve.last().distanceM
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.height(136.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("${high.roundToInt()} $unit", color = colors.muted, style = EcoSenseTypography.labelXs)
            Text("${low.roundToInt()} $unit", color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(136.dp).testTag("lab_curve")) {
                val inset = 6.dp.toPx()
                val w = (size.width - inset * 2).coerceAtLeast(1f)
                val h = size.height - inset * 2
                fun x(distance: Double) = inset + w * ((distance - firstDistance) / (lastDistance - firstDistance)).toFloat()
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
                val atReceiver = result.lpAfterDb + if (params.barrierOn) params.insertionLossDb else 0.0
                drawCircle(before, 3.dp.toPx(), Offset(marker, y(atReceiver)))
                drawCircle(after, 2.5.dp.toPx(), Offset(marker, y(result.lpAfterDb)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${firstDistance.roundToInt()} m", color = colors.muted, style = EcoSenseTypography.labelXs)
                Text("${lastDistance.roundToInt()} m", color = colors.muted, style = EcoSenseTypography.labelXs)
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
