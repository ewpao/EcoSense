package com.ecosense.app.feature.monitor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.formatRecordTime
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.glassCard

internal data class NoiseGovernancePicker(
    val retest: Boolean,
    val pointId: String?,
    val sessions: List<MonitoringSession>,
    val onPick: (String) -> Unit
)

internal data class ExperimentPlanPicker(
    val plans: List<Experiment>,
    val selectedId: String?,
    val onPick: (String) -> Unit
)

private enum class GovernanceStep(val title: String) {
    BASELINE("治理基线"), PREDICT("模拟方案"), RETEST("复测验证")
}

@Composable
internal fun NoiseGovernanceWorkspace(
    viewModel: NoiseLabViewModel,
    monitor: MonitorViewModel,
    pointId: String?,
    sessions: List<MonitoringSession>,
    plans: List<Experiment>,
    monitoring: Boolean,
    onPick: (NoiseGovernancePicker) -> Unit,
    onPickPlan: (ExperimentPlanPicker) -> Unit,
    onReview: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = EcoSenseTheme.colors
    LaunchedEffect(pointId, state.saving, state.awaitingRetest) { viewModel.changePoint(pointId) }
    if (state.draftPointId != pointId) {
        Text("正在切换实验地点…", color = colors.muted, style = EcoSenseTypography.bodyMedium)
        return
    }
    val plan = state.savedExperiment
    val baseline = state.baseline
    val busy = state.saving || state.awaitingRetest
    val canPredict = state.teaching || baseline != null || plan != null
    val measured = plan?.usesMeasuredBaseline ?: (baseline != null)
    val suggested = when {
        plan?.usesMeasuredBaseline == true -> GovernanceStep.RETEST
        canPredict -> GovernanceStep.PREDICT
        else -> GovernanceStep.BASELINE
    }
    val stepScope = "${pointId.orEmpty()}|${suggested.name}|${plan?.id.orEmpty()}|${baseline?.session?.id.orEmpty()}|"
    var viewedStep by rememberSaveable { mutableStateOf<String?>(null) }
    val chosenStep = GovernanceStep.entries.firstOrNull { viewedStep == stepScope + it.name }
    val current = if (state.awaitingRetest) GovernanceStep.RETEST else chosenStep ?: suggested
    fun show(step: GovernanceStep) { viewedStep = stepScope + step.name }
    val verification = remember(plan, baseline, state.retest) { plan?.noiseVerification(baseline, state.retest) }

    if (plans.isNotEmpty() || plan != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (plans.isNotEmpty()) LabTextAction("已保存方案", {
                onPickPlan(ExperimentPlanPicker(plans, plan?.id) { viewModel.reopen(it, pointId) })
            }, !busy, "lab_saved_plans")
            if (plan != null) LabTextAction("新建", { viewModel.startNew(pointId) }, !busy, "lab_start_new")
        }
    }
    GovernanceStepCard(GovernanceStep.BASELINE, current, when {
        baseline != null -> "${formatReading(baseline.leq)} dB(A) · ${baseline.session.displayTitle()}"
        plan?.usesMeasuredBaseline == true -> "${formatReading(plan.beforeValue)} dB(A) · 原记录已不可用"
        state.teaching || plan != null -> "教学预设"
        else -> "待选择"
    }, enabled = !busy, onOpen = { show(GovernanceStep.BASELINE) }) {
        if (baseline != null) NoiseBaselineDetails(baseline)
        if (plan == null) {
            val available = sessions.filter { it.couldBeNoiseBaseline(pointId) }
            if (baseline == null && !state.teaching) Text(
                if (available.isEmpty()) "此地点暂无可用的 LAeq 记录。" else "选择此地点的 LAeq 记录。",
                color = colors.muted, style = EcoSenseTypography.bodyMedium
            )
            GlassDialogButton(if (baseline == null) "选择治理前记录" else "更换基线", {
                onPick(NoiseGovernancePicker(false, pointId, available) { viewModel.chooseBaseline(it, pointId) })
            }, enabled = !busy && available.isNotEmpty(), primary = available.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("lab_pick_baseline"))
            if (!state.teaching) LabTextAction("使用教学预设", { viewModel.useTeaching(pointId) }, !busy, "lab_teaching")
        }
    }
    GovernanceStepCard(GovernanceStep.PREDICT, current,
        if (plan != null) "预测 ${formatReading(plan.afterValue)} ${plan.unit}" else if (canPredict) "待保存" else "待设定",
        enabled = canPredict && !busy, onOpen = { show(GovernanceStep.PREDICT) }) {
        if (plan == null && canPredict) NoisePredictionControls(state, viewModel, pointId)
        if (plan != null) {
            LabMetrics(plan.beforeValue, plan.afterValue, plan.beforeValue - plan.afterValue, plan.unit, plan.usesMeasuredBaseline)
            LabDisclosure("模型条件") {
                Text(plan.assumptionsNote, color = colors.muted, style = EcoSenseTypography.labelXs)
            }
        }
    }
    if (measured || !canPredict) {
        GovernanceStepCard(GovernanceStep.RETEST, current, when {
            state.awaitingRetest && monitoring -> "采集中"
            state.awaitingRetest -> "正在处理"
            verification != null -> "实测 ${formatReading(verification.after.leq)} dB(A)"
            plan != null && baseline == null -> "基线不可用"
            else -> "待复测"
        }, enabled = plan != null && !busy, onOpen = { show(GovernanceStep.RETEST) }) {
            if (plan != null) NoiseRetestControls(state, verification, monitor, viewModel, pointId, sessions, monitoring, onPick)
        }
    }
    if (plan != null) GlassDialogButton("查看实验分析", { onReview(plan.id) }, enabled = !busy,
        primary = verification != null || !measured, modifier = Modifier.fillMaxWidth().testTag("lab_review"))
    state.error?.let { Text(it, color = colors.alert, style = EcoSenseTypography.bodyMedium, modifier = Modifier.testTag("lab_error")) }
}

