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
    val opened: Experiment? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null
)

internal class NoiseLabViewModel(private val repository: ExperimentRepository) : ViewModel() {
    private val _state = MutableStateFlow(NoiseLabState())
    val state = _state.asStateFlow()
    val history = repository.observeExperiments(PollutionType.NOISE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setParameters(parameters: NoiseControlParams) {
        _state.update { current ->
            if (current.saving || current.opened != null || current.parameters == parameters) current
            else current.copy(parameters = parameters, result = NoiseControlModel.evaluate(parameters),
                saved = false, error = null)
        }
    }

    fun reset() = setParameters(NoiseControlParams())

    fun open(experiment: Experiment) = _state.update { it.copy(opened = experiment, error = null) }

    fun closeHistory() = _state.update { it.copy(opened = null) }

    fun save() {
        val draft = _state.value
        if (draft.saving || draft.saved || draft.opened != null) return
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
                    assumptionsNote = result.assumptionsNote, createdAt = time,
                    parameters = listOf(
                        parameter("L0", "参考声级", parameters.l0Db, "dB"),
                        parameter("r0", "参考距离", parameters.r0Meters, "m"),
                        parameter("r", "接收距离", parameters.rMeters, "m"),
                        parameter("barrier", "屏障开启", if (parameters.barrierOn) 1.0 else 0.0),
                        parameter("IL", "屏障插入损失", parameters.insertionLossDb, "dB")
                    )
                ))
                _state.update { it.copy(saved = true) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.update { it.copy(error = "保存实验失败，请重试") }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }
}

private const val NOISE_LAB_MODEL = "自由声场点声源 v1"

internal fun Experiment.noiseLabParameters(): NoiseControlParams? {
    if (modelName != NOISE_LAB_MODEL) return null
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
