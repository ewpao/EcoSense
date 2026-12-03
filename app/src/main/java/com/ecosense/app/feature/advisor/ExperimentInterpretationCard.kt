package com.ecosense.app.feature.advisor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import kotlin.math.abs

@Composable
internal fun ExperimentInterpretationCard(
    experiments: List<AiExperimentAttachment>,
    status: String?,
    modifier: Modifier = Modifier
) {
    val colors = EcoSenseTheme.colors
    val comparisons = compareExperiments(experiments.map(AiExperimentAttachment::summary))
    Column(
        Modifier.fillMaxWidth().glassCard(cornerRadius = EcoSenseRadii.AssistantBubble)
            .padding(horizontal = 16.dp, vertical = 14.dp).then(modifier),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("实验解读", Modifier.weight(1f), style = EcoSenseTypography.stationCapsule, color = colors.text)
            if (status != null) Text(status, color = colors.muted, style = EcoSenseTypography.labelXs)
        }
        experiments.forEachIndexed { index, attachment ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            ExperimentOverview(attachment)
        }
        if (comparisons.isNotEmpty()) {
            HorizontalDivider(color = colors.divider)
            Text("降幅对比", style = EcoSenseTypography.stationCapsule, color = colors.text)
            comparisons.forEach { ExperimentComparisonRow(it) }
        }
        Text("现场评价以符合条件的实测记录为依据。", color = colors.muted, style = EcoSenseTypography.labelXs)
    }
}

@Composable
internal fun ExperimentAttachmentSummary(experiments: List<AiExperimentAttachment>) {
    val colors = EcoSenseTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).testTag("ai_experiment_attachments"),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (experiment in experiments) {
            val title = experiment.localTitle.ifBlank { experiment.summary.factor.labelZh }
            Text("${experiment.summary.ref} · $title", style = EcoSenseTypography.labelXs,
                color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class ExperimentMetric(val label: String, val value: String, val unit: String)

@Composable
private fun ExperimentOverview(attachment: AiExperimentAttachment) {
    val colors = EcoSenseTheme.colors
    val summary = attachment.summary
    val unit = summary.unit
    val deltaLabel = when {
        summary.reduction > 0.0 -> "降低量"
        summary.reduction < 0.0 -> "升高量"
        else -> "前后差"
    }
    val metrics = listOf(
        ExperimentMetric(if (summary.measuredBaseline) "实测基线" else "模拟前", summary.formatValue(summary.before), unit),
        ExperimentMetric(if (summary.measuredBaseline) "模型预测" else "模拟后", summary.formatValue(summary.after), unit),
        ExperimentMetric(deltaLabel, summary.formatValue(abs(summary.reduction), summary.changeUnit()), summary.changeUnit())
    )
    Column(Modifier.fillMaxWidth().testTag("ai_experiment_summary_${summary.ref}"), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("${summary.ref} · ${summary.factor.labelZh}", color = colors.muted, style = EcoSenseTypography.labelXs)
        if (attachment.localTitle.isNotBlank()) {
            Text(attachment.localTitle, color = colors.text, style = EcoSenseTypography.bodyMedium)
        }
        ExperimentMetrics(metrics)
        if (!summary.conditions.isNullOrBlank() || summary.parameters.isNotEmpty()) {
            ExperimentDetails("参数与适用条件", "ai_experiment_details_${summary.ref}") {
                if (!summary.conditions.isNullOrBlank()) {
                    Text(summary.conditions, color = colors.muted, style = EcoSenseTypography.bodyMedium)
                } else {
                    summary.parameters.forEach { (label, value) ->
                        Text("$label · $value", color = colors.muted, style = EcoSenseTypography.labelXs)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentMetrics(metrics: List<ExperimentMetric>) {
    val colors = EcoSenseTheme.colors
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("ai_experiment_metrics")) {
        if (maxWidth < (240 * fontScale).dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                metrics.forEach { metric ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(metric.label, Modifier.weight(1f), color = colors.muted, style = EcoSenseTypography.labelXs)
                        Text(listOf(metric.value, metric.unit).filter(String::isNotBlank).joinToString(" "),
                            color = colors.text, style = EcoSenseTypography.tabularXs)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                metrics.forEach { metric ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(metric.label, color = colors.muted, style = EcoSenseTypography.labelXs)
                        Text(metric.value, color = colors.text, style = EcoSenseTypography.stationCapsule)
                        if (metric.unit.isNotBlank()) Text(metric.unit, color = colors.muted, style = EcoSenseTypography.labelXs)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentComparisonRow(comparison: ExperimentComparison) {
    val colors = EcoSenseTheme.colors
    val first = comparison.baseline
    val second = comparison.target
    val title = "${second.ref} − ${first.ref}"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!comparison.comparable) {
            Text(comparison.incompatibility, color = colors.muted, style = EcoSenseTypography.labelXs)
            return@Column
        }
        val delta = comparison.reductionDifference?.let { difference ->
            val sign = if (difference > 0.0) "+" else ""
            "$sign${formatAiNumber(difference, comparison.changeUnit)} ${comparison.changeUnit}"
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = colors.text, style = EcoSenseTypography.bodyMedium)
            Text(delta ?: "无法计算", color = colors.text, style = EcoSenseTypography.tabularXs,
                modifier = Modifier.testTag("ai_experiment_comparison_${first.ref}_${second.ref}"))
        }
        if (comparison.conditionsDiffer) {
            val changed = comparison.changedParameters
            if (changed.isNotEmpty()) {
                ExperimentDetails("参数差异 · ${changed.size} 项", "ai_experiment_difference_${first.ref}_${second.ref}") {
                    changed.forEach { parameter ->
                        val before = first.parameters[parameter] ?: "未记录"
                        val after = second.parameters[parameter] ?: "未记录"
                        Text("$parameter · $before → $after", color = colors.muted, style = EcoSenseTypography.labelXs)
                    }
                }
            }
            Text("基线或参数有差异，单项措施效果需在相同条件下对照。", color = colors.muted,
                style = EcoSenseTypography.labelXs)
        }
    }
}

@Composable
private fun ExperimentDetails(title: String, tag: String, content: @Composable () -> Unit) {
    val colors = EcoSenseTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(tag)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(role = Role.Button) { expanded = !expanded },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, Modifier.weight(1f), style = EcoSenseTypography.labelXs, color = colors.text)
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null,
            modifier = Modifier.size(18.dp), tint = colors.muted)
    }
    if (expanded) content()
}
