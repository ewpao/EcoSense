package com.ecosense.app.feature.advisor

import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.feature.monitor.noiseLabParameters
import com.ecosense.app.feature.monitor.simulationNumber
import com.ecosense.app.feature.monitor.TeachingSimulation
import com.ecosense.app.feature.monitor.usesMeasuredBaseline
import com.ecosense.app.feature.monitor.usesDistanceModel
import kotlinx.serialization.Serializable

@Serializable
internal data class AiExperimentAttachment(val summary: AiExperimentSummary, val localTitle: String)

@Serializable
internal data class AiExperimentSummary(
    val ref: String,
    val factor: PollutionType,
    val before: Double,
    val after: Double,
    val reduction: Double,
    val unit: String,
    val conditions: String?,
    val measuredBaseline: Boolean = false,
    val modelId: String? = null,
    val parameters: Map<String, String> = emptyMap()
)

internal data class ExperimentComparison(
    val baseline: AiExperimentSummary,
    val target: AiExperimentSummary,
    val comparable: Boolean,
    val reductionDifference: Double? = null,
    val changedParameters: List<String> = emptyList(),
    val conditionsDiffer: Boolean = false
) {
    val changeUnit: String get() = baseline.changeUnit()
    val incompatibility: String
        get() = "${baseline.ref} 与 ${target.ref} 的因子、模型或单位不同或缺失，无法直接比较降幅。"
    val conditionsNote: String
        get() = "基线或模型参数存在差别，两个结果可分别解读，单项措施的效果需要在相同条件下对照。"
}

internal fun compareExperiments(experiments: List<AiExperimentSummary>): List<ExperimentComparison> {
    val baseline = experiments.firstOrNull() ?: return emptyList()
    return experiments.drop(1).map { target ->
        val comparable = baseline.factor == target.factor && baseline.unit.isNotBlank() &&
            baseline.unit == target.unit && baseline.modelId != null && baseline.modelId == target.modelId
        if (!comparable) return@map ExperimentComparison(baseline, target, comparable = false)
        val changes = (baseline.parameters.keys + target.parameters.keys).filter { key ->
            baseline.parameters[key] != target.parameters[key]
        }
        ExperimentComparison(baseline, target, comparable = true,
            reductionDifference = (target.reduction - baseline.reduction).takeIf(Double::isFinite),
            changedParameters = changes,
            conditionsDiffer = changes.isNotEmpty() || baseline.measuredBaseline != target.measuredBaseline ||
                baseline.before != target.before)
    }
}

internal fun AiExperimentSummary.changeUnit() = if (unit == "dB(A)") "dB" else unit

internal fun AiExperimentSummary.formatValue(value: Double, unit: String = this.unit): String =
    if (factor == PollutionType.NOISE) formatAiNumber(value, unit) else simulationNumber(value)

internal fun interface AiExperimentSource {
    suspend fun load(ids: List<String>): List<AiExperimentAttachment>
}

internal class RepositoryAiExperimentSource(private val repository: ExperimentRepository) : AiExperimentSource {
    override suspend fun load(ids: List<String>): List<AiExperimentAttachment> = ids.mapIndexed { index, id ->
        val experiment = repository.getExperimentById(id) ?: throw AiFailure("experiments_missing")
        AiExperimentAttachment(experiment.summaryForAi("E${index + 1}"), experiment.title)
    }
}

internal fun Experiment.summaryForAi(ref: String): AiExperimentSummary {
    val reduction = beforeValue - afterValue
    if (!beforeValue.isFinite() || !afterValue.isFinite() || !reduction.isFinite()) {
        throw AiFailure("experiment_read")
    }
    val simulation = TeachingSimulation.forExperiment(this)
    val restored = simulation?.let { it.restore(this) ?: throw AiFailure("experiment_read") }
    val rawParameters = parameters.associate { it.paramKey to it.paramValue }
    val noise = noiseLabParameters()
    val parameterLabels = simulation?.fields?.associate { field ->
        field.label to "${simulationNumber(rawParameters.getValue(field.key))} ${field.unit}".trimEnd()
    } ?: noise?.let { params ->
        buildMap {
            if (!usesMeasuredBaseline) put("参考声级", "${formatAiNumber(params.l0Db, "dB")} dB")
            if (!usesMeasuredBaseline || usesDistanceModel) {
                put("参考距离", "${simulationNumber(params.r0Meters)} m")
                put("接收距离", "${simulationNumber(params.rMeters)} m")
            }
            put("隔声屏障", if (params.barrierOn) "开启" else "关闭")
            if (params.barrierOn) put("插入损失", "${formatAiNumber(params.insertionLossDb, "dB")} dB")
        }
    }.orEmpty()
    val conditions = if (simulation != null && restored != null) {
        val settings = parameterLabels.entries.joinToString("，") { "${it.key} ${it.value}" }
        "${simulation.modelName}。对比指标为${simulation.metric}。$settings。${restored.details.joinToString(" ")}"
    } else noise?.let { params ->
        fun db(value: Double) = formatAiNumber(value, "dB")
        val description = when {
            usesMeasuredBaseline && !usesDistanceModel -> "同一接收点的 LAeq 基线。"
            usesMeasuredBaseline -> "实测基线 LAeq 的原测距 ${params.r0Meters} m，目标测距 ${params.rMeters} m。"
            else -> "自由声场点声源。参考声级 ${db(params.l0Db)} dB（距声源 ${params.r0Meters} m），接收距离 ${params.rMeters} m。"
        }
        description + if (params.barrierOn) {
            "屏障开启，插入损失设定为 ${db(params.insertionLossDb)} dB。"
        } else "屏障关闭。"
    }
    return AiExperimentSummary(ref, pollutionType, beforeValue, afterValue, reduction,
        simulation?.unit ?: unit.takeIf { it in setOf("dB", "dB(A)", "lx", "m/s²", "℃", "V/m", "A/m", "μT", "W/m²") }.orEmpty(),
        conditions, usesMeasuredBaseline, simulation?.name ?: noise?.let { "noise:$usesDistanceModel" }, parameterLabels)
}

internal fun experimentFacts(summary: AiExperimentSummary): String {
    fun reading(value: Double): String {
        return "${summary.formatValue(value)} ${summary.unit}".trimEnd()
    }
    return buildString {
        appendLine("${summary.ref} · ${summary.factor.labelZh} · ${if (summary.measuredBaseline) "实测基线与模型预测" else "教学模拟"}")
        if (summary.measuredBaseline) {
            append("基线实测 ${reading(summary.before)}，模型预测 ${reading(summary.after)}，预测降幅 ${formatAiNumber(summary.reduction, "dB")} dB。")
        } else {
            append("治理前 ${reading(summary.before)}，治理后 ${reading(summary.after)}，前值减后值 ${reading(summary.reduction)}。")
        }
        summary.conditions?.let { appendLine(); append(it) }
    }
}
