package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.compareRecordValues
import com.ecosense.app.core.model.conditionLines
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.formatRecordTime
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.model.validSampleRows
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import kotlinx.coroutines.CancellationException

internal data class RecordComparisonPickRequest(
    val sessions: List<MonitoringSession>,
    val before: Boolean,
    val selected: String?,
    val excluded: String?,
    val onPick: (String) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordComparisonCard(
    sessions: List<MonitoringSession>, fromDay: Long?, throughDay: Long?,
    loadRecord: suspend (String) -> MonitoringRecord?,
    onPick: (RecordComparisonPickRequest) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val scopePoint = sessions.firstOrNull()?.pointId
    val factor = sessions.firstOrNull()?.pollutionType?.name
    var open by rememberSaveable(scopePoint, factor, fromDay, throughDay) { mutableStateOf(false) }
    var beforeId by rememberSaveable(scopePoint, factor, fromDay, throughDay) { mutableStateOf<String?>(null) }
    var afterId by rememberSaveable(scopePoint, factor, fromDay, throughDay) { mutableStateOf<String?>(null) }
    if (!open) {
        GlassDialogButton("治理前后对比", { open = true }, modifier = Modifier.testTag("analysis_compare_open"))
        return
    }
    val beforeSession = sessions.firstOrNull { it.id == beforeId }
    val afterSession = sessions.firstOrNull { it.id == afterId }
    var records by remember(beforeSession, afterSession) { mutableStateOf<Pair<MonitoringRecord, MonitoringRecord>?>(null) }
    var failed by remember(beforeSession, afterSession) { mutableStateOf(false) }
    LaunchedEffect(beforeSession, afterSession) {
        if (beforeSession == null || afterSession == null) return@LaunchedEffect
        try {
            val before = loadRecord(beforeSession.id)
            val after = loadRecord(afterSession.id)
            if (before == null || after == null) failed = true
            else records = before to after
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            failed = true
        }
    }
    Column(Modifier.fillMaxWidth().glassCard().padding(16.dp).testTag("analysis_comparison"),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("治理前后对比", color = colors.text, style = EcoSenseTypography.stationCapsule)
            GlassDialogButton("收起", { open = false })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassDialogButton("选择治理前", {
                onPick(RecordComparisonPickRequest(sessions, true, beforeId, afterId) { beforeId = it })
            }, modifier = Modifier.testTag("compare_before"))
            GlassDialogButton("选择治理后", {
                onPick(RecordComparisonPickRequest(sessions, false, afterId, beforeId) { afterId = it })
            }, modifier = Modifier.testTag("compare_after"))
            if (beforeSession != null && afterSession != null) {
                GlassDialogButton("对调", { val previous = beforeId; beforeId = afterId; afterId = previous },
                    modifier = Modifier.testTag("compare_swap"))
            }
        }
        Text("治理前  ${beforeSession?.displayTitle() ?: "待选择"}", color = colors.text, style = EcoSenseTypography.bodyMedium)
        Text("治理后  ${afterSession?.displayTitle() ?: "待选择"}", color = colors.text, style = EcoSenseTypography.bodyMedium)
        when {
            failed -> Text("读取记录失败，请重新选择。", color = colors.alert, style = EcoSenseTypography.bodyMedium)
            beforeSession == null || afterSession == null -> Text("请选择同因子、同指标和同单位的两条记录。",
                color = colors.muted, style = EcoSenseTypography.labelXs)
            records == null -> Text("正在读取记录…", color = colors.muted, style = EcoSenseTypography.labelXs)
            else -> records?.let { (before, after) -> ComparisonResult(before, after) }
        }
    }
}

@Composable
internal fun RecordComparisonPicker(request: RecordComparisonPickRequest, onDismiss: () -> Unit) {
    val colors = EcoSenseTheme.colors
    GlassDialog(if (request.before) "选择治理前记录" else "选择治理后记录", onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(request.sessions.filterNot { it.id == request.excluded }, key = { it.id }) { session ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GlassDialogButton(session.displayTitle(), { request.onPick(session.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth().testTag("compare_choose_${session.id}"),
                        primary = session.id == request.selected)
                    Text("${formatRecordTime(session.startTime)} · ${session.sourceLabel()}",
                        color = colors.muted, style = EcoSenseTypography.labelXs)
                }
            }
        }
        GlassDialogButton("取消", onDismiss)
    }
}

