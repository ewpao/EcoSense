package com.ecosense.app.feature.monitor

import android.content.Context
import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.feature.advisor.AnalysisNote
import com.ecosense.app.feature.advisor.ReferenceArticle
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.Closeable
import java.io.OutputStream
import java.text.BreakIterator
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class AnalysisPdfData(
    val record: MonitoringRecord,
    val location: String?,
    val evaluation: EvaluationResult?,
    val note: AnalysisNote?,
    val references: List<ReferenceArticle>,
    val generatedAt: Long
)

internal object AnalysisPdf {
    const val MIME = "application/pdf"
    private const val FONT = "fonts/NotoSansSC-Regular.ttf"

    fun fileName(title: String): String {
        val clean = title.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "-").take(54)
        return "EcoSense-${clean.ifBlank { "分析报告" }}.pdf"
    }

    fun write(context: Context, output: OutputStream, data: AnalysisPdfData) {
        writeReport(context, output, "EcoSense 环境物理分析报告", data.record.session.displayTitle()) { pages ->
            writeMonitoringPages(pages, data)
        }
    }

    fun writeExperiment(
        context: Context, output: OutputStream, experiment: Experiment, generatedAt: Long, location: String? = null,
        verification: NoiseVerification? = null
    ) {
        writeReport(context, output, "EcoSense 物理性污染实验报告", experiment.title) { pages ->
            pages.cover(experiment.title, "生成于 ${date(generatedAt)}", heading = "物理性污染实验报告")
            pages.section("实验概况")
            val measured = experiment.usesMeasuredBaseline
            val source = if (measured) "实测基线与模型预测" else "教学模拟"
            pages.paragraph("地点  ${location ?: "未归属地点"}    ·    因子  ${experiment.pollutionType.labelZh}    ·    来源  $source")
            pages.paragraph("模型  ${experiment.modelName}")
            pages.paragraph("保存于  ${date(experiment.createdAt)}")
            experiment.summaryText.takeIf(String::isNotBlank)?.let { pages.paragraph(it) }
            val reduction = experiment.beforeValue - experiment.afterValue
            if (measured) {
                pages.stats(listOf("实测基线" to experiment.beforeValue, "预测复测" to experiment.afterValue), experiment.unit)
                pages.paragraph("预测降幅  ${formatReading(reduction)} dB")
            } else pages.stats(listOf("治理前" to experiment.beforeValue, "治理后" to experiment.afterValue,
                "前值减后值" to reduction), experiment.unit)
            pages.section("实验评价")
            pages.paragraph(experiment.evaluationOutcome(), emphasis = true)
            val parameters = experiment.noiseLabParameters()
            val result = parameters?.let {
                if (measured) estimateNoiseFromRecord(it, experiment.usesDistanceModel) else NoiseControlModel.evaluate(it)
            }
            if (!measured && parameters != null && result != null) {
                pages.paragraph(noiseExperimentExplanation(parameters, result))
            }
            experiment.assumptionsNote.takeIf(String::isNotBlank)?.let { pages.paragraph(it, muted = true) }
            pages.paragraph("现场达标评价需依据实测数据和适用标准。", muted = true)
            if (experiment.parameters.isNotEmpty()) {
                pages.section("已保存参数")
                experiment.parameters.chunked(2).forEach { pair ->
                    pages.paragraph(pair.joinToString("    ·    ") { "${it.paramLabel}  ${it.displayExperimentValue()}" }, size = 10f)
                }
            }
            if (result != null && result.curve.isNotEmpty()) {
                pages.section("距离与声级", minBody = 174f)
                pages.trend(
                    result.curve.map { it.lpBeforeDb }, emptyList(), experiment.unit, rowOrder = true,
                    comparison = result.curve.map { it.lpAfterDb },
                    axisLabels = "${result.curve.first().distanceM.toInt()} m" to "${result.curve.last().distanceM.toInt()} m"
                )
            }
            if (verification != null) {
                pages.section("复测验证")
                pages.paragraph("治理前记录  ${verification.before.session.displayTitle()} · LAeq ${formatReading(verification.before.leq)} dB(A)")
                pages.paragraph("治理后记录  ${verification.after.session.displayTitle()} · LAeq ${formatReading(verification.after.leq)} dB(A)")
                pages.stats(listOf("预测降幅" to verification.predictedReduction, "实测降幅" to verification.measuredReduction,
                    "实测值减预测值" to verification.measuredMinusPrediction), "dB")
                verification.warnings.forEach { pages.paragraph(it, muted = true) }
            } else if (measured) {
                pages.paragraph(if (experiment.baselineRecordId == null) "原始基线记录已不可用。" else "尚无可用的关联复测记录。",
                    muted = true)
            }
        }
    }

    private fun writeReport(
        context: Context,
        output: OutputStream,
        title: String,
        subject: String,
        render: (ReportPages) -> Unit
    ) {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument().use { document ->
            document.documentInformation.title = title
            document.documentInformation.subject = subject
            document.documentInformation.author = "EcoSense"
            val font = context.assets.open(FONT).use { PDType0Font.load(document, it, true) }
            ReportPages(document, font).use(render)
            document.save(output)
        }
    }

    private fun writeMonitoringPages(pages: ReportPages, data: AnalysisPdfData) {
        val session = data.record.session
        val summary = data.record.summary ?: data.record.rows.firstOrNull()
        val rowOrder = session.notes.contains("按行序")
        pages.cover(data.record.session.displayTitle(), "生成于 ${date(data.generatedAt)}")
        pages.section("记录概况")
        pages.paragraph("地点  ${data.location ?: "未归属地点"}    ·    因子  ${session.pollutionType.labelZh}")
        pages.paragraph("来源  ${session.sourceLabel()}    ·    指标  ${summary?.metricSubType ?: "未记录"}    ·    单位  ${session.unit}")
        pages.paragraph("采集时间  " + when {
            rowOrder -> "按工作簿行序记录"
            session.endTime > session.startTime -> "${date(session.startTime)} 至 ${date(session.endTime)}"
            else -> date(session.startTime)
        })
        val count = data.record.rows.size
        pages.paragraph("有效读数  $count 个    ·    校准状态  ${if (session.calibrated) "已校准" else "未校准"}" +
            if (session.durationSec > 0) "    ·    记录时长  ${session.durationSec} 秒" else "")
        pages.stats(listOf("最小值" to session.minValue, "最大值" to session.maxValue, "均值" to session.avgValue) +
            listOfNotNull(session.leqValue?.let { "等效声级" to it }), session.unit)
        pages.section("本机评价")
        val result = data.evaluation
        pages.paragraph(listOfNotNull(
            result?.status?.labelZh ?: session.evaluationStatus.labelZh,
            result?.standardCode ?: session.standardId
        ).joinToString("  ·  "), emphasis = true)
        result?.reason?.takeIf(String::isNotBlank)?.let { pages.paragraph(it) }
        result?.caveat?.takeIf(String::isNotBlank)?.let { pages.paragraph(it, muted = true) }
        val readings = data.record.rows.filter { it.value.isFinite() }.sortedBy { it.timestamp }
        if (readings.isNotEmpty()) {
            pages.section(if (readings.size == 1) "单点读数" else "记录趋势", minBody = 164f)
            pages.trend(readings.map { it.value }, readings.map { it.timestamp }, session.unit, rowOrder)
        }
        data.note?.let { note ->
            pages.section("端侧 AI 解读")
            pages.paragraph(note.text)
            if (data.references.isNotEmpty()) {
                pages.section("参考资料")
                data.references.forEach { article ->
                    pages.paragraph("${article.code}  ${article.title} · ${article.publisher}", emphasis = true)
                    pages.paragraph(article.url, muted = true)
                }
            }
        }
    }
}