@Composable
private fun GovernanceStepCard(
    step: GovernanceStep,
    current: GovernanceStep,
    summary: String,
    enabled: Boolean,
    onOpen: () -> Unit,
    body: @Composable () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val expanded = step == current
    Column(Modifier.fillMaxWidth().flatGlassControl(selected = expanded, cornerRadius = EcoSenseRadii.MenuItem)
        .testTag("lab_step_card_${step.name.lowercase()}")) {
        val activation = if (enabled && !expanded) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier
        Row(Modifier.fillMaxWidth().then(activation)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .testTag("lab_step_${step.name.lowercase()}").padding(horizontal = 13.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${step.ordinal + 1}", color = if (expanded) colors.text else colors.muted,
                style = EcoSenseTypography.tabularXs)
            Text(step.title, color = if (expanded || enabled) colors.text else colors.muted,
                style = EcoSenseTypography.bodyMedium, maxLines = 1)
            Text(summary, color = colors.muted, style = EcoSenseTypography.labelXs,
                modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!expanded && enabled) Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.muted)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, bottom = 12.dp)
            .testTag("lab_step_body_${step.name.lowercase()}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HorizontalDivider(color = colors.divider)
            body()
        }
    }
}

@Composable
private fun NoiseRetestControls(
    state: NoiseLabState,
    verification: NoiseVerification?,
    monitor: MonitorViewModel,
    viewModel: NoiseLabViewModel,
    pointId: String?,
    sessions: List<MonitoringSession>,
    monitoring: Boolean,
    onPick: (NoiseGovernancePicker) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val baseline = state.baseline
    if (baseline == null) {
        Text("原始基线记录已不可用。", color = colors.muted, style = EcoSenseTypography.bodyMedium)
        return
    }
    val busy = state.saving || state.awaitingRetest
    fun pick() = onPick(NoiseGovernancePicker(true, pointId, sessions.filter(baseline::canRetestWith)) {
        viewModel.linkRetest(it)
    })
    val startOrStop = {
        if (state.awaitingRetest) monitor.stopMonitoring()
        else viewModel.startRetest(monitor::startNoiseRetest)
    }
    if (verification != null && !state.awaitingRetest) {
        NoiseVerificationDetails(verification, framed = false)
        LabDisclosure("复测选项", "lab_retest_options") {
            GlassDialogButton("重新复测", startOrStop, enabled = !busy && !monitoring, modifier = Modifier.fillMaxWidth().testTag("lab_start_retest"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LabTextAction("更换记录", ::pick, !busy && !monitoring, "lab_pick_retest")
                LabTextAction("解除关联", { viewModel.linkRetest(null) }, !busy, "lab_unlink_retest")
            }
        }
    } else {
        GlassDialogButton(when {
            state.awaitingRetest && monitoring -> "停止并保存"
            state.awaitingRetest -> "正在处理…"
            else -> "开始复测"
        }, startOrStop, enabled = !state.saving && (state.awaitingRetest == monitoring), primary = true,
            modifier = Modifier.fillMaxWidth().testTag("lab_start_retest"))
        if (!state.awaitingRetest) LabTextAction("关联已有记录", ::pick, !busy && !monitoring, "lab_pick_retest")
    }
}

@Composable
private fun NoisePredictionControls(state: NoiseLabState, viewModel: NoiseLabViewModel, pointId: String?) {
    val colors = EcoSenseTheme.colors
    val params = state.parameters
    val measured = state.baseline != null
    if (!measured) {
        LabSlider("参考声级（1 m）", "dB", params.l0Db, 60..110, "lab_l0", !state.saving) {
            viewModel.setParameters(params.copy(l0Db = it))
        }
        LabSlider("接收距离", "m", params.rMeters, 2..50, "lab_distance", !state.saving) {
            viewModel.setParameters(params.copy(rMeters = it))
        }
    }
    LabSwitch("隔声屏障", params.barrierOn, !state.saving, "lab_barrier") {
        viewModel.setParameters(params.copy(barrierOn = it))
    }
    if (params.barrierOn) {
        LabSlider("预估插入损失", "dB", params.insertionLossDb, 0..20, "lab_loss", !state.saving) {
            viewModel.setParameters(params.copy(insertionLossDb = it))
        }
    }
    if (measured) {
        LabDisclosure(if (state.useDistance) "测点 · 距离模型" else "测点 · 同一位置", "lab_distance_options") {
            LabSwitch("模拟移动测点", state.useDistance, !state.saving, "lab_distance_mode", viewModel::setDistanceMode)
            if (state.useDistance) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DistanceField("原测距 (m)", state.originalDistance, viewModel::setOriginalDistance, !state.saving,
                        Modifier.weight(1f).testTag("lab_original_distance"))
                    DistanceField("目标测距 (m)", state.targetDistance, viewModel::setTargetDistance, !state.saving,
                        Modifier.weight(1f).testTag("lab_target_distance"))
                }
            }
        }
    }
    val result = remember(state.modelParameters, measured, state.useDistance) { state.result }
    if (result != null) {
        LabMetrics(result.lpBeforeDb, result.lpAfterDb, result.reductionDb, if (measured) "dB(A)" else "dB", measured)
        LabDisclosure(if (result.curve.isEmpty()) "模型条件" else "图表与模型条件", "lab_model_details") {
            if (result.curve.isNotEmpty()) {
                LabVisuals(requireNotNull(state.modelParameters), result, showScene = !measured, measured = measured)
            }
            Text(result.assumptionsNote, color = colors.muted, style = EcoSenseTypography.labelXs)
        }
    } else Text("填写 1–50 m 的原测距和目标测距后计算。", color = colors.muted, style = EcoSenseTypography.labelXs)
    GlassDialogButton(if (state.saving) "保存中…" else "保存方案", { viewModel.save(pointId) },
        enabled = result != null && !state.saving, primary = true, modifier = Modifier.fillMaxWidth().testTag("lab_save"))
}

