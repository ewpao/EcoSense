package com.ecosense.app.core.data.exchange

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EXCEL_IMPORT_NOTE
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.physics.AcousticsEngine
import com.ecosense.app.core.physics.StatisticsEngine
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

data class ExcelImportTarget(
    val pointId: String?,
    val type: PollutionType,
    val unit: String,
    val metric: String,
    val title: String = ""
)

object MonitoringExcel {
    const val SAMPLE_SHEET = "样本明细"
    private const val DAY_MS = 86_400_000.0

    suspend fun write(
        output: OutputStream,
        sessions: List<MonitoringSession>,
        pointLabel: String?,
        load: suspend (String) -> MonitoringRecord?
    ) {
        require(sessions.isNotEmpty())
        XlsxWorkbook.write(output, listOf(
            XlsxWorkbook.OutputSheet("记录汇总") { row ->
                row(listOf("记录ID", "记录名称", "地点", "污染因子", "单位", "来源", "开始时间", "结束时间",
                    "时长(秒)", "最小值", "最大值", "均值", "等效声级", "已校准", "评价", "标准ID"))
                for (session in sessions) {
                    row(listOf(session.id, session.displayTitle(), pointLabel, session.pollutionType.labelZh, session.unit,
                        session.sourceLabel(), iso(session.startTime), iso(session.endTime), session.durationSec,
                        session.minValue, session.maxValue, session.avgValue, session.leqValue,
                        if (session.calibrated) "是" else "否", session.evaluationStatus.labelZh, session.standardId))
                }
            },
            XlsxWorkbook.OutputSheet(SAMPLE_SHEET) { row ->
                row(sampleHeader)
                for (session in sessions) {
                    val record = load(session.id) ?: error("导出过程中选择的记录已被删除")
                    for (reading in record.rows) {
                        row(sampleRow(session, pointLabel, reading))
                    }
                }
            }
        ))
    }

    internal val sampleHeader = listOf("记录ID", "记录名称", "地点", "污染因子", "指标", "单位", "时间", "数值",
        "来源", "已校准", "频率(Hz)", "采样时长(s)", "时段", "室内", "季节", "窗面")

    internal fun sampleRow(session: MonitoringSession, pointLabel: String?, reading: Measurement): List<Any?> =
        listOf(session.id, session.displayTitle(), pointLabel, reading.type.labelZh,
            reading.metricSubType, reading.unit,
            iso(reading.timestamp).takeUnless { session.notes.contains("按行序") },
            reading.value, session.sourceLabel(), yesNo(reading.calibrated), reading.frequencyBandHz,
            reading.sampleDurationSec, reading.dayPeriod.name, yesNo(reading.isIndoor), reading.season,
            yesNo(reading.isVerticalWindowPlane))