private class ReportPages(private val document: PDDocument, private val font: PDType0Font) : Closeable {
    private val paper = PDRectangle.A4
    private val textColor = PdfColor(24, 33, 40)
    private val mutedColor = PdfColor(79, 93, 101)
    private val accent = PdfColor(10, 109, 103)
    private val border = PdfColor(214, 227, 228)
    private val wash = PdfColor(238, 246, 245)
    private val widths = HashMap<Int, Glyph>()
    private val contentWidth = paper.width - 2 * MARGIN
    private val number = DecimalFormat("0.####", DecimalFormatSymbols(Locale.ROOT))
    private val scientific = DecimalFormat("0.###E0", DecimalFormatSymbols(Locale.ROOT))
    private lateinit var stream: PDPageContentStream
    private var pageNumber = 0
    private var y = 0f

    init { newPage() }

    fun cover(title: String, date: String, heading: String = "环境物理分析报告") {
        paragraph(heading, size = 23f, emphasis = true)
        paragraph(title, size = 16f)
        paragraph(date, size = 9f, muted = true)
        y -= 8f
    }

    fun section(title: String, minBody: Float = 20f) {
        ensureSpace(31f + minBody)
        y -= 9f
        fill(MARGIN, y - 1, 3f, 13f, accent)
        draw(title, MARGIN + 9, y, 13f, accent)
        y -= 22f
    }

