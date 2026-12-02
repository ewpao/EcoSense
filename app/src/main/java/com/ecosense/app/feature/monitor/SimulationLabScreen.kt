package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@Composable
internal fun SimulationLabWorkspace(
    scope: SimulationScope,
    viewModel: SimulationLabViewModel,
    plans: List<Experiment>,
    onPlans: (List<Experiment>, String?) -> Unit,
    onReview: (String) -> Unit,
    history: @Composable () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val current by viewModel.state.collectAsStateWithLifecycle()
    val state = current.takeIf { it.scope == scope } ?: SimulationLabState(scope)
    val lab = scope.lab
    val available = remember(lab, plans) { plans.filter { TeachingSimulation.forExperiment(it) == lab } }
    val saved = state.saved?.let { open -> available.find { it.id == open.id } ?: open }
    val result = remember(lab, state.inputs, saved) {
        if (saved != null) lab.restore(saved) else state.inputs?.let(lab::parse)?.let(lab::evaluate)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.inputs == null) {
            GlassDialogButton(if (saved == null) "使用教学预设" else "新建方案", { viewModel.start(scope) },
                primary = saved == null, modifier = Modifier.testTag("simulation_start"))
        }
        if (available.isNotEmpty()) {
            GlassDialogButton("已保存方案", { onPlans(available, saved?.id) }, enabled = !state.saving,
                modifier = Modifier.testTag("simulation_plans"))
        }
    }
    if (state.inputs == null && saved == null) {
        Text("${lab.title} · 对比${lab.metric}", color = colors.text, style = EcoSenseTypography.bodyMedium)
    } else {
        Text(if (saved != null) "已保存 · ${saved.title}" else "模拟方案 · 教学预设",
            color = colors.text, style = EcoSenseTypography.stationCapsule)
        key(saved?.id) {
            if (result != null) {
                SimulationMetrics(lab, saved?.beforeValue ?: result.before, saved?.afterValue ?: result.after)
                if (saved == null) result.details.forEach { detail -> LabNote(detail) }
                else LabNote(saved.summaryText)
                val note = if (saved != null) saved.evaluationOutcome() else result.evaluationNote
                Text(note, style = EcoSenseTypography.labelXs, color = if (result.after == null) MaterialTheme.colorScheme.error else colors.muted,
                    modifier = Modifier.testTag("simulation_evaluation"))
            } else {
                LabNote(if (saved == null) "请检查输入范围，补齐参数后即可计算。" else "这份方案的参数无法绘制曲线。")
            }
            if (saved != null) {
                LabDisclosure("已保存参数", "simulation_parameters") { SavedSimulationParameters(saved) }
            } else {
                state.inputs?.let { inputs ->
                    LabDisclosure("调整参数", "simulation_parameters") {
                        SimulationInputs(lab, inputs, !state.saving) { field, text -> viewModel.edit(scope, field, text) }
                        (result?.scene as? SimulationScene.Vibration)?.let { scene ->
                            GlassDialogButton("将激励设为固有频率", {
                                viewModel.edit(scope, "frequency_hz", scene.naturalFrequencyHz.toString())
                            }, enabled = !state.saving, modifier = Modifier.testTag("simulation_use_natural_frequency"))
                        }
                        GlassDialogButton("恢复默认值", { viewModel.start(scope) }, enabled = !state.saving,
                            modifier = Modifier.testTag("simulation_reset"))
                    }
                }
            }
            result?.let {
                LabDisclosure("曲线与示意", "simulation_visuals") { SimulationVisuals(lab, it) }
            }
        }
        if (saved != null) {
            GlassDialogButton("查看实验分析", { onReview(saved.id) }, primary = true,
                modifier = Modifier.fillMaxWidth().testTag("simulation_review"))
        } else {
            state.error?.let { LabNote(it) }
            GlassDialogButton(if (state.saving) "正在保存…" else "保存方案", { viewModel.save(scope) },
                enabled = result?.after != null && !state.saving, primary = true,
                modifier = Modifier.fillMaxWidth().testTag("simulation_save"))
        }
    }
    LabDisclosure("模型与适用条件", "simulation_assumptions") { LabNote(saved?.assumptionsNote ?: lab.assumptions) }
    HorizontalDivider(color = colors.divider)
    LabDisclosure("历史记录与治理前后对比", "simulation_history", body = history)
}

