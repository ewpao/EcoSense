package com.ecosense.app.feature.monitor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.conditionLines
import com.ecosense.app.core.model.formatRecordTime
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.model.validSampleRows
import com.ecosense.app.feature.advisor.AdvisorReferences
import com.ecosense.app.feature.advisor.AnalysisNoteState
import com.ecosense.app.feature.advisor.ReferenceLibrary
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlinx.coroutines.CancellationException

internal const val RECORD_PAGE_SIZE = 30

@Composable
internal fun RecordAnalysisScreen(
    pointLabel: String?,
    factor: PollutionType,
    sessions: List<MonitoringSession>,
    selectedId: String?,
    padding: PaddingValues,
    onSelect: (MonitoringSession) -> Unit,
    onAskAi: (String) -> Unit,
    loadRecord: suspend (String) -> MonitoringRecord?,
    loadEvaluation: suspend (MonitoringRecord) -> EvaluationResult? = { null },
    reportState: AnalysisNoteState? = null,
    references: ReferenceLibrary = ReferenceLibrary(),
    onReference: (String) -> Unit = {},
    onStopReport: () -> Unit = {},
    experiments: List<Experiment> = emptyList(),
    experimentAnalysisAvailable: Boolean = false,
    showExperimentAnalysis: Boolean = false,
    selectedExperimentId: String? = null,
    onChangeAnalysisMode: (Boolean) -> Unit = {},
    onSelectExperiment: (String) -> Unit = {},
    onContinueExperiment: ((Experiment) -> Unit)? = null
) {
    val colors = EcoSenseTheme.colors
    val selected = sessions.firstOrNull { it.id == selectedId } ?: sessions.firstOrNull()
    var visibleLimit by rememberSaveable(pointLabel, factor) { mutableIntStateOf(RECORD_PAGE_SIZE) }
    var record by remember(selected?.id) { mutableStateOf<MonitoringRecord?>(null) }
    var evaluation by remember(selected?.id) { mutableStateOf<EvaluationResult?>(null) }
    var loadFailed by remember(selected?.id) { mutableStateOf(false) }
    val scroll = key(showExperimentAnalysis) { rememberScrollState() }
    LaunchedEffect(selected?.id, reportState?.running, showExperimentAnalysis) {
        if (!showExperimentAnalysis && reportState?.running == true) {
            withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    LaunchedEffect(selected, showExperimentAnalysis) {
        if (showExperimentAnalysis) return@LaunchedEffect
        loadFailed = false
        try {
            record = selected?.let { loadRecord(it.id) }
            loadFailed = selected != null && record == null
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            loadFailed = true
        }
        if (!loadFailed) evaluation = try {
            record?.let { loadEvaluation(it) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            null
        }
    }

    val direction = LocalLayoutDirection.current
    Column(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).verticalScroll(scroll)
            .padding(start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction),
                bottom = padding.calculateBottomPadding())
            .testTag("record_analysis_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("数据分析", style = EcoSenseTypography.pageTitle, color = colors.text)
            val summary = if (showExperimentAnalysis) {
                "${factor.labelZh} · ${experiments.size} 项实验"
            } else {
                "${pointLabel ?: "未归属地点"} · ${factor.labelZh} · ${sessions.size} 条记录"
            }
            Text(summary,
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        if (experimentAnalysisAvailable) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("监测记录", { onChangeAnalysisMode(false) }, primary = !showExperimentAnalysis,
                    modifier = Modifier.weight(1f).testTag("analysis_mode_records"))
                GlassDialogButton("实验结果", { onChangeAnalysisMode(true) }, primary = showExperimentAnalysis,
                    modifier = Modifier.weight(1f).testTag("analysis_mode_experiments"))
            }
        }
        if (showExperimentAnalysis) {
            ExperimentAnalysis(experiments, selectedExperimentId, onSelectExperiment, loadRecord, onContinueExperiment)
            return@Column
        }
        if (selected == null) {
            Text(
                "此地点还没有${factor.labelZh}记录。完成采集、手动录入或 Excel 导入后，数据会显示在这里。",
                Modifier.fillMaxWidth().glassCard().padding(18.dp),
                style = EcoSenseTypography.bodyMedium, color = colors.muted
            )
            return@Column
        }
        val firstPage = sessions.take(visibleLimit)
        val visible = if (firstPage.none { it.id == selected.id }) firstPage + selected else firstPage
        RecordSelectionStrip(visible, selected.id, "analysis_select", onSelect)
        if (visibleLimit < sessions.size) {
            GlassDialogButton("加载更多记录", { visibleLimit += RECORD_PAGE_SIZE })
        }
        when {
            loadFailed -> Text("读取这条记录失败", color = colors.muted, style = EcoSenseTypography.bodyMedium)
            record != null -> {
                AnalysisContents(requireNotNull(record), evaluation, reportState?.running == true) { onAskAi(selected.id) }
                if (reportState != null && (reportState.note != null || reportState.running || reportState.error != null)) {
                    AnalysisReportCard(reportState, references, onReference, onStopReport)
                }
            }
            else -> CircularProgressIndicator(color = colors.text)
        }
    }
}

@Composable
internal fun RecordSelectionStrip(
    sessions: List<MonitoringSession>,
    selectedId: String,
    tagPrefix: String,
    onSelect: (MonitoringSession) -> Unit
) {
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sessions.forEach { session ->
            Text(session.displayTitle(),
                Modifier.widthIn(max = 200.dp)
                    .flatGlassControl(selected = selectedId == session.id, cornerRadius = EcoSenseRadii.Pill, onSheet = true)
                    .clickable(role = Role.Button) { onSelect(session) }
                    .testTag("${tagPrefix}_${session.id}").padding(horizontal = 13.dp, vertical = 9.dp),
                style = EcoSenseTypography.bodyMedium, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ExperimentAnalysis(
    experiments: List<Experiment>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    loadRecord: suspend (String) -> MonitoringRecord?,
    onContinue: ((Experiment) -> Unit)?
) {
    val colors = EcoSenseTheme.colors
    val selected = if (selectedId == null) experiments.firstOrNull() else experiments.firstOrNull { it.id == selectedId }
    if (experiments.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (experiment in experiments) {
                Text(
                    experiment.title,
                    Modifier.widthIn(max = 240.dp)
                        .flatGlassControl(selected = selected?.id == experiment.id, cornerRadius = EcoSenseRadii.Pill, onSheet = true)
                        .clickable(role = Role.Button) { onSelect(experiment.id) }
                        .testTag("analysis_experiment_${experiment.id}").padding(horizontal = 13.dp, vertical = 9.dp),
                    style = EcoSenseTypography.bodyMedium, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (selected != null) {
        val simulation = TeachingSimulation.forExperiment(selected)
        if (simulation != null) SimulationExperimentEvaluationCard(simulation, selected, onContinue)
        else NoiseExperimentEvaluationCard(selected, loadRecord, onContinue)
    } else {
        Text(
            if (experiments.isEmpty()) "正在读取已保存的实验…" else "请选择一项已保存的实验。",
            Modifier.fillMaxWidth().glassCard().padding(18.dp),
            style = EcoSenseTypography.bodyMedium, color = colors.muted
        )
    }
}

@Composable
private fun AnalysisContents(record: MonitoringRecord, evaluation: EvaluationResult?, busy: Boolean, onAskAi: () -> Unit) {
    val colors = EcoSenseTheme.colors
    val session = record.session
    val rows = remember(record) { record.validSampleRows() }
    val conditions = remember(record) { record.conditionLines().drop(1) }
    Column(
        Modifier.fillMaxWidth().glassCard(cornerRadius = EcoSenseRadii.ControlCard).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(session.displayTitle(), style = EcoSenseTypography.stationCapsule, color = colors.text,
            modifier = Modifier.testTag("analysis_record_title"))
        Text("${session.sourceLabel()} · ${session.unit} · ${rows.size} 个读数",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AnalysisStat("最小值", session.minValue, Modifier.weight(1f))
            AnalysisStat("最大值", session.maxValue, Modifier.weight(1f))
            AnalysisStat("算术均值", session.avgValue, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            session.leqValue?.let { AnalysisStat("等效声级", it, Modifier.weight(1f)) }
            Column(Modifier.weight(1f)) {
                Text("时长", style = EcoSenseTypography.labelXs, color = colors.muted)
                Text(if (session.durationSec > 0) "${session.durationSec} 秒" else "—",
                    style = EcoSenseTypography.bodyMedium, color = colors.text)
            }
            Column(Modifier.weight(1f)) {
                Text("评价", style = EcoSenseTypography.labelXs, color = colors.muted)
                Text((evaluation?.status ?: session.evaluationStatus).labelZh,
                    style = EcoSenseTypography.bodyMedium, color = colors.text)
            }
        }
        session.dominantFreqHz?.let { peak ->
            Text("主频 ${formatReading(peak)} Hz" +
                (session.sampleRateHz?.let { " · 实测采样率约 $it Hz" } ?: ""),
                style = EcoSenseTypography.bodyMedium, color = colors.text, modifier = Modifier.testTag("analysis_dominant_frequency"))
        }
        if (conditions.isNotEmpty()) {
            Text(conditions.joinToString("\n"), style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        if (session.pollutionType == PollutionType.VIBRATION && session.dominantFreqHz == null &&
            session.notes.startsWith("离线采集会话汇总 ·")) {
            Text(session.notes.substringAfter(" · "), style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        evaluation?.reason?.let {
            Text(it, style = EcoSenseTypography.labelXs, color = colors.muted, modifier = Modifier.testTag("analysis_evaluation_reason"))
        }
        session.standardId?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.muted) }
        GlassDialogButton("用 AI 解读", onAskAi, enabled = !busy, modifier = Modifier.testTag("analysis_ask_ai"))
    }
    if (rows.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().glassCard(cornerRadius = EcoSenseRadii.ControlCard).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(if (rows.size == 1) "单点读数" else "记录趋势", style = EcoSenseTypography.stationCapsule, color = colors.text)
            RecordTrend(rows, hasTimestamps = !session.notes.contains("按行序"))
        }
    }
}

@Composable
private fun AnalysisReportCard(
    state: AnalysisNoteState,
    references: ReferenceLibrary,
    onReference: (String) -> Unit,
    onStop: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    Column(
        Modifier.fillMaxWidth().glassCard(cornerRadius = EcoSenseRadii.ControlCard).padding(18.dp)
            .testTag("analysis_report_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("AI 分析报告", style = EcoSenseTypography.stationCapsule, color = colors.text)
            if (state.running) GlassDialogButton("停止", onStop)
        }
        if (state.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.text)
            Text("正在本机生成…", style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        if (!state.running && state.note?.includesLocalFacts == false) {
            Text("旧版报告。点「用 AI 解读」可用本机统计更新主要观察。",
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        val body = state.draft.ifBlank { state.note?.text.orEmpty() }
        if (body.isNotBlank()) Text(body, style = EcoSenseTypography.bodyChat, color = colors.text,
            modifier = Modifier.testTag("analysis_report_text"))
        state.error?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.muted) }
        state.note?.sourceIds?.takeIf { it.isNotEmpty() }?.let { AdvisorReferences(it, references, onReference) }
    }
}

@Composable
internal fun AnalysisStat(label: String, value: Double, modifier: Modifier) {
    val colors = EcoSenseTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(formatReading(value), style = EcoSenseTypography.tabularXs, color = colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecordTrend(rows: List<Measurement>, hasTimestamps: Boolean) {
    val colors = EcoSenseTheme.colors
    val ordered = remember(rows) { rows.sortedBy { it.timestamp } }
    val low = remember(ordered) { ordered.minOf { it.value } }
    val high = remember(ordered) { ordered.maxOf { it.value } }
    val points = remember(ordered) {
        val stride = ((ordered.size + 399) / 400).coerceAtLeast(1)
        if (stride == 1) ordered else ordered.chunked(stride).flatMap { chunk ->
            listOf(chunk.minBy { it.value }, chunk.maxBy { it.value }).distinct().sortedBy { it.timestamp }
        }
    }
    val start = ordered.first().timestamp
    val end = ordered.last().timestamp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("最小 ${formatReading(low)}", style = EcoSenseTypography.tabularXs, color = colors.muted)
        Text("最大 ${formatReading(high)}", style = EcoSenseTypography.tabularXs, color = colors.muted)
    }
    Canvas(Modifier.fillMaxWidth().height(130.dp).testTag("analysis_chart")) {
        val padding = 8.dp.toPx()
        val width = (size.width - 2 * padding).coerceAtLeast(0f)
        val height = (size.height - 2 * padding).coerceAtLeast(0f)
        repeat(3) { row ->
            val y = padding + height * row / 2
            drawLine(colors.divider, Offset(padding, y), Offset(padding + width, y), 1.dp.toPx())
        }
        val path = Path()
        points.forEachIndexed { index, reading ->
            val x = when {
                points.size == 1 -> 0.5
                hasTimestamps && end > start -> (reading.timestamp - start).toDouble() / (end - start).toDouble()
                else -> index.toDouble() / (points.size - 1)
            }
            val y = if (high > low) (reading.value - low) / (high - low) else 0.5
            val p = Offset(padding + width * x.toFloat(), padding + height * (1 - y.toFloat()))
            if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            if (points.size <= 18) drawCircle(colors.chartStroke, 2.8.dp.toPx(), p)
        }
        drawPath(path, colors.chartStroke, style = Stroke(1.9.dp.toPx()))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (hasTimestamps) formatRecordTime(start) else "第 1 行",
            style = EcoSenseTypography.tabularXs, color = colors.muted)
        if (rows.size > 1) Text(if (hasTimestamps) formatRecordTime(end) else "第 ${rows.size} 行",
            style = EcoSenseTypography.tabularXs, color = colors.muted)
    }
}

internal fun formatReading(value: Double): String = when {
    !value.isFinite() -> "—"
    value == 0.0 -> "0"
    value != 0.0 && (kotlin.math.abs(value) < 0.001 || kotlin.math.abs(value) >= 1_000_000) ->
        String.format(Locale.US, "%.2e", value)
    else -> String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.').ifEmpty { "0" }
}
