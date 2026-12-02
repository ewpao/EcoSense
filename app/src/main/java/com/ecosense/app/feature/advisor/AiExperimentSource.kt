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
    val measuredBaseline: Boolean = false
)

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
    val conditions = simulation?.let { lab ->
        val result = lab.restore(this) ?: throw AiFailure("experiment_read")
        val values = parameters.associate { it.paramKey to it.paramValue }
        val settings = lab.fields.joinToString("，") { "${it.label} ${simulationNumber(values.getValue(it.key))} ${it.unit}" }
        "${lab.modelName}。对比指标为${lab.metric}。$settings。${result.details.joinToString(" ")}"
    } ?: noiseLabParameters()?.let { params ->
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
        conditions, usesMeasuredBaseline)
}

internal fun experimentFacts(summary: AiExperimentSummary): String {
    fun reading(value: Double): String {
        val number = if (summary.factor == PollutionType.NOISE) formatAiNumber(value, summary.unit) else simulationNumber(value)
        return "$number ${summary.unit}".trimEnd()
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
