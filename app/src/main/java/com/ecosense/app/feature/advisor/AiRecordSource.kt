package com.ecosense.app.feature.advisor

import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EXCEL_IMPORT_NOTE
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

@kotlinx.serialization.Serializable
internal data class AiAttachment(val summary: AiRecordSummary, val localTitle: String, val localPlace: String?)

internal fun interface AiRecordSource {
    suspend fun load(ids: List<String>): List<AiAttachment>
}

internal class MonitoringAiRecordSource(private val repository: MonitoringRepository) : AiRecordSource {
    override suspend fun load(ids: List<String>): List<AiAttachment> {
        if (ids.isEmpty()) return emptyList()
        val records = repository.loadRecords(ids)
        if (records.size != ids.size || records.any { it.session.source == DataSource.SIMULATION }) {
            throw AiFailure("records_missing")
        }
        val points = records.mapNotNull { it.session.pointId }.distinct()
            .associateWith { repository.getPointById(it) }
        return records.mapIndexed { index, record ->
            val point = record.session.pointId?.let(points::get)
            val measurement = record.summary ?: record.rows.singleOrNull()
            val evaluation = if (
                measurement != null && measurement.unit in aiUnits &&
                (measurement.metricSubType.isEmpty() || measurement.metricSubType in aiMetrics)
            ) {
                repository.evaluateMeasurement(measurement, point, record.session)
            } else EvaluationResult(
                status = EvaluationStatus.UNABLE_TO_EVALUATE,
                reason = "记录缺少可识别的汇总指标或单位。"
            )
            AiAttachment(
                summary = summarizeForAi(record, "R${index + 1}", evaluation),
                localTitle = record.session.displayTitle(),
                localPlace = point?.name
            )
        }
    }
}

private val aiMetrics = setOf(
    "LAeq", "SPL_RAW", "Lmax_NIGHT_PEAK", "ILLUMINANCE_H", "ILLUMINANCE_V",
    "VLZ", "VLZ10", "ACCEL_RESULTANT", "RMS_ACCEL", "AMBIENT_TEMP",
    "AMBIENT_TEMP_INDOOR", "WBGT", "EMF_E", "EMF_H", "EMF_B", "EMF_S_EQ"
)
private val aiUnits = setOf("dB(A)", "dB", "lx", "m/s²", "℃", "V/m", "A/m", "μT", "W/m²")
private val aiPeriods = setOf("DAYTIME", "NIGHTTIME", "PRE_CURFEW", "CURFEW")

internal fun summarizeForAi(record: MonitoringRecord, ref: String, result: EvaluationResult): AiRecordSummary {
    val session = record.session
    val rows = record.rows
    val sample = record.summary ?: rows.firstOrNull()
    val unit = session.unit.takeIf(aiUnits::contains)
    val rowOrder = session.notes.contains("按行序")
    val ordered = if (rowOrder) rows else rows.sortedBy { it.timestamp }
    val first = ordered.firstOrNull()
    val last = ordered.lastOrNull()
    val trend = if (
        first != null && last != null && ordered.size >= 2 &&
        unit != null && first.unit == unit && last.unit == unit &&
        (rowOrder || first.timestamp < last.timestamp)
    ) {
        (last.value - first.value).finite()?.let {
            AiTrendSummary(if (rowOrder) "sample_order" else "relative_time", it)
        }
    } else null
    return AiRecordSummary(
        ref = ref,
        factor = session.pollutionType.name,
        metric = sample?.metricSubType?.takeIf(aiMetrics::contains),
        unit = unit,
        source = if (session.notes.startsWith(EXCEL_IMPORT_NOTE)) "EXCEL" else session.source.name,
        durationSec = session.durationSec.takeIf { it > 0 && !rowOrder },
        period = sample?.dayPeriod?.name?.takeIf(aiPeriods::contains),
        calibrated = session.calibrated,
        sampleCount = rows.size,
        minimum = session.minValue.finite(),
        maximum = session.maxValue.finite(),
        mean = session.avgValue.finite(),
        leq = session.leqValue?.finite(),
        trend = trend,
        evaluation = AiEvaluation(result.status.name, result.standardCode?.take(60), result.reason.take(320),
            result.caveat?.take(320))
    )
}

internal fun aiRecordsAreCompatible(records: List<AiRecordSummary>): Boolean {
    if (records.size < 2) return true
    val first = records.first()
    return first.metric != null && first.unit != null &&
        records.all { it.factor == first.factor && it.metric == first.metric && it.unit == first.unit }
}

private fun Double.finite(): Double? = takeIf(Double::isFinite)

internal fun analysisRecordFacts(record: AiRecordSummary, heading: String = "主要观察"): String {
    val factor = PollutionType.entries.firstOrNull { it.name == record.factor }?.labelZh ?: record.factor
    val period = DayPeriod.entries.firstOrNull { it.name == record.period }?.labelZh
    fun reading(value: Double): String =
        listOfNotNull(formatAiNumber(value, record.unit), record.unit).joinToString(" ")

    val metrics = listOfNotNull(
        record.minimum?.let { "最小值 ${reading(it)}" },
        record.maximum?.let { "最大值 ${reading(it)}" },
        record.mean?.let { "算术均值 ${reading(it)}" },
        record.leq?.let { "等效声级 Leq ${reading(it)}" }
    )
    val evaluation = record.evaluation
    val status = EvaluationStatus.entries.firstOrNull { it.name == evaluation.status }?.labelZh ?: evaluation.status
    return buildString {
        appendLine(heading)
        val source = when (record.source) {
            "SENSOR" -> "传感器"
            "MANUAL" -> "手动录入"
            "EXCEL" -> "Excel"
            else -> null
        }
        append(listOfNotNull(factor, record.metric, period, source, record.durationSec?.let { "记录 $it 秒" },
            "可用读数 ${record.sampleCount} 个", if (record.calibrated) "已校准" else "未校准")
            .joinToString(" · "))
        appendLine()
        if (metrics.isNotEmpty()) append(metrics.joinToString("，")).append("。")
        val trend = record.trend
        if (trend != null) {
            val order = if (trend.ordering == "sample_order") "按录入顺序" else "按时间顺序"
            val sign = if (trend.firstToLast > 0) "+" else ""
            append("${order}的首末差为 $sign${reading(trend.firstToLast)}。")
        } else if (record.sampleCount < 2) {
            append("可用读数不足以判断变化。")
        } else {
            append("时间或行序条件不足，暂无法计算首末变化。")
        }
        appendLine()
        appendLine()
        appendLine(listOfNotNull("本机评价", status, evaluation.standard).joinToString(" · "))
        append(evaluation.reason)
        evaluation.caveat?.takeIf(String::isNotBlank)?.let { appendLine().append(it) }
    }
}

internal fun formatAiNumber(value: Double, unit: String?): String {
    val noise = unit == "dB(A)" || unit == "dB"
    val magnitude = abs(value)
    val decimalMinimum = if (noise) 0.1 else 0.0001
    if ((magnitude > 0 && magnitude < decimalMinimum) || magnitude >= 1e7) {
        return String.format(Locale.ROOT, "%.2e", value)
    }
    return NumberFormat.getNumberInstance(Locale.ROOT).apply {
        maximumFractionDigits = if (noise) 1 else 4
        isGroupingUsed = false
    }.format(value)
}
