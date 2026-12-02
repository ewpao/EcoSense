package com.ecosense.app.feature.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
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
    val teaching: Boolean = false,
    val baseline: NoiseRecordContext? = null,
    val retest: NoiseRecordContext? = null,
    val draftPointId: String? = null,
    val useDistance: Boolean = false,
    val originalDistance: String = "",
    val targetDistance: String = "",
    val saving: Boolean = false,
    val awaitingRetest: Boolean = false,
    val savedExperiment: Experiment? = null,
    val error: String? = null
) {
    val savedExperimentId: String? get() = savedExperiment?.id
    val saved: Boolean get() = savedExperiment != null
    val modelParameters: NoiseControlParams? get() {
        val source = baseline ?: return parameters.takeIf { teaching }
        if (!useDistance) return parameters.copy(l0Db = source.leq, r0Meters = 1.0, rMeters = 1.0)
        val original = originalDistance.toDoubleOrNull()?.takeIf { it in 1.0..50.0 } ?: return null
        val target = targetDistance.toDoubleOrNull()?.takeIf { it in 1.0..50.0 } ?: return null
        return parameters.copy(l0Db = source.leq, r0Meters = original, rMeters = target)
    }
    val result: NoiseControlResult? get() = modelParameters?.let {
        if (baseline == null) NoiseControlModel.evaluate(it) else estimateNoiseFromRecord(it, useDistance)
    }
}

internal class NoiseLabViewModel(
    private val repository: ExperimentRepository,
    private val loadRecord: suspend (String) -> MonitoringRecord? = { null }
) : ViewModel() {
    private val _state = MutableStateFlow(NoiseLabState())
    val state = _state.asStateFlow()
    val history = repository.observeExperiments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            history.collect { items ->
                val id = _state.value.savedExperimentId ?: return@collect
                val updated = items.firstOrNull { it.id == id } ?: return@collect
                _state.update { current ->
                    if (current.savedExperimentId != id || current.saving) current
                    else current.copy(savedExperiment = updated,
                        baseline = current.baseline?.takeIf { it.session.id == updated.baselineRecordId },
                        retest = current.retest?.takeIf { it.session.id == updated.retestRecordId })
                }
            }
        }
    }

    fun setParameters(parameters: NoiseControlParams) {
        edit { it.copy(parameters = parameters) }
    }

    fun reset() = setParameters(NoiseControlParams())

    fun startNew(pointId: String? = _state.value.draftPointId) {
        _state.update { if (it.saving || it.awaitingRetest) it else NoiseLabState(draftPointId = pointId) }
    }

    fun changePoint(pointId: String?) {
        _state.update {
            if (it.draftPointId == pointId || it.saving || it.awaitingRetest) it
            else NoiseLabState(draftPointId = pointId)
        }
    }

    fun useTeaching(pointId: String?) = edit { NoiseLabState(teaching = true, draftPointId = pointId) }

    fun chooseBaseline(id: String, pointId: String?) {
        if (_state.value.saved || _state.value.saving) return
        runAction("读取基线失败，请重新选择。") {
            val record = loadRecord(id)?.noiseContext()?.takeIf { it.session.pointId == pointId }
                ?: throw LabInputError("请选择当前地点有有效 LAeq 的 dB(A) 记录。")
            _state.update {
                NoiseLabState(baseline = record, draftPointId = pointId, saving = true,
                    parameters = NoiseControlParams(barrierOn = true))
            }
        }
    }

    fun setDistanceMode(enabled: Boolean) = edit { it.copy(useDistance = enabled) }
    fun setOriginalDistance(value: String) = edit { it.copy(originalDistance = value.take(8)) }
    fun setTargetDistance(value: String) = edit { it.copy(targetDistance = value.take(8)) }

    private fun edit(change: (NoiseLabState) -> NoiseLabState) {
        _state.update { if (it.saving || it.saved || it.awaitingRetest) it else change(it).copy(error = null) }
    }

    fun reopen(id: String, pointId: String?) = runAction("打开方案失败，请重试。") {
        val plan = repository.getExperimentById(id)?.takeIf { it.pointId == pointId && it.noiseLabParameters() != null }
            ?: throw LabInputError("此地点的方案已不可用。")
        val baseline = plan.baselineRecordId?.let { loadRecord(it)?.noiseContext() }
        val retest = plan.retestRecordId?.let { loadRecord(it)?.noiseContext() }
        _state.update { NoiseLabState(draftPointId = pointId, saving = true, savedExperiment = plan,
            baseline = baseline, retest = retest) }
    }

    fun linkRetest(id: String?) {
        val snapshot = _state.value
        val experiment = snapshot.savedExperiment ?: return
        val baseline = snapshot.baseline ?: return
        runAction("关联复测失败，请重试。") {
            val record = id?.let { loadRecord(it)?.noiseContext() }
            if (id != null && (record == null || !baseline.canRetestWith(record.session))) {
                throw LabInputError("请选择同地点、在基线之后采集的另一条 LAeq 记录。")
            }
            if (!repository.linkRetest(experiment.id, baseline.session.id, record?.session?.id)) {
                throw LabInputError("方案或记录已变化，请重新打开方案。")
            }
            val saved = repository.getExperimentById(experiment.id)
                ?: throw LabInputError("此方案已不可用。")
            _state.update { it.copy(savedExperiment = saved, retest = record) }
        }
    }

    fun startRetest(start: ((MonitoringSession?) -> Unit) -> Boolean) {
        val current = _state.value
        if (current.saving || current.awaitingRetest || current.baseline == null || !current.saved) return
        _state.update { it.copy(awaitingRetest = true, error = null) }
        if (!start { record ->
                _state.update { it.copy(awaitingRetest = false, error = if (record == null) "未得到复测记录，可重试或关联已有记录。" else null) }
                if (record != null) linkRetest(record.id)
            }) {
            _state.update { it.copy(awaitingRetest = false, error = "当前无法启动复测，请结束正在进行的操作。") }
        }
    }

    fun save(pointId: String? = null) {
        val draft = _state.value
        if (draft.saving || draft.saved || draft.draftPointId != pointId) return
        val parameters = draft.modelParameters ?: return
        val result = draft.result ?: return
        runAction("保存方案失败，请重试。") {
                val time = System.currentTimeMillis()
                val id = UUID.randomUUID().toString()
                fun parameter(key: String, label: String, value: Double, unit: String = "") =
                    ExperimentParameter(experimentId = id, paramKey = key, paramLabel = label, paramValue = value, unit = unit)
                val measured = draft.baseline != null
                val geometry = !measured || draft.useDistance
                val unit = if (measured) "dB(A)" else "dB"
                val plan = Experiment(
                    id = id, pollutionType = PollutionType.NOISE,
                    title = "噪声治理实验 · ${formatRecordTime(time)}",
                    modelName = if (measured) MEASURED_NOISE_MODEL else NOISE_LAB_MODEL,
                    beforeValue = result.lpBeforeDb, afterValue = result.lpAfterDb, deltaValue = result.deltaDb,
                    unit = unit, summaryText = if (measured) "实测基线与治理方案预测" else "理想点声源与给定屏障插入损失",
                    assumptionsNote = result.assumptionsNote, createdAt = time, pointId = pointId,
                    baselineRecordId = draft.baseline?.session?.id,
                    parameters = buildList {
                        add(parameter("L0", if (measured) "实测基线 LAeq" else "参考声级", parameters.l0Db, unit))
                        if (geometry) {
                            add(parameter("r0", if (measured) "原测距" else "参考距离", parameters.r0Meters, "m"))
                            add(parameter("r", if (measured) "目标测距" else "接收距离", parameters.rMeters, "m"))
                        }
                        if (draft.useDistance) add(parameter("geometry", "距离模型", 1.0))
                        add(parameter("barrier", "隔声屏障", if (parameters.barrierOn) 1.0 else 0.0))
                        add(parameter("IL", "屏障插入损失", if (parameters.barrierOn) parameters.insertionLossDb else 0.0, "dB"))
                    }
                )
                repository.saveExperiment(plan)
                _state.update { it.copy(savedExperiment = plan) }
        }
    }

    private fun runAction(failed: String, action: suspend () -> Unit) {
        if (_state.value.saving || _state.value.awaitingRetest) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: LabInputError) {
                _state.update { it.copy(error = error.message) }
            } catch (_: Exception) {
                _state.update { it.copy(error = failed) }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    suspend fun rename(id: String, title: String): Boolean = repository.renameExperiment(id, title)

    suspend fun delete(ids: Set<String>): Int {
        val deleted = repository.deleteExperiments(ids)
        _state.update { if (it.savedExperimentId in ids) NoiseLabState(draftPointId = it.draftPointId) else it }
        return deleted
    }
}

