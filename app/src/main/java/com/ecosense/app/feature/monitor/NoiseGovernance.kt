package com.ecosense.app.feature.monitor

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.EXCEL_IMPORT_NOTE
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.RecordSampleStats
import com.ecosense.app.core.model.conditionLines
import com.ecosense.app.core.model.metric
import com.ecosense.app.core.model.sampleStats
import com.ecosense.app.core.model.validSampleRows
import com.ecosense.app.core.physics.NoiseControlModel

internal const val MEASURED_NOISE_MODEL = "实测基线点声源 v1"
internal const val SAME_RECEIVER_NOTE = "以同一接收点的 LAeq 为基线，屏障效果按假定的 A 计权有效插入损失估算。"
internal const val MOVED_RECEIVER_NOTE = "以原接收点的 LAeq 为基线。距离变化采用自由声场点声源模型，假设主要声源和工况一致。"

internal val Experiment.usesMeasuredBaseline: Boolean get() = modelName == MEASURED_NOISE_MODEL
internal val Experiment.usesDistanceModel: Boolean get() = parameters.any { it.paramKey == "geometry" && it.paramValue == 1.0 }

internal data class NoiseRecordContext(
    val session: MonitoringSession,
    val measurement: Measurement,
    val leq: Double,
    val stats: RecordSampleStats,
    val conditions: List<String>,
    val rows: List<Measurement>
) {
    val hasKnownTime: Boolean get() = !session.notes.contains("按行序")
}

internal fun MonitoringRecord.noiseContext(): NoiseRecordContext? {
    val metric = metric() ?: return null
    if (metric.factor != PollutionType.NOISE || metric.code != "LAeq" || metric.unit != "dB(A)" ||
        session.source == DataSource.SIMULATION) return null
    val reading = summary ?: rows.firstOrNull() ?: return null
    val leq = (session.leqValue ?: rows.singleOrNull()?.value)?.takeIf(Double::isFinite) ?: return null
    val usableRows = validSampleRows().sortedBy(Measurement::timestamp)
    return NoiseRecordContext(session, reading, leq, sampleStats(usableRows), conditionLines(), usableRows)
}

internal fun MonitoringSession.couldBeNoiseBaseline(pointId: String?): Boolean =
    pollutionType == PollutionType.NOISE && source != DataSource.SIMULATION && unit == "dB(A)" && this.pointId == pointId

internal fun NoiseRecordContext.canRetestWith(other: MonitoringSession): Boolean =
    other.couldBeNoiseBaseline(session.pointId) && other.id != session.id &&
        (!hasKnownTime || other.notes.contains("按行序") || (other.startTime >= session.endTime && other.startTime > session.startTime))

internal fun estimateNoiseFromRecord(
    parameters: NoiseControlModel.NoiseControlParams, useDistance: Boolean
): NoiseControlModel.NoiseControlResult {
    val result = NoiseControlModel.evaluate(
        l0Db = parameters.l0Db,
        r0Meters = parameters.r0Meters,
        rMeters = if (useDistance) parameters.rMeters else parameters.r0Meters,
        barrierOn = parameters.barrierOn,
        insertionLossDb = parameters.insertionLossDb,
        curveDistancesM = if (useDistance) listOf(1.0) + (2..50 step 2).map(Int::toDouble) else emptyList()
    )
    return result.copy(
        lpBeforeDb = parameters.l0Db,
        reductionDb = parameters.l0Db - result.lpAfterDb,
        deltaDb = result.lpAfterDb - parameters.l0Db,
        assumptionsNote = if (useDistance) MOVED_RECEIVER_NOTE else SAME_RECEIVER_NOTE
    )
}

internal data class NoiseVerification(
    val before: NoiseRecordContext,
    val after: NoiseRecordContext,
    val savedBaseline: Double,
    val prediction: Double,
    val warnings: List<String>
) {
    val predictedReduction: Double get() = savedBaseline - prediction
    val measuredReduction: Double get() = before.leq - after.leq
    val measuredMinusPrediction: Double get() = after.leq - prediction
}

internal fun Experiment.noiseVerification(before: NoiseRecordContext?, after: NoiseRecordContext?): NoiseVerification? {
    if (!usesMeasuredBaseline || before == null || after == null || before.session.id != baselineRecordId ||
        after.session.id != retestRecordId || !before.canRetestWith(after.session)) return null
    val warnings = buildList {
        if (before.session.sourceLabelKey() != after.session.sourceLabelKey()) add("两次记录的来源不同。")
        if (!before.session.calibrated || !after.session.calibrated) add("至少一次记录未校准。")
        if (before.session.clippingDetected || after.session.clippingDetected) add("至少一次记录检测到削波。")
        if (before.measurement.dayPeriod != after.measurement.dayPeriod) add("测量时段不同。")
        if (before.session.durationSec != after.session.durationSec) add("测量时长不同。")
        if (!before.hasKnownTime || !after.hasKnownTime) add("请确认导入记录的实际采集先后。")
        if (usesDistanceModel) add("复测读数应取自方案设定的目标距离。")
        if (after.hasKnownTime && after.session.startTime < createdAt) add("复测记录早于方案保存时间，结果属于回算对照。")
        if (before.leq != beforeValue) add("当前基线读数与保存方案时的基线不同。")
    }
    return NoiseVerification(before, after, beforeValue, afterValue, warnings)
}

private fun MonitoringSession.sourceLabelKey(): String =
    if (notes.startsWith(EXCEL_IMPORT_NOTE)) "EXCEL" else source.name