    fun read(
        input: InputStream,
        target: ExcelImportTarget,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<MonitoringRecord> = readBook(XlsxWorkbook.read(input), target, nowMs, zone)

    internal fun readBook(
        book: XlsxWorkbook.Book,
        target: ExcelImportTarget,
        nowMs: Long,
        zone: ZoneId
    ): List<MonitoringRecord> {
        val sheets = book.sheets.filter { it.name == SAMPLE_SHEET }.ifEmpty { book.sheets }
        val groups = linkedMapOf<ImportGroup, MutableList<Measurement>>()
        var number = 0L
        for (sheet in sheets) {
            val header = sheet.rows.indexOfFirst { row -> row.cells.values.any { it.normalized() in VALUE_HEADERS } }
            if (header < 0) continue
            val columns = sheet.rows[header].cells.entries.associate { it.value.normalized() to it.key }
            for (row in sheet.rows.drop(header + 1)) {
                fun cell(vararg names: String): String? = names.firstNotNullOfOrNull { columns[it]?.let(row.cells::get) }
                    ?.trim()?.takeIf(String::isNotEmpty)
                val valueText = cell("数值", "测量值", "value", "reading")
                if (valueText == null && row.cells.values.all(String::isBlank)) continue
                val label = "「${sheet.name}」第 ${row.line} 行"
                val value = valueText?.toDoubleOrNull()
                require(value != null && (value * value).isFinite()) { "$label 的数值无效" }
                val type = cell("污染因子", "因子", "type", "factor")?.let {
                    pollutionType(it) ?: error("$label 的污染因子无法识别")
                } ?: target.type
                val rawUnit = cell("单位", "unit")
                val unit = canonicalUnit(rawUnit ?: if (type == target.type) target.unit else type.defaultUnit)
                require(value >= 0 || type == PollutionType.THERMAL || unit == "dBFS") { "$label 的数值不能为负" }
                val metric = cell("指标", "metric", "metricsubtype") ?: when {
                    type == target.type && unit == canonicalUnit(target.unit) -> target.metric
                    else -> defaultMetric(type, unit)
                }
                val frequency = cell("频率(hz)", "frequency", "frequencyhz")?.let {
                    it.toDoubleOrNull()?.takeIf { n -> n.isFinite() && n > 0 } ?: error("$label 的频率无效")
                }
                val sampleSeconds = cell("采样时长(s)", "采样时长", "sampledurationsec")?.let {
                    it.toDoubleOrNull()?.takeIf { n -> n in 0.000000001..86_400.0 } ?: error("$label 的采样时长无效")
                }
                val timeText = cell("时间", "时间戳", "日期", "timestamp", "datetime", "time")
                val timestamp = timeText?.let {
                    parseDate(it, zone, book.date1904) ?: error("$label 的时间无法识别")
                } ?: (nowMs + number)
                number++
                val title = (target.title.trim().takeIf(String::isNotEmpty)
                    ?: cell("记录名称", "记录名", "recordname", "title")
                    ?: sheet.name).take(60)
                val externalId = cell("记录id", "recordid", "sessionid") ?: title
                val group = ImportGroup(externalId, title, type, unit, metric, frequency, timeText != null)
                val day = cell("时段", "dayperiod")?.let { raw ->
                    DayPeriod.entries.firstOrNull { it.name.equals(raw, true) || it.labelZh == raw }
                } ?: DayPeriod.UNSPECIFIED
                groups.getOrPut(group, ::ArrayList).add(
                    Measurement(
                        id = UUID.randomUUID().toString(), type = type, value = value, unit = unit,
                        timestamp = timestamp, source = DataSource.MANUAL,
                        calibrated = parseBoolean(cell("已校准", "calibrated")) == true,
                        locationId = target.pointId, metricSubType = metric, frequencyBandHz = frequency,
                        dayPeriod = day, isIndoor = parseBoolean(cell("室内", "indoor")),
                        season = cell("季节", "season"),
                        isVerticalWindowPlane = parseBoolean(cell("窗面", "verticalwindow")),
                        isSessionSummary = false, sampleDurationSec = sampleSeconds
                    )
                )
            }
        }
        require(groups.isNotEmpty()) { "Excel 中没有可导入的数据，请提供包含「数值」列的 .xlsx 工作表" }
        return groups.map { (key, readings) -> createRecord(key, target.pointId, readings) }
    }

    private data class ImportGroup(
        val id: String, val title: String, val type: PollutionType, val unit: String,
        val metric: String, val frequency: Double?, val hasTimestamps: Boolean
    )

    private fun createRecord(key: ImportGroup, pointId: String?, values: List<Measurement>): MonitoringRecord {
        val id = UUID.randomUUID().toString()
        val readings = values.sortedBy { it.timestamp }.map { it.copy(sessionId = id) }
        val first = readings.first()
        val last = readings.last()
        val end = if (key.hasTimestamps) {
            readings.maxOf { it.timestamp + ((it.sampleDurationSec ?: 0.0) * 1000).toLong() }
        } else {
            first.timestamp + (readings.sumOf { it.sampleDurationSec ?: 0.0 } * 1000).toLong()
        }
        val stats = StatisticsEngine.computeSummary(readings.map { it.value }, includeLeq = false)
        val leq = if (key.type == PollutionType.NOISE && key.unit != "dBFS" &&
            readings.all { it.sampleDurationSec != null }) {
            AcousticsEngine.computeLeq(readings.map { AcousticsEngine.LeqSegment(it.value, it.sampleDurationSec!!) })
        } else null
        val calibrated = readings.all { it.calibrated }
        val summary = first.copy(
            id = UUID.randomUUID().toString(), value = leq ?: stats.arithmeticMean, timestamp = last.timestamp,
            calibrated = calibrated, isSessionSummary = true, sampleDurationSec = null,
            dayPeriod = common(readings.map { it.dayPeriod }) ?: DayPeriod.UNSPECIFIED,
            isIndoor = common(readings.map { it.isIndoor }),
            season = common(readings.map { it.season }),
            isVerticalWindowPlane = common(readings.map { it.isVerticalWindowPlane })
        )
        val session = MonitoringSession(
            id, key.type, DataSource.MANUAL, pointId, first.timestamp, end,
            ((end - first.timestamp) / 1000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            unit = key.unit, minValue = stats.min, maxValue = stats.max, avgValue = stats.arithmeticMean,
            rmsValue = stats.rms, leqValue = leq, calibrated = calibrated,
            notes = if (key.hasTimestamps) EXCEL_IMPORT_NOTE else "$EXCEL_IMPORT_NOTE · 按行序",
            title = key.title
        )
        return MonitoringRecord(session, listOf(summary) + readings)
    }

    private fun <T> common(items: List<T>): T? = items.firstOrNull()?.takeIf { first -> items.all { it == first } }
    private fun String.normalized(): String = trim().lowercase(Locale.ROOT).replace('（', '(').replace('）', ')')
    private val VALUE_HEADERS = setOf("数值", "测量值", "value", "reading")
    private fun iso(timestamp: Long) = Instant.ofEpochMilli(timestamp).toString()
    private fun yesNo(value: Boolean?): String? = value?.let { if (it) "是" else "否" }
    private fun parseBoolean(value: String?): Boolean? = when (value?.lowercase(Locale.ROOT)) {
        "true", "1", "是", "yes" -> true
        "false", "0", "否", "no" -> false
        else -> null
    }

    internal fun canonicalUnit(unit: String): String = when (unit.trim().lowercase(Locale.ROOT)) {
        "db(a)", "dba" -> "dB(A)"
        "db" -> "dB"
        "dbfs" -> "dBFS"
        "°c", "℃" -> "℃"
        "m/s^2", "m/s2", "m/s²" -> "m/s²"
        "v/m" -> "V/m"
        "a/m" -> "A/m"
        "μt", "µt", "ut" -> "μT"
        "w/m^2", "w/m2", "w/m²" -> "W/m²"
        else -> unit.trim()
    }

    private fun pollutionType(text: String): PollutionType? {
        val aliases = mapOf("光照" to PollutionType.LIGHT, "振动" to PollutionType.VIBRATION,
            "温度" to PollutionType.THERMAL, "电磁" to PollutionType.ELECTROMAGNETIC)
        return PollutionType.entries.firstOrNull { it.name.equals(text, true) || it.labelZh == text } ?: aliases[text]
    }

    internal fun defaultMetric(type: PollutionType, unit: String): String = when (type) {
        PollutionType.NOISE -> if (unit == "dB(A)") "LAeq" else "SPL_RAW"
        PollutionType.LIGHT -> "ILLUMINANCE_H"
        PollutionType.VIBRATION -> if (unit == "dB") "VLZ" else "ACCEL_RESULTANT"
        PollutionType.THERMAL -> "TEMP"
        PollutionType.ELECTROMAGNETIC -> when (unit) {
            "A/m" -> "EMF_H"
            "μT" -> "EMF_B"
            "W/m²" -> "EMF_S_EQ"
            else -> "EMF_E"
        }
    }

    internal fun parseDate(raw: String, zone: ZoneId, date1904: Boolean): Long? {
        val number = raw.toDoubleOrNull()
        if (number != null && number.isFinite()) {
            if (number in 100_000_000_000.0..253_402_300_799_999.0) return number.roundToLong()
            if (number !in 0.0..2_958_465.0) return null
            val origin = when {
                date1904 -> LocalDate.of(1904, 1, 1)
                number < 60 -> LocalDate.of(1899, 12, 31)
                else -> LocalDate.of(1899, 12, 30)
            }
            val milliseconds = (number * DAY_MS).roundToLong()
            return origin.plusDays(milliseconds / 86_400_000L).atStartOfDay()
                .plusNanos(milliseconds % 86_400_000L * 1_000_000L).atZone(zone).toInstant().toEpochMilli()
        }
        val normalized = raw.replace(' ', 'T').replace('/', '-')
        return runCatching { Instant.parse(normalized).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(normalized).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(normalized).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(normalized).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
    }
}