    fun paragraph(value: String, size: Float = 10.5f, emphasis: Boolean = false, muted: Boolean = false) {
        val ink = when {
            emphasis -> accent
            muted -> mutedColor
            else -> textColor
        }
        val advance = size * 1.63f
        for (line in value.replace("\r", "").split('\n')) {
            if (line.isBlank()) {
                ensureSpace(6f)
                y -= 6f
                continue
            }
            val parts = wrap(line, size, contentWidth)
            if (parts.size in 1..3) ensureSpace(parts.size * advance + 3f)
            for (part in parts) {
                ensureSpace(advance)
                draw(part, MARGIN, y, size, ink)
                y -= advance
            }
        }
        y -= 3f
    }

    fun stats(values: List<Pair<String, Double>>, unit: String) {
        ensureSpace(63f)
        val gap = 8f
        val width = (contentWidth - (values.size - 1) * gap) / values.size
        for ((index, item) in values.withIndex()) {
            val x = MARGIN + index * (gap + width)
            fill(x, y - 42, width, 53f, wash)
            draw(item.first, x + 9, y - 3, 9f, mutedColor)
            draw(format(item.second), x + 9, y - 22, 14f, textColor)
            draw(unit, x + 9, y - 34, 7.5f, mutedColor)
        }
        y -= 56f
    }

    fun trend(
        values: List<Double>,
        timestamps: List<Long>,
        unit: String,
        rowOrder: Boolean,
        comparison: List<Double> = emptyList(),
        axisLabels: Pair<String, String>? = null
    ) {
        val showComparison = comparison.isNotEmpty()
        ensureSpace(if (showComparison) 174f else 164f)
        val low = values.min().let { minOf(it, comparison.minOrNull() ?: it) }
        val high = values.max().let { maxOf(it, comparison.maxOrNull() ?: it) }
        val highLabel = "${format(high)} $unit"
        val lowLabel = "${format(low)} $unit"
        val left = MARGIN + maxOf(56f, width(highLabel, 8f) + 9f, width(lowLabel, 8f) + 9f)
        val right = paper.width - MARGIN - 4
        val top = y - 14
        val bottom = y - 122
        draw(highLabel, MARGIN, top - 3, 8f, mutedColor)
        if (high != low) draw(lowLabel, MARGIN, bottom - 3, 8f, mutedColor)
        repeat(3) { index ->
            line(left, bottom + (top - bottom) * index / 2, right, bottom + (top - bottom) * index / 2, border)
        }
        val firstTime = timestamps.firstOrNull() ?: 0L
        val lastTime = timestamps.lastOrNull() ?: 0L
        val timed = !rowOrder && firstTime < lastTime
        val stride = ((values.size + 159) / 160).coerceAtLeast(1)
        val indices = values.indices.chunked(stride).flatMap { bucket ->
            listOf(bucket.minBy { values[it] }, bucket.maxBy { values[it] }).distinct().sorted()
        }.let { (it + listOf(0, values.lastIndex)).distinct().sorted() }
        fun series(readings: List<Double>, color: PdfColor, dashed: Boolean = false) {
            stream.setStrokingColor(color.r, color.g, color.b)
            stream.setLineWidth(1.5f)
            if (dashed) stream.setLineDashPattern(floatArrayOf(5f, 3f), 0f)
            for ((position, index) in indices.withIndex()) {
                val fraction = when {
                    timed -> (timestamps[index] - firstTime).toDouble() / (lastTime - firstTime)
                    values.size == 1 -> 0.5
                    else -> index.toDouble() / values.lastIndex
                }.coerceIn(0.0, 1.0)
                val height = if (high > low) (readings[index] - low) / (high - low) else 0.5
                val px = left + (right - left) * fraction.toFloat()
                val py = bottom + (top - bottom) * height.toFloat()
                if (indices.size == 1) fill(px - 2f, py - 2f, 4f, 4f, color)
                else if (position == 0) stream.moveTo(px, py) else stream.lineTo(px, py)
            }
            if (indices.size > 1) stream.stroke()
            if (dashed) stream.setLineDashPattern(floatArrayOf(), 0f)
        }
        series(values, accent)
        val afterColor = PdfColor(166, 75, 28)
        if (showComparison) series(comparison, afterColor, dashed = true)
        val startLabel = axisLabels?.first ?: if (timed) date(firstTime, clock = true) else "第 1 点"
        val endLabel = axisLabels?.second ?: if (timed) date(lastTime, clock = true) else "第 ${values.size} 点"
        draw(startLabel, left, bottom - 15, 8f, mutedColor)
        if (values.size > 1) draw(endLabel, right - width(endLabel, 8f), bottom - 15, 8f, mutedColor)
        if (showComparison) {
            draw("治理前（实线）", left, bottom - 32, 8f, accent)
            draw("治理后（虚线）", left + 88, bottom - 32, 8f, afterColor)
        }
        y = bottom - if (showComparison) 44 else 32
    }

