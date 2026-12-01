package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sampleStats
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

@Composable
internal fun MonitorRecordHistory(
    factor: PollutionType,
    pointId: String?,
    sessions: List<MonitoringSession>,
    viewModel: MonitorViewModel,
    onOpenAnalysis: (MonitoringSession) -> Unit,
    onComparePick: (RecordComparisonPickRequest) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var fromDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var throughDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val zone = ZoneId.systemDefault()
    val filter = remember(factor, pointId, fromDay, throughDay, zone) {
        historySessionFilter(factor, pointId, fromDay, throughDay, zone)
    }
    var limit by rememberSaveable(filter) { mutableIntStateOf(RECORD_PAGE_SIZE) }
    val filtered = remember(sessions, filter) { sessions.filter { filter.containsStart(it.startTime) } }
    var page by remember(filter, limit, sessions) { mutableStateOf<List<MonitoringSession>?>(null) }
    LaunchedEffect(filter, limit, sessions) {
        page = try {
            viewModel.loadHistoryPage(filter, limit)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            null
        }
    }
    val visible = page ?: filtered.take(limit)
    val selected = visible.firstOrNull { it.id == selectedId } ?: visible.firstOrNull()
    var record by remember(selected?.id) { mutableStateOf<MonitoringRecord?>(null) }
    var loadFailed by remember(selected?.id) { mutableStateOf(false) }
    LaunchedEffect(selected) {
        loadFailed = false
        record = try {
            selected?.let { viewModel.loadRecord(it.id) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            null
        }
        loadFailed = selected != null && record == null
    }

    RecordHistoryFilter(fromDay, throughDay) { start, end ->
        fromDay = start
        throughDay = end
    }
    if (selected == null) {
        val message = if (fromDay != null || throughDay != null) "所选日期范围内没有${factor.labelZh}记录。"
            else "此地点还没有${factor.labelZh}记录。"
        Text(message, color = colors.muted, style = EcoSenseTypography.bodyMedium)
        return
    }
    Text("历史记录 · ${filtered.size} 条", color = colors.text, style = EcoSenseTypography.stationCapsule)
    RecordSelectionStrip(visible, selected.id, "history_select") { selectedId = it.id }
    if (visible.size < filtered.size) {
        GlassDialogButton("加载更多记录", { limit += RECORD_PAGE_SIZE }, modifier = Modifier.testTag("history_load_more"))
    }
    when {
        loadFailed -> Text("读取这条记录失败。", color = colors.muted, style = EcoSenseTypography.bodyMedium)
        record != null -> record?.let { RecordStatisticsCard(it) { onOpenAnalysis(selected) } }
        else -> Text("正在读取这条记录…", color = colors.muted, style = EcoSenseTypography.labelXs)
    }
    if (visible.size >= 2) RecordComparisonCard(visible, fromDay, throughDay, viewModel::loadRecord, onComparePick)
}

@Composable
private fun RecordStatisticsCard(record: MonitoringRecord, onOpenAnalysis: () -> Unit) {
    val colors = EcoSenseTheme.colors
    val session = record.session
    val sampleStats = remember(record) { record.sampleStats() }
    Column(Modifier.fillMaxWidth().glassCard().padding(14.dp).testTag("history_statistics"),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("记录统计 · ${session.displayTitle()}", color = colors.text, style = EcoSenseTypography.stationCapsule)
        Text("${session.sourceLabel()} · ${session.unit} · ${sampleStats.sampleCount} 个有效读数",
            color = colors.muted, style = EcoSenseTypography.labelXs)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AnalysisStat("最小值", session.minValue, Modifier.weight(1f))
            AnalysisStat("最大值", session.maxValue, Modifier.weight(1f))
            AnalysisStat("算术均值", session.avgValue, Modifier.weight(1f))
        }
        session.leqValue?.let { AnalysisStat("等效声级 Leq · ${session.unit}", it, Modifier) }
        if (sampleStats.standardDeviation != null || sampleStats.weightedMean != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                sampleStats.standardDeviation?.let { AnalysisStat("标准差 · ${session.unit}", it, Modifier.weight(1f)) }
                sampleStats.weightedMean?.let {
                    AnalysisStat("时长加权算术均值 · ${session.unit}", it, Modifier.weight(1f))
                }
            }
        }
        GlassDialogButton("查看完整分析", onOpenAnalysis, modifier = Modifier.testTag("history_open_analysis"))
    }
}
