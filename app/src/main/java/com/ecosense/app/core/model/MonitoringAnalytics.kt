package com.ecosense.app.core.model

import com.ecosense.app.core.physics.StatisticsEngine

internal data class RecordMetric(val factor: PollutionType, val code: String, val unit: String)

internal fun MonitoringRecord.metric(): RecordMetric? {
    val reading = summary ?: rows.firstOrNull() ?: return null
    val code = reading.metricSubType.takeIf(String::isNotBlank) ?: return null
    if (reading.unit.isBlank() || reading.unit != session.unit || reading.type != session.pollutionType) return null
    if (rows.any { it.type != reading.type || it.unit != reading.unit || it.metricSubType != code }) return null
    return RecordMetric(reading.type, code, reading.unit)
}

internal fun MonitoringRecord.validSampleRows(): List<Measurement> {
    val reference = summary ?: rows.firstOrNull() ?: return emptyList()
    return rows.filter { it.value.isFinite() && it.unit == session.unit &&
        it.type == session.pollutionType && it.metricSubType == reference.metricSubType }
}

internal data class RecordSampleStats(val standardDeviation: Double?, val weightedMean: Double?, val sampleCount: Int)

internal fun MonitoringRecord.sampleStats(rows: List<Measurement> = validSampleRows()): RecordSampleStats {
    val values = rows.map(Measurement::value)
    if (values.isEmpty()) return RecordSampleStats(null, null, 0)
    val durations = rows.mapNotNull { it.sampleDurationSec?.takeIf { dt -> dt.isFinite() && dt > 0 } }
    val std = if (values.size >= 2) runCatching { StatisticsEngine.stdDev(values) }.getOrNull() else null
    val weighted = if (durations.size == values.size) {
        runCatching { StatisticsEngine.weightedMean(values, durations) }.getOrNull()?.takeIf(Double::isFinite)
    } else null
    return RecordSampleStats(std, weighted, values.size)
}

internal data class RecordDifference(val label: String, val before: Double, val after: Double) {
    val delta: Double get() = after - before
}

internal fun compareRecordValues(before: MonitoringRecord, after: MonitoringRecord): List<RecordDifference>? {
    val metric = before.metric() ?: return null
    if (metric != after.metric() || before.session.id == after.session.id) return null
    val changes = mutableListOf(
        RecordDifference("算术均值", before.session.avgValue, after.session.avgValue)
    )
    if (metric.factor == PollutionType.NOISE) {
        val a = before.session.leqValue
        val b = after.session.leqValue
        if (a != null && b != null) changes += RecordDifference("等效声级 Leq", a, b)
    }
    return changes.filter { it.before.isFinite() && it.after.isFinite() && it.delta.isFinite() }
}

internal fun MonitoringRecord.conditionLines(): List<String> {
    val reading = summary ?: rows.firstOrNull() ?: return emptyList()
    return buildList {
        add("来源 ${session.sourceLabel()} · ${if (reading.calibrated) "已校准" else "未校准"}")
        add("${reading.metricSubType.ifBlank { "指标未记录" }} · ${session.unit}")
        if (reading.dayPeriod != DayPeriod.UNSPECIFIED) add(reading.dayPeriod.labelZh)
        if (reading.type == PollutionType.LIGHT) {
            when {
                reading.isVerticalWindowPlane == true -> add("居室窗外垂直面")
                reading.metricSubType == "ILLUMINANCE_H" -> add("水平照度")
            }
            session.savedLightZone()?.let { add("录入时分区 ${it.ifBlank { "未指定" }}") }
        }
        if (reading.type == PollutionType.THERMAL && reading.metricSubType != "WBGT") {
            reading.isIndoor?.let { add(if (it) "室内" else "室外") }
            when (reading.season) {
                "SUMMER" -> add("夏季工况")
                "WINTER" -> add("冬季工况")
            }
        }
        if (reading.metricSubType == "WBGT") {
            val grade = reading.season?.split('_')?.takeIf { it.size == 3 && it[0] == "GRADE" }
            if (grade != null) add("${grade[1]} 级劳动强度 · 接触时间率 ${grade[2]}%")
        }
        reading.frequencyBandHz?.let { add("测量频率 $it Hz") }
        addAll(session.notes.lineSequence().filter { it.startsWith("仪器 ") || it.startsWith("测点条件 ") })
    }
}