@Composable
private fun ComparisonResult(before: MonitoringRecord, after: MonitoringRecord) {
    val colors = EcoSenseTheme.colors
    val values = remember(before, after) { compareRecordValues(before, after) }
    if (values == null) {
        Text("两条记录的因子、指标或单位不同，或缺少指标信息。请选择可比较的记录。",
            color = colors.alert, style = EcoSenseTypography.bodyMedium, modifier = Modifier.testTag("compare_incompatible"))
        return
    }
    val unit = before.session.unit
    Text("变化量 = 治理后 − 治理前", color = colors.muted, style = EcoSenseTypography.labelXs)
    values.forEach {
        val delta = (if (it.delta > 0) "+" else "") + formatReading(it.delta)
        Text("${it.label}  ${formatReading(it.before)} → ${formatReading(it.after)} $unit · $delta $unit",
            color = colors.text, style = EcoSenseTypography.bodyMedium, modifier = Modifier.testTag("compare_value_${it.label}"))
    }
    if (values.isEmpty()) Text("没有可比较的有效统计值。", color = colors.muted, style = EcoSenseTypography.labelXs)
    val a = remember(before) { before.validSampleRows().sortedBy(Measurement::timestamp) }
    val b = remember(after) { after.validSampleRows().sortedBy(Measurement::timestamp) }
    if (a.isNotEmpty() && b.isNotEmpty()) {
        ComparisonPlot(a, b, unit,
            !before.session.notes.contains("按行序") && !after.session.notes.contains("按行序"))
    }
    Text("治理前 · ${before.conditionLines().joinToString(" · ")}", color = colors.muted, style = EcoSenseTypography.labelXs)
    Text("治理后 · ${after.conditionLines().joinToString(" · ")}", color = colors.muted, style = EcoSenseTypography.labelXs)
    Text("解释差值时，请核对工况、时段、仪器和测点条件是否一致。",
        color = colors.muted, style = EcoSenseTypography.labelXs)
}

@Composable
internal fun ComparisonPlot(
    a: List<Measurement>, b: List<Measurement>, unit: String, useTime: Boolean, prediction: Double? = null
) {
    val colors = EcoSenseTheme.colors
    val low = remember(a, b, prediction) { minOf(a.minOf { it.value }, b.minOf { it.value }, prediction ?: Double.POSITIVE_INFINITY) }
    val high = remember(a, b, prediction) { maxOf(a.maxOf { it.value }, b.maxOf { it.value }, prediction ?: Double.NEGATIVE_INFINITY) }
    val span = maxOf(a.last().timestamp - a.first().timestamp, b.last().timestamp - b.first().timestamp)
    val timed = useTime && span > 0
    val before = remember(a) { plotReadings(a) }
    val after = remember(b) { plotReadings(b) }
    Text("${formatReading(low)} 至 ${formatReading(high)} $unit · 共享纵轴",
        color = colors.muted, style = EcoSenseTypography.labelXs)
    Canvas(Modifier.fillMaxWidth().height(140.dp).testTag("compare_chart")) {
        val padding = 7.dp.toPx()
        val w = (size.width - 2 * padding).coerceAtLeast(0f)
        val h = (size.height - 2 * padding).coerceAtLeast(0f)
        repeat(3) { index ->
            val y = padding + h * index / 2
            drawLine(colors.divider, Offset(padding, y), Offset(padding + w, y), 1.dp.toPx())
        }
        fun series(points: List<IndexedValue<Measurement>>, rows: List<Measurement>, color: Color, dashed: Boolean) {
            val path = Path()
            points.forEachIndexed { position, (index, value) ->
                val x = when {
                    timed -> (value.timestamp - rows.first().timestamp).toDouble() / span
                    rows.size == 1 -> 0.0
                    else -> index.toDouble() / (rows.size - 1)
                }
                val y = if (high > low) ((value.value - low) / (high - low)).takeIf(Double::isFinite) ?: 0.5 else 0.5
                val p = Offset(padding + w * x.toFloat(), padding + h * (1 - y.toFloat()))
                if (position == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                if (points.size == 1) {
                    if (dashed) drawCircle(color, 4.dp.toPx(), p, style = Stroke(1.8.dp.toPx()))
                    else drawCircle(color, 2.4.dp.toPx(), p)
                }
            }
            val pattern = if (dashed) PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx())) else null
            drawPath(path, color, style = Stroke(1.8.dp.toPx(), pathEffect = pattern))
        }
        series(before, a, colors.chartStroke, dashed = false)
        series(after, b, colors.ok, dashed = true)
        if (prediction != null) {
            val ratio = if (high > low) (prediction - low) / (high - low) else 0.5
            val y = padding + h * (1 - ratio.toFloat())
            drawLine(colors.warn, Offset(padding, y), Offset(padding + w, y), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (timed) "0 秒 · 各记录起点" else "开始 · 相对行序", color = colors.muted, style = EcoSenseTypography.labelXs)
        Text(if (timed) "${formatReading(span / 1000.0)} 秒" else "结束",
            color = colors.muted, style = EcoSenseTypography.labelXs)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("治理前（实线）", color = colors.chartStroke, style = EcoSenseTypography.labelXs)
        Text("治理后（虚线）", color = colors.ok, style = EcoSenseTypography.labelXs)
    }
    if (prediction != null) Text("点线 · 预测复测 ${formatReading(prediction)} $unit",
        color = colors.warn, style = EcoSenseTypography.labelXs)
}

private fun plotReadings(rows: List<Measurement>): List<IndexedValue<Measurement>> {
    val stride = ((rows.size + 319) / 320).coerceAtLeast(1)
    val indexed = rows.withIndex().toList()
    if (stride == 1) return indexed
    return (indexed.chunked(stride).flatMap { group ->
        listOf(group.minBy { it.value.value }, group.maxBy { it.value.value })
    } + listOf(indexed.first(), indexed.last())).distinctBy { it.index }.sortedBy { it.index }
}
