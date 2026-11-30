package com.ecosense.app.core.data.exchange

import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.PollutionType
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal data class ExcelImportLayout(
    val sheet: Int,
    val firstRow: Int,
    val lastRow: Int,
    val valueColumn: Int,
    val timeColumn: Int? = null
)

internal data class ExcelImportSheet(val index: Int, val name: String, val columns: List<Int>)
internal data class ExcelSampleRow(val line: Int, val value: String, val time: String?)
internal data class ExcelAiPreview(
    val records: List<MonitoringRecord>,
    val examples: List<ExcelSampleRow>,
    val skippedRows: Int,
    val skippedExamples: List<Int>
)

internal class ExcelAiWorkbook(
    input: InputStream,
    val target: ExcelImportTarget,
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    private val book = XlsxWorkbook.read(input)
    val sheets = book.sheets.mapIndexedNotNull { index, sheet ->
        val columns = sheet.rows.asSequence().flatMap { it.cells.keys.asSequence() }.toSortedSet().toList()
        if (columns.isEmpty()) null else ExcelImportSheet(index, sheet.name, columns)
    }

    init { require(sheets.isNotEmpty()) { "Excel 中没有可选择的工作表列" } }

    fun defaultLayout(sheet: Int): ExcelImportLayout = candidates(sheet = sheet, limit = 1).firstOrNull()
        ?: book.sheets[sheet].rows.let { rows ->
            val first = rows.firstOrNull { row -> row.cells.values.any { numeric(it) != null } }
                ?: rows.first { it.cells.isNotEmpty() }
            val column = first.cells.entries.firstOrNull { numeric(it.value) != null }?.key
                ?: first.cells.keys.first()
            ExcelImportLayout(sheet, first.line, rows.last().line, column)
        }

    fun candidates(sheet: Int? = null, limit: Int = 8): List<ExcelImportLayout> {
        val ranked = mutableListOf<Pair<Int, ExcelImportLayout>>()
        val available = if (sheet == null) sheets.take(16) else sheets.filter { it.index == sheet }
        for (info in available) {
            val rows = book.sheets[info.index].rows
            val sheetWeight = when {
                info.name == MonitoringExcel.SAMPLE_SHEET -> 20
                info.name.contains("汇总") || info.name.contains("summary", true) -> -18
                else -> 0
            }
            for (start in 0 until minOf(rows.size, 24)) {
                val header = rows.getOrNull(start - 1)?.cells.orEmpty()
                val sample = rows.subList(start, minOf(start + 7, rows.size))
                val possibleColumns = sample.flatMap { it.cells.keys }.distinct()
                val time = possibleColumns.mapNotNull { column ->
                    val named = isTimeHeader(header[column].orEmpty())
                    val dates = sample.count {
                        val text = it.cells[column].orEmpty()
                        (named || isDateText(text)) && timestamp(text) != null
                    }
                    (column to (dates * 2 + if (named) 8 else 0)).takeIf { dates * 2 >= sample.size }
                }.maxByOrNull { it.second }?.first
                for (column in possibleColumns) {
                    val label = header[column].orEmpty()
                    if (column == time || isTimeHeader(label) || isAuxiliaryHeader(label)) continue
                    val valid = sample.count { numeric(it.cells[column]) != null }
                    if (valid * 2 < sample.size) continue
                    val score = valid * 4 + valueHeaderScore(label) + sheetWeight - start * 2 +
                        (if (numeric(sample.first().cells[column]) != null) 6 else 0) +
                        (if (time != null) 4 else 0)
                    ranked += score to ExcelImportLayout(info.index, rows[start].line, rows.last().line, column, time)
                }
            }
        }
        val topScore = ranked.maxOfOrNull { it.first } ?: return emptyList()
        return ranked.asSequence().filter { it.first >= topScore - 12 }.sortedByDescending { it.first }.map { it.second }
            .distinctBy { Triple(it.sheet, it.valueColumn, it.timeColumn) }.take(limit)
            .toList()
    }

    fun prompt(candidates: List<ExcelImportLayout>): String = buildString {
        appendLine("从候选中选出 ${target.type.labelZh} 的测量列。指标 ${target.metric}，单位 ${target.unit}。")
        candidates.forEachIndexed { index, layout ->
            val sheet = book.sheets[layout.sheet]
            val sample = sheet.rows.asSequence().filter { it.line >= layout.firstRow }.take(2).toList()
            fun describe(column: Int): String {
                val examples = sample.mapNotNull { it.cells[column]?.take(22) }.joinToString(" / ")
                return "${columnLabel(layout, column)} [$examples]"
            }
            val time = layout.timeColumn?.let(::describe) ?: "按行序"
            appendLine("${index + 1}. ${sheet.name.take(24)} 第 ${layout.firstRow} 行起，${describe(layout.valueColumn)}。时间 $time。")
        }
    }

    fun columnLabel(layout: ExcelImportLayout, column: Int): String {
        val heading = header(layout)[column]?.trim()?.take(30).orEmpty()
        return if (heading.isBlank()) columnName(column) else "${columnName(column)} · $heading"
    }

    fun preview(layout: ExcelImportLayout, nowMs: Long): ExcelAiPreview {
        val info = sheets.firstOrNull { it.index == layout.sheet } ?: error("请选择工作表")
        require(layout.firstRow in 1..layout.lastRow) { "起止行范围无效" }
        require(layout.valueColumn in info.columns && (layout.timeColumn == null || layout.timeColumn in info.columns)) {
            "请选择工作表中的列"
        }
        require(layout.valueColumn != layout.timeColumn) { "读数列和时间列需要使用不同列" }
        val sheet = book.sheets[layout.sheet]
        val originalHeader = header(layout)
        val detectedUnit = headerUnit(originalHeader[layout.valueColumn].orEmpty())
        if (detectedUnit != null) {
            require(detectedUnit in allowedUnits.getValue(target.type)) {
                "表头单位 $detectedUnit 与${target.type.labelZh}不匹配，请返回录入页检查因子"
            }
        }
        val adjustedTarget = if (detectedUnit != null && detectedUnit != MonitoringExcel.canonicalUnit(target.unit)) {
            target.copy(unit = detectedUnit, metric = MonitoringExcel.defaultMetric(target.type, detectedUnit))
        } else target
        val mappedHeader = originalHeader.filter { (col, name) ->
            col != layout.valueColumn && col != layout.timeColumn &&
                name.normalized() !in valueHeaders && name.normalized() !in timeHeaders
        }.toMutableMap()
        mappedHeader[layout.valueColumn] = "数值"
        layout.timeColumn?.let { mappedHeader[it] = "时间" }

        val examples = ArrayList<ExcelSampleRow>(3)
        val skipped = ArrayList<Int>(4)
        var skippedCount = 0
        val parsed = mutableListOf(XlsxWorkbook.Row(layout.firstRow - 1, mappedHeader))
        for (row in sheet.rows) {
            if (row.line !in layout.firstRow..layout.lastRow || row.cells.isEmpty()) continue
            val value = numeric(row.cells[layout.valueColumn])
            val rawTime = layout.timeColumn?.let(row.cells::get)
            val time = rawTime?.let(::timestamp)
            if (value == null || (layout.timeColumn != null && time == null) || isFooter(row, layout.valueColumn)) {
                skippedCount++
                if (skipped.size < 4) skipped += row.line
                continue
            }
            val cells = row.cells.toMutableMap()
            cells[layout.valueColumn] = value.toString()
            if (time != null) cells[requireNotNull(layout.timeColumn)] = Instant.ofEpochMilli(time).toString()
            parsed += row.copy(cells = cells)
            if (examples.size < 3) examples += ExcelSampleRow(row.line, row.cells.getValue(layout.valueColumn), rawTime)
        }
        require(parsed.size > 1) { "所选范围没有有效读数，请核对读数列和时间列" }
        val mappedBook = XlsxWorkbook.Book(listOf(XlsxWorkbook.Sheet(sheet.name, parsed)), book.date1904)
        val records = MonitoringExcel.readBook(mappedBook, adjustedTarget, nowMs, zone)
        return ExcelAiPreview(records, examples, skippedCount, skipped)
    }

    private fun header(layout: ExcelImportLayout): Map<Int, String> =
        book.sheets[layout.sheet].rows.lastOrNull { it.line < layout.firstRow }?.cells.orEmpty()

    private fun timestamp(raw: String): Long? {
        val text = raw.trim()
        text.toLongOrNull()?.takeIf { it in 946_684_800L..4_102_444_800L }?.let { return it * 1_000 }
        MonitoringExcel.parseDate(text, zone, book.date1904)?.let { return it }
        val date = text.replace('年', '-').replace('月', '-').replace("日", "")
            .replace('/', '-').replace(' ', 'T')
        return runCatching { LocalDateTime.parse(date, flexibleDateTime).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(date, flexibleDate).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun valueHeaderScore(label: String): Int {
        val text = label.normalized()
        return when {
            text in valueHeaders -> 20
            headerUnit(text) in allowedUnits.getValue(target.type) -> 19
            listOf("噪声", "声级", "照度", "振动", "温度", "场强", "读数", "leq", "level").any(text::contains) -> 14
            text.isNotBlank() -> 2
            else -> 0
        }
    }
}

private val valueHeaders = setOf("数值", "测量值", "value", "reading")
private val timeHeaders = setOf("时间", "时间戳", "日期", "timestamp", "datetime", "time")
private val groupingNumber = Regex("[+-]?\\d{1,3}(,\\d{3})+(\\.\\d+)?")
private val dateText = Regex("^(\\d{4}[-/年]\\d{1,2}|\\d{10}|\\d{13})")
private val flexibleDateTime = DateTimeFormatter.ofPattern("uuuu-M-d'T'H:m[:s][.SSS]").withResolverStyle(ResolverStyle.STRICT)
private val flexibleDate = DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT)
private val footer = Regex("^(合计|总计|汇总|平均值|最大值|最小值|total|subtotal|average)([:：].*)?$", RegexOption.IGNORE_CASE)
private val unitPatterns = listOf(
    "dB(A)" to """(?<![a-z])db\s*\(a\)|(?<![a-z])dba(?![a-z])""",
    "dBFS" to """(?<![a-z])dbfs(?![a-z])""",
    "dB" to """(?<![a-z])db(?![a-z])""",
    "℃" to """℃|°\s*c""",
    "lx" to """(?<![a-z])(lx|lux)(?![a-z])""",
    "m/s²" to """m\s*/\s*s(?:²|\^?2)""",
    "W/m²" to """w\s*/\s*m(?:²|\^?2)""",
    "V/m" to """v\s*/\s*m(?![a-z])""",
    "A/m" to """a\s*/\s*m(?![a-z])""",
    "μT" to """[μµ]t|(?<![a-z])ut(?![a-z])"""
).map { (unit, expression) -> unit to Regex(expression) }
private val allowedUnits = mapOf(
    PollutionType.NOISE to setOf("dB(A)", "dB", "dBFS"),
    PollutionType.LIGHT to setOf("lx"),
    PollutionType.VIBRATION to setOf("dB", "m/s²"),
    PollutionType.THERMAL to setOf("℃"),
    PollutionType.ELECTROMAGNETIC to setOf("V/m", "A/m", "μT", "W/m²")
)

private fun String.normalized() = trim().lowercase(Locale.ROOT).replace('（', '(').replace('）', ')')
private fun headerUnit(raw: String): String? = raw.normalized().let { text ->
    unitPatterns.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first
}
private fun isDateText(raw: String) = dateText.containsMatchIn(raw.trim())
private fun isTimeHeader(raw: String): Boolean {
    val text = raw.normalized()
    return text in timeHeaders || "时间" in text || "日期" in text || "时刻" in text || text.startsWith("date")
}
private fun isAuxiliaryHeader(raw: String): Boolean {
    val text = raw.normalized()
    return text in setOf("序号", "编号", "索引", "index", "no", "no.", "#", "id", "limit", "threshold") ||
        listOf("限值", "阈值", "采样时长", "频率", "frequency", "sample duration").any(text::contains)
}
private fun isFooter(row: XlsxWorkbook.Row, valueColumn: Int) =
    row.cells.any { (col, cell) -> col != valueColumn && footer.matches(cell.trim()) }

private fun numeric(raw: String?): Double? {
    val text = raw?.trim() ?: return null
    val normalized = if (groupingNumber.matches(text)) text.replace(",", "") else text
    return normalized.toDoubleOrNull()?.takeIf { (it * it).isFinite() }
}

private fun columnName(index: Int): String {
    var column = index + 1
    val reversed = StringBuilder()
    while (column > 0) {
        column--
        reversed.append(('A'.code + column % 26).toChar())
        column /= 26
    }
    return reversed.reverse().toString()
}