@Composable
internal fun SimulationExperimentEvaluationCard(
    lab: TeachingSimulation,
    experiment: Experiment,
    onContinue: ((Experiment) -> Unit)?
) {
    val colors = EcoSenseTheme.colors
    val result = remember(lab, experiment) { lab.restore(experiment) }
    LabCard(Modifier.testTag("experiment_evaluation_card")) {
        Text("实验评价", color = colors.text, style = EcoSenseTypography.stationCapsule)
        LabNote("${experiment.title} · 教学模拟")
        SimulationMetrics(lab, experiment.beforeValue, experiment.afterValue)
        Text(experiment.evaluationOutcome(), color = colors.text, style = EcoSenseTypography.bodyMedium,
            modifier = Modifier.testTag("experiment_evaluation_outcome"))
        LabNote(experiment.summaryText)
        result?.let { SimulationVisuals(lab, it) }
        HorizontalDivider(color = colors.divider)
        Text("模型与适用条件", color = colors.text, style = EcoSenseTypography.stationCapsule)
        LabNote(experiment.assumptionsNote)
        Text("已保存参数", color = colors.text, style = EcoSenseTypography.stationCapsule)
        SavedSimulationParameters(experiment)
        if (result != null && onContinue != null) {
            LabContinueButton { onContinue(experiment) }
        }
    }
}

@Composable
private fun SimulationInputs(
    lab: TeachingSimulation,
    inputs: Map<String, String>,
    enabled: Boolean,
    onEdit: (String, String) -> Unit
) {
    val colors = EcoSenseTheme.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 268.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("治理参数" to lab.treatmentFields, "基线与测点" to lab.setupFields).forEach { (title, fields) ->
                Text(title, color = colors.text, style = EcoSenseTypography.stationCapsule)
                fields.chunked(columns).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { field ->
                            val value = inputs[field.key].orEmpty()
                            val invalid = field.parse(value) == null
                            OutlinedTextField(
                                value, { onEdit(field.key, it) }, Modifier.weight(1f).testTag("simulation_input_${field.key}"),
                                enabled = enabled, singleLine = true, isError = invalid,
                                label = { Text(field.label) },
                                suffix = { Text(field.unit, style = EcoSenseTypography.labelXs) },
                                supportingText = if (invalid) { { Text(field.rangeLabel, style = EcoSenseTypography.labelXs) } } else null,
                                keyboardOptions = KeyboardOptions(keyboardType =
                                    if (field.range.start < 0) KeyboardType.Ascii else KeyboardType.Decimal)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimulationMetrics(lab: TeachingSimulation, before: Double, after: Double?) {
    val colors = EcoSenseTheme.colors
    Text("${lab.metric} · ${lab.unit}", color = colors.muted, style = EcoSenseTypography.labelXs)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(lab.beforeLabel to before, lab.afterLabel to after, "前值减后值" to after?.let { before - it })
            .forEachIndexed { index, (label, value) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    LabNote(label)
                    Text(value?.let(::simulationNumber) ?: "—", color = colors.text, style = EcoSenseTypography.bodyMedium,
                        modifier = Modifier.testTag("simulation_metric_$index"))
                }
            }
    }
}

@Composable
private fun SavedSimulationParameters(experiment: Experiment) {
    experiment.parameters.forEach { parameter ->
        LabNote("${parameter.paramLabel} · ${simulationNumber(parameter.paramValue)} ${parameter.unit}")
    }
}

@Composable
private fun LabNote(text: String) {
    Text(text, color = EcoSenseTheme.colors.muted, style = EcoSenseTypography.labelXs)
}