    private fun format(value: Double): String {
        if (!value.isFinite()) return "-"
        val magnitude = kotlin.math.abs(value)
        return if (magnitude != 0.0 && (magnitude < 0.0001 || magnitude >= 10_000_000)) scientific.format(value)
        else number.format(value)
    }

    private fun glyph(codePoint: Int): Glyph = widths.getOrPut(codePoint) {
        val text = if (codePoint in 0x2010..0x2015) "-" else String(Character.toChars(codePoint))
        val canonical = Normalizer.normalize(text, Normalizer.Form.NFKC)
        for (candidate in listOf(text, canonical, "?").distinct()) {
            try {
                return@getOrPut Glyph(candidate, font.getStringWidth(candidate) / 1000f)
            } catch (_: IllegalArgumentException) {
                // Some report titles or AI responses can contain glyphs outside the embedded font.
            }
        }
        Glyph("", 0f)
    }

    private fun width(value: String, size: Float): Float =
        value.codePoints().toArray().fold(0f) { total, code -> total + glyph(code).width * size }

    private fun wrap(value: String, size: Float, limit: Float): List<String> {
        val lines = ArrayList<String>()
        val current = StringBuilder()
        var lineWidth = 0f
        fun append(piece: String, pieceWidth: Float) {
            if (current.isNotEmpty() && lineWidth + pieceWidth > limit) {
                lines += current.toString().trimEnd()
                current.clear()
                lineWidth = 0f
            }
            if (current.isNotEmpty() || piece.isNotBlank()) {
                current.append(piece)
                lineWidth += pieceWidth
            }
        }
        val breaks = BreakIterator.getLineInstance(Locale.SIMPLIFIED_CHINESE).apply { setText(value) }
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            val segment = value.substring(start, end)
            val segmentWidth = width(segment, size)
            if (segmentWidth <= limit) append(segment, segmentWidth)
            else segment.codePoints().toArray().forEach { code ->
                val item = glyph(code)
                append(item.text, item.width * size)
            }
            start = end
            end = breaks.next()
        }
        if (current.isNotEmpty()) lines += current.toString().trimEnd()
        return lines
    }

    private fun newPage() {
        if (pageNumber > 0) closePage()
        val page = PDPage(paper)
        document.addPage(page)
        stream = PDPageContentStream(document, page)
        pageNumber++
        fill(0f, paper.height - 6, paper.width, 6f, accent)
        draw("EcoSense", MARGIN, paper.height - 38, 12f, accent)
        draw("环境物理感知", MARGIN + 78, paper.height - 38, 9f, mutedColor)
        y = paper.height - 73
    }

    private fun ensureSpace(height: Float) {
        if (y - height < 56f) newPage()
    }

    private fun closePage() {
        line(MARGIN, 43f, paper.width - MARGIN, 43f, border)
        draw("EcoSense · 环境物理记录与课堂分析", MARGIN, 28f, 8f, mutedColor)
        val page = "第 $pageNumber 页"
        draw(page, paper.width - MARGIN - width(page, 8f), 28f, 8f, mutedColor)
        stream.close()
    }

    private fun draw(value: String, x: Float, y: Float, size: Float, color: PdfColor) {
        stream.beginText()
        stream.setFont(font, size)
        stream.setNonStrokingColor(color.r, color.g, color.b)
        stream.newLineAtOffset(x, y)
        val text = value.codePoints().toArray().joinToString("") { glyph(it).text }
        stream.showText(text)
        stream.endText()
    }

    private fun fill(x: Float, y: Float, width: Float, height: Float, color: PdfColor) {
        stream.setNonStrokingColor(color.r, color.g, color.b)
        stream.addRect(x, y, width, height)
        stream.fill()
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: PdfColor) {
        stream.setStrokingColor(color.r, color.g, color.b)
        stream.setLineWidth(0.65f)
        stream.moveTo(x1, y1)
        stream.lineTo(x2, y2)
        stream.stroke()
    }

    override fun close() = closePage()

    private data class Glyph(val text: String, val width: Float)
    private data class PdfColor(val r: Int, val g: Int, val b: Int)

    companion object { private const val MARGIN = 42f }
}

private fun date(milliseconds: Long, clock: Boolean = false): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(if (clock) "HH:mm:ss" else "yyyy-MM-dd HH:mm:ss", Locale.ROOT))
