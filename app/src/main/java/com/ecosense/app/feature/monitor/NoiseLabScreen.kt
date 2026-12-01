package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.MonitoringPoint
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun NoiseLabCard(
    viewModel: NoiseLabViewModel,
    point: MonitoringPoint?,
    openRequested: Boolean,
    onOpened: () -> Unit,
    onReview: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = EcoSenseTheme.colors
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(openRequested) {
        if (openRequested) {
            expanded = true
            requester.bringIntoView()
            onOpened()
        }
    }
    val savedId = state.savedExperimentId.takeIf { state.savedPointId == point?.id }

    LabCard(Modifier.testTag("noise_lab_card")) {
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("噪声治理实验", style = EcoSenseTypography.stationCapsule, color = colors.text)
                Text("教学模拟 · ${point?.name ?: "未归属地点"}",
                    style = EcoSenseTypography.labelXs, color = colors.muted)
            }
            GlassDialogButton(if (expanded) "收起" else "展开", { expanded = !expanded },
                modifier = Modifier.testTag("noise_lab_expand"))
        }
        if (expanded) {
            HorizontalDivider(color = colors.divider)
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

            HorizontalDivider(color = colors.divider)
            LabMetrics(state.result.lpBeforeDb, state.result.lpAfterDb, state.result.reductionDb, "dB")
            LabVisuals(params, state.result, showScene = true)
            Text(state.result.assumptionsNote, style = EcoSenseTypography.labelXs, color = colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val saveLabel = when {
                    state.saving -> "保存中…"
                    savedId != null -> "已保存"
                    else -> "保存实验"
                }
                GlassDialogButton(saveLabel, { viewModel.save(point?.id) }, enabled = !state.saving && savedId == null,
                    primary = savedId == null, modifier = Modifier.testTag("lab_save"))
                savedId?.let { id ->
                    GlassDialogButton("查看实验分析", { onReview(id) }, primary = true,
                        modifier = Modifier.testTag("lab_review"))
                }
            }
            state.error?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.alert) }
        }
    }
}

@Composable
internal fun NoiseExperimentEvaluationCard(experiment: Experiment) {
    val colors = EcoSenseTheme.colors
    val params = remember(experiment) { experiment.noiseLabParameters() }
    val result = remember(params) { params?.let(NoiseControlModel::evaluate) }
    val change = experiment.beforeValue - experiment.afterValue
    LabCard(Modifier.testTag("experiment_evaluation_card")) {
        Text("实验评价", style = EcoSenseTypography.stationCapsule, color = colors.text)
        Text("${experiment.title} · 教学模拟", style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(experiment.evaluationOutcome(), Modifier.testTag("experiment_evaluation_outcome"),
            style = EcoSenseTypography.bodyMedium, color = colors.text)
        if (params != null && result != null) {
            Text(noiseExperimentExplanation(params, result), style = EcoSenseTypography.bodyMedium, color = colors.muted)
        }
        LabMetrics(experiment.beforeValue, experiment.afterValue, change, experiment.unit)
        if (params != null && result != null) {
            LabVisuals(params, result, showScene = false)
        }
        if (experiment.assumptionsNote.isNotBlank()) {
            Text(experiment.assumptionsNote, style = EcoSenseTypography.labelXs, color = colors.muted)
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
    }
}

@Composable
private fun LabCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().glassCard().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp), content = content
        )
    }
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
private fun LabVisuals(params: NoiseControlParams, result: NoiseControlResult, showScene: Boolean) {
    val colors = EcoSenseTheme.colors
    val accent = if (colors.isDark) Color(0xff62dac4) else Color(0xff007d70)
    Text("距离与声级", style = EcoSenseTypography.stationCapsule, color = colors.text)
    Text("实线 · 治理前    虚线 · 治理后", style = EcoSenseTypography.labelXs, color = colors.muted)
    LabCurve(params, result, colors.chartStroke, accent)
    if (showScene) {
        Text("声场示意", style = EcoSenseTypography.stationCapsule, color = colors.text)
        LabScene(params, result, accent)
        Text("声源 · ${if (params.barrierOn) "屏障开启" else "屏障关闭"} · 接收点 ${params.rMeters.roundToInt()} m",
            style = EcoSenseTypography.labelXs, color = colors.muted)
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
