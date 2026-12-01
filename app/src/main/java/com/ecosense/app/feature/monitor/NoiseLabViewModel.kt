package com.ecosense.app.feature.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.formatRecordTime
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlParams
import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlResult
import java.util.UUID
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class NoiseLabState(
    val parameters: NoiseControlParams = NoiseControlParams(),
    val result: NoiseControlResult = NoiseControlModel.evaluate(parameters),
    val saving: Boolean = false,
    val savedExperimentId: String? = null,
    val savedPointId: String? = null,
    val error: String? = null
) {
    val saved: Boolean get() = savedExperimentId != null
}

internal class NoiseLabViewModel(private val repository: ExperimentRepository) : ViewModel() {
    private val _state = MutableStateFlow(NoiseLabState())
    val state = _state.asStateFlow()
    val history = repository.observeExperiments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setParameters(parameters: NoiseControlParams) {
        _state.update { current ->
            if (current.saving || current.parameters == parameters) current
            else current.copy(parameters = parameters, result = NoiseControlModel.evaluate(parameters),
                savedExperimentId = null, error = null)
        }
    }

    fun reset() = setParameters(NoiseControlParams())

    fun startNew() {
        _state.update { if (it.saving) it else NoiseLabState() }
    }

    fun save(pointId: String? = null) {
        val draft = _state.value
        if (draft.saving || (draft.saved && draft.savedPointId == pointId)) return
        _state.value = draft.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val time = System.currentTimeMillis()
                val parameters = draft.parameters
                val result = draft.result
                val id = UUID.randomUUID().toString()
                fun parameter(key: String, label: String, value: Double, unit: String = "") =
                    ExperimentParameter(experimentId = id, paramKey = key, paramLabel = label, paramValue = value, unit = unit)
                repository.saveExperiment(Experiment(
                    id = id, pollutionType = PollutionType.NOISE,
                    title = "噪声治理实验 · ${formatRecordTime(time)}",
                    modelName = NOISE_LAB_MODEL,
                    beforeValue = result.lpBeforeDb, afterValue = result.lpAfterDb, deltaValue = result.deltaDb,
                    unit = "dB", summaryText = "理想点声源与给定屏障插入损失",
                    assumptionsNote = result.assumptionsNote, createdAt = time, pointId = pointId,
                    parameters = listOf(
                        parameter("L0", "参考声级", parameters.l0Db, "dB"),
                        parameter("r0", "参考距离", parameters.r0Meters, "m"),
                        parameter("r", "接收距离", parameters.rMeters, "m"),
                        parameter("barrier", "屏障开启", if (parameters.barrierOn) 1.0 else 0.0),
                        parameter("IL", "屏障插入损失", parameters.insertionLossDb, "dB")
                    )
                ))
                _state.update { it.copy(savedExperimentId = id, savedPointId = pointId) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.update { it.copy(error = "保存实验失败，请重试") }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    suspend fun rename(id: String, title: String): Boolean = repository.renameExperiment(id, title)

    suspend fun delete(ids: Set<String>): Int {
        val deleted = repository.deleteExperiments(ids)
        _state.update { if (it.savedExperimentId in ids) it.copy(savedExperimentId = null) else it }
        return deleted
    }
}

private const val NOISE_LAB_MODEL = "自由声场点声源 v1"

internal fun Experiment.noiseLabParameters(): NoiseControlParams? {
    if (pollutionType != PollutionType.NOISE || modelName != NOISE_LAB_MODEL) return null
    val values = parameters.associate { it.paramKey to it.paramValue }
    return NoiseControlParams(
        l0Db = values["L0"]?.takeIf { it in NoiseControlModel.MIN_L0_DB..NoiseControlModel.MAX_L0_DB } ?: return null,
        r0Meters = values["r0"]?.takeIf { it == NoiseControlModel.DEFAULT_R0_M } ?: return null,
        rMeters = values["r"]?.takeIf { it in NoiseControlModel.MIN_R_M..NoiseControlModel.MAX_R_M } ?: return null,
        barrierOn = when (values["barrier"]) {
            1.0 -> true
            0.0 -> false
            else -> return null
        },
        insertionLossDb = values["IL"]?.takeIf { it in NoiseControlModel.MIN_IL_DB..NoiseControlModel.MAX_IL_DB } ?: return null
    )
}

internal fun Experiment.evaluationOutcome(): String {
    val change = beforeValue - afterValue
    val label = if (pollutionType == PollutionType.NOISE) "声级" else "值"
    val amount = "${labNumber(abs(change))} $unit".trimEnd()
    return when {
        !change.isFinite() -> "实验结果缺少有效数值"
        abs(change) < 0.05 -> "模型预测${label}基本不变"
        change > 0 -> "模型预测${label}降低 $amount"
        else -> "模型预测${label}升高 $amount"
    }
}

internal fun noiseExperimentExplanation(params: NoiseControlParams, result: NoiseControlResult): String {
    val distance = "在距声源 ${labNumber(params.rMeters)} m 的接收点，距离衰减约 ${labNumber(result.attenuationDb)} dB。"
    return distance + if (params.barrierOn) {
        "治理后声级由治理前声级减去设定的 ${labNumber(params.insertionLossDb)} dB 插入损失得出。"
    } else "屏障关闭，治理前后曲线重合。"
}

internal fun ExperimentParameter.displayExperimentValue(): String = if (paramKey == "barrier" && paramValue in listOf(0.0, 1.0)) {
    if (paramValue == 1.0) "开启" else "关闭"
} else "${labNumber(paramValue)} $unit".trimEnd()

private fun labNumber(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
