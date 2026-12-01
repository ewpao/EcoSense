package com.ecosense.app.feature.advisor

import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.feature.monitor.noiseLabParameters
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
    val conditions: String?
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
    val conditions = noiseLabParameters()?.let { params ->
        fun db(value: Double) = formatAiNumber(value, "dB")
        "自由声场点声源。参考声级 ${db(params.l0Db)} dB（距声源 ${params.r0Meters} m），" +
            "接收距离 ${params.rMeters} m。" + if (params.barrierOn) {
            "屏障开启，插入损失设定为 ${db(params.insertionLossDb)} dB。"
        } else "屏障关闭。"
    }
    return AiExperimentSummary(ref, pollutionType, beforeValue, afterValue, reduction,
        unit.takeIf { it in setOf("dB", "dB(A)", "lx", "m/s²", "℃", "V/m", "A/m", "μT", "W/m²") }.orEmpty(),
        conditions)
}

internal fun experimentFacts(summary: AiExperimentSummary): String {
    fun reading(value: Double) = "${formatAiNumber(value, summary.unit)} ${summary.unit}".trimEnd()
    return buildString {
        appendLine("${summary.ref} · ${summary.factor.labelZh} · 教学模拟")
        append("治理前 ${reading(summary.before)}，治理后 ${reading(summary.after)}，前值减后值 ${reading(summary.reduction)}。")
        summary.conditions?.let { appendLine(); append(it) }
    }
}