@Composable
private fun LabTextAction(label: String, onClick: () -> Unit, enabled: Boolean, tag: String) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        Text(label, style = EcoSenseTypography.labelXs)
    }
}

@Composable
internal fun LabDisclosure(label: String, tag: String? = null, body: @Composable () -> Unit) {
    val colors = EcoSenseTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }
            .semantics { stateDescription = if (open) "已展开" else "已收起" }
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .heightIn(min = 40.dp).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = colors.muted, style = EcoSenseTypography.labelXs, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                null, Modifier.size(16.dp), tint = colors.muted)
        }
        if (open) body()
    }
}

@Composable
private fun LabSwitch(label: String, checked: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = EcoSenseTypography.bodyMedium, color = colors.text)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun DistanceField(label: String, value: String, change: (String) -> Unit, enabled: Boolean, modifier: Modifier) {
    OutlinedTextField(value, change, modifier, label = { Text(label) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
private fun NoiseBaselineDetails(baseline: NoiseRecordContext) {
    val colors = EcoSenseTheme.colors
    Column(Modifier.fillMaxWidth().testTag("lab_baseline_summary"),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(baseline.session.displayTitle(), color = colors.text, style = EcoSenseTypography.bodyMedium)
        Text("LAeq ${formatReading(baseline.leq)} dB(A) · ${baseline.stats.sampleCount} 个有效读数",
            color = colors.text, style = EcoSenseTypography.bodyMedium)
        LabDisclosure("测量条件与统计", "lab_baseline_details") {
            Text(baseline.conditions.joinToString(" · "), color = colors.muted, style = EcoSenseTypography.labelXs)
            baseline.stats.standardDeviation?.let { Text("标准差 ${formatReading(it)} dB",
                color = colors.muted, style = EcoSenseTypography.labelXs) }
            baseline.stats.weightedMean?.let { Text("时长加权算术均值 ${formatReading(it)} dB(A)",
                color = colors.muted, style = EcoSenseTypography.labelXs) }
        }
    }
}

@Composable
internal fun NoiseVerificationDetails(verification: NoiseVerification, framed: Boolean = true) {
    val colors = EcoSenseTheme.colors
    val surface = if (framed) Modifier.glassCard().padding(12.dp) else Modifier
    Column(Modifier.fillMaxWidth().then(surface).testTag("lab_verification"),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (framed) Text("预测与实测", color = colors.text, style = EcoSenseTypography.stationCapsule)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(verification.after.session.displayTitle(), modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.text, style = EcoSenseTypography.bodyMedium)
            if (framed) Text("${formatReading(verification.after.leq)} dB(A)",
                color = colors.muted, style = EcoSenseTypography.tabularXs)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Triple("预测降幅", verification.predictedReduction, "predicted"),
                Triple("实测降幅", verification.measuredReduction, "measured"),
                Triple("实测 − 预测", verification.measuredMinusPrediction, "difference")).forEach { (label, value, id) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val sign = if (id == "difference" && value > 0) "+" else ""
                    Text("$sign${formatReading(value)} dB", color = colors.text, style = EcoSenseTypography.bodyMedium,
                        maxLines = 1, modifier = Modifier.testTag("lab_verification_$id"))
                    Text(label, color = colors.muted, style = EcoSenseTypography.labelXs)
                }
            }
        }
        val detailLabel = if (verification.warnings.isEmpty()) "测量条件与图表"
            else "图表与测量提示 · ${verification.warnings.size} 项"
        val details: @Composable () -> Unit = {
            Text("复测 LAeq ${formatReading(verification.after.leq)} dB(A) · ${verification.after.conditions.joinToString(" · ")}",
                color = colors.muted, style = EcoSenseTypography.labelXs)
            if (verification.before.rows.isNotEmpty() && verification.after.rows.isNotEmpty()) {
                ComparisonPlot(verification.before.rows, verification.after.rows, "dB(A)",
                    verification.before.hasKnownTime && verification.after.hasKnownTime, verification.prediction)
            }
            verification.warnings.forEach { Text(it, color = colors.muted, style = EcoSenseTypography.labelXs) }
            Text("请核对主要声源、仪器和测点是否一致。", color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        if (framed) {
            HorizontalDivider(color = colors.divider)
            Text("图表与测量条件", color = colors.text, style = EcoSenseTypography.stationCapsule)
            details()
        } else LabDisclosure(detailLabel, "lab_verification_details", body = details)
    }
}

@Composable
internal fun ExperimentPlanDialog(request: ExperimentPlanPicker, onDismiss: () -> Unit) {
    val colors = EcoSenseTheme.colors
    GlassDialog("已保存方案", onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(request.plans, key = { it.id }) { plan ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GlassDialogButton(plan.title, { request.onPick(plan.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth().testTag("lab_reopen_${plan.id}"), primary = plan.id == request.selectedId)
                    val mode = if (plan.usesMeasuredBaseline) "实测基线" else "教学预设"
                    val simulation = TeachingSimulation.forExperiment(plan)
                    val prediction = if (simulation != null) "${simulation.metric} ${simulationNumber(plan.afterValue)}" else
                        "预测 ${formatReading(plan.afterValue)}"
                    Text("$mode · $prediction ${plan.unit}",
                        color = colors.muted, style = EcoSenseTypography.labelXs)
                }
            }
        }
        GlassDialogButton("完成", onDismiss)
    }
}

@Composable
internal fun NoiseGovernanceRecordDialog(request: NoiseGovernancePicker, onDismiss: () -> Unit) {
    val colors = EcoSenseTheme.colors
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var through by rememberSaveable { mutableStateOf<Long?>(null) }
    var limit by rememberSaveable(from, through) { mutableIntStateOf(RECORD_PAGE_SIZE) }
    val window = historySessionFilter(PollutionType.NOISE, request.pointId, from, through)
    val records = remember(request.sessions, window) { request.sessions.filter { window.containsStart(it.startTime) } }
    GlassDialog(if (request.retest) "关联治理后记录" else "选择治理前记录", onDismiss) {
        RecordHistoryFilter(from, through) { start, end -> from = start; through = end }
        if (records.isEmpty()) Text("此范围内没有可选的 dB(A) 记录。", color = colors.muted, style = EcoSenseTypography.bodyMedium)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(records.take(limit), key = { it.id }) { record ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    GlassDialogButton(record.displayTitle(), { request.onPick(record.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth().testTag("lab_choose_${record.id}"))
                    Text("${formatRecordTime(record.startTime)} · ${record.sourceLabel()} · ${if (record.calibrated) "已校准" else "未校准"}",
                        color = colors.muted, style = EcoSenseTypography.labelXs)
                }
            }
        }
        if (records.size > limit) GlassDialogButton("加载更多记录", { limit += RECORD_PAGE_SIZE })
        GlassDialogButton("取消", onDismiss)
    }
}
