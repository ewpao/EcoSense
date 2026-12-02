package com.ecosense.app.core.data.exchange

import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import java.io.OutputStream
import java.io.Writer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class ExportFormat(val label: String, val extension: String, val mime: String) {
    EXCEL("Excel", "xlsx", XLSX_MIME),
    CSV("CSV", "csv", "text/csv"),
    JSON("JSON", "json", "application/json"),
    PDF("PDF", "pdf", "application/pdf");

    fun fileName(title: String): String {
        val safe = title.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "-").take(54)
        return "EcoSense-${safe.ifBlank { "导出" }}.$extension"
    }
}

internal object CourseExport {
    suspend fun writeCsv(
        output: OutputStream, sessions: List<MonitoringSession>, point: String?, load: suspend (String) -> MonitoringRecord
    ) {
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.append('\uFEFF')
        writer.csvRow(MonitoringExcel.sampleHeader)
        for (session in sessions) {
            val record = load(session.id)
            for (sample in record.rows) writer.csvRow(MonitoringExcel.sampleRow(record.session, point, sample))
        }
        writer.flush()
    }

    suspend fun writeJson(
        output: OutputStream,
        recordIds: List<String>,
        point: String?,
        load: suspend (String) -> MonitoringRecord,
        experiment: Experiment? = null,
        measuredBaseline: Boolean = false
    ) {
        val writer = output.bufferedWriter(Charsets.UTF_8)
        val metadata = buildJsonObject {
            put("schemaVersion", 1)
            put("kind", if (experiment == null) "monitoring_records" else "experiment_report")
            put("locationName", point)
            experiment?.let { put("experiment", experimentJson(it, measuredBaseline)) }
        }
        writer.append(metadata.toString().dropLast(1)).append(",\"records\":[")
        for ((index, id) in recordIds.withIndex()) {
            if (index > 0) writer.append(',')
            val record = load(id)
            val rowOrder = record.session.notes.contains("按行序")
            writer.append(recordJson(record, rowOrder).toString().dropLast(1)).append(",\"samples\":[")
            val samples = record.measurements.filterNot { it.isSessionSummary }
            for ((sampleIndex, sample) in samples.withIndex()) {
                if (sampleIndex > 0) writer.append(',')
                writer.append(sampleJson(sample, rowOrder).toString())
            }
            writer.append("]}")
        }
        writer.append("]}\n").flush()
    }

    private fun experimentJson(experiment: Experiment, measuredBaseline: Boolean) = buildJsonObject {
        put("id", experiment.id)
        put("title", experiment.title)
        put("factor", experiment.pollutionType.name)
        put("pointId", experiment.pointId)
        put("model", experiment.modelName)
        put("assumptions", experiment.assumptionsNote)
        put("summary", experiment.summaryText)
        put("createdAtMs", experiment.createdAt)
        put("unit", experiment.unit)
        number("before", experiment.beforeValue)
        number("after", experiment.afterValue)
        number("beforeMinusAfter", experiment.beforeValue - experiment.afterValue)
        put("beforeSource", if (measuredBaseline) "MONITORING_RECORD" else "TEACHING_SIMULATION")
        put("afterSource", "TEACHING_SIMULATION")
        put("baselineRecordId", experiment.baselineRecordId)
        put("retestRecordId", experiment.retestRecordId)
        put("parameters", buildJsonArray {
            experiment.parameters.forEach { parameter ->
                add(buildJsonObject {
                    put("key", parameter.paramKey)
                    put("label", parameter.paramLabel)
                    number("value", parameter.paramValue)
                    put("unit", parameter.unit)
                })
            }
        })
    }

    private fun recordJson(record: MonitoringRecord, rowOrder: Boolean): JsonObject = buildJsonObject {
        val session = record.session
        put("id", session.id)
        put("title", session.displayTitle())
        put("factor", session.pollutionType.name)
        put("source", session.source.name)
        put("sourceLabel", session.sourceLabel())
        put("pointId", session.pointId)
        put("metric", record.summary?.metricSubType ?: record.measurements.firstOrNull()?.metricSubType)
        put("unit", session.unit)
        put("ordering", if (rowOrder) "sample_order" else "time")
        put("startTimeMs", if (rowOrder) null else session.startTime)
        put("endTimeMs", if (rowOrder) null else session.endTime)
        put("durationSec", session.durationSec)
        put("calibrated", session.calibrated)
        number("calibrationOffset", session.calibrationOffset)
        put("clippingDetected", session.clippingDetected)
        put("sampleRateHz", session.sampleRateHz)
        number("dominantFrequencyHz", session.dominantFreqHz)
        put("statistics", buildJsonObject {
            number("minimum", session.minValue)
            number("maximum", session.maxValue)
            number("mean", session.avgValue)
            number("rms", session.rmsValue)
            number("leq", session.leqValue)
        })
        put("localEvaluation", buildJsonObject {
            put("status", session.evaluationStatus.name)
            put("standardId", session.standardId)
        })
        put("notes", session.notes)
        record.summary?.let { put("summary", sampleJson(it, rowOrder)) }
    }

    private fun sampleJson(sample: Measurement, rowOrder: Boolean) = buildJsonObject {
        put("metric", sample.metricSubType)
        put("unit", sample.unit)
        put("timestampMs", if (rowOrder) null else sample.timestamp)
        number("value", sample.value)
        put("source", sample.source.name)
        put("calibrated", sample.calibrated)
        number("frequencyHz", sample.frequencyBandHz)
        number("durationSec", sample.sampleDurationSec)
        put("period", sample.dayPeriod.name)
        put("indoor", sample.isIndoor)
        put("season", sample.season)
        put("verticalWindowPlane", sample.isVerticalWindowPlane)
        put("suddenPeak", sample.isSuddenPeak)
    }

    private fun JsonObjectBuilder.number(key: String, value: Double?) {
        put(key, value?.takeIf(Double::isFinite)?.let(::JsonPrimitive) ?: JsonNull)
    }

    private fun Writer.csvRow(cells: List<Any?>) {
        cells.forEachIndexed { index, cell ->
            if (index > 0) append(',')
            if (cell is Number) {
                if (cell.toDouble().isFinite()) append(cell.toString())
            } else if (cell != null) {
                val text = cell.toString()
                val marker = text.trimStart().firstOrNull()
                val guard = marker in setOf('=', '+', '-', '@') || text.firstOrNull() in setOf('\t', '\r', '\n')
                append('"')
                if (guard) append('\'')
                append(text.replace("\"", "\"\"")).append('"')
            }
        }
        append("\r\n")
    }
}