private class LabInputError(message: String) : IllegalArgumentException(message)

private const val NOISE_LAB_MODEL = "自由声场点声源 v1"

internal fun Experiment.noiseLabParameters(): NoiseControlParams? {
    if (pollutionType != PollutionType.NOISE || (modelName != NOISE_LAB_MODEL && !usesMeasuredBaseline)) return null
    val values = parameters.associate { it.paramKey to it.paramValue }
    val measured = usesMeasuredBaseline
    val geometry = !measured || usesDistanceModel
    return NoiseControlParams(
        l0Db = values["L0"]?.takeIf { it.isFinite() && (measured || it in NoiseControlModel.MIN_L0_DB..NoiseControlModel.MAX_L0_DB) }
            ?: return null,
        r0Meters = if (geometry) values["r0"]?.takeIf { it in 1.0..50.0 } ?: return null else 1.0,
        rMeters = if (geometry) values["r"]?.takeIf { it in 1.0..50.0 } ?: return null else 1.0,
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
    if (!change.isFinite()) return "实验结果缺少有效数值"
    val simulation = TeachingSimulation.forExperiment(this)
    val label = simulation?.metric ?: if (pollutionType == PollutionType.NOISE) "声级" else "值"
    val formatted = if (simulation != null) simulationNumber(abs(change)) else labNumber(abs(change))
    val amount = "$formatted ${if (usesMeasuredBaseline) "dB" else unit}".trimEnd()
    val unchanged = if (simulation != null) change == 0.0 else abs(change) < 0.05
    return when {
        unchanged -> "模型预测${label}基本不变"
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

internal fun ExperimentParameter.displayExperimentValue(): String = if (paramKey in listOf("barrier", "geometry") && paramValue in listOf(0.0, 1.0)) {
    if (paramValue == 1.0) "开启" else "关闭"
} else "${labNumber(paramValue)} $unit".trimEnd()

private fun labNumber(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
