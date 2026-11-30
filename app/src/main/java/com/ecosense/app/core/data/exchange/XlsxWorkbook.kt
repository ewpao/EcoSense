package com.ecosense.app.core.data.exchange

import android.util.Xml
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.xmlpull.v1.XmlPullParser

const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

internal object XlsxWorkbook {
    private const val SPREADSHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val DOCUMENT_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PACKAGE_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val MAX_XML_BYTES = 32 * 1024 * 1024
    private const val MAX_IMPORT_ROWS = 60_000
    private const val MAX_COLUMNS = 256
    private const val EXCEL_MAX_ROWS = 1_048_576
    private val sheetPath = Regex("xl/worksheets/[^/]+\\.xml")

    data class Row(val line: Int, val cells: Map<Int, String>)
    data class Sheet(val name: String, val rows: List<Row>)
    data class Book(val sheets: List<Sheet>, val date1904: Boolean)
    class OutputSheet(val name: String, val writeRows: suspend ((List<Any?>) -> Unit) -> Unit)

    suspend fun write(output: OutputStream, sheets: List<OutputSheet>) {
        ZipOutputStream(output).use { zip ->
            val sheetTypes = sheets.indices.joinToString("") { index ->
                """<Override PartName="/xl/worksheets/sheet${index + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            zip.text("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>$sheetTypes</Types>""")
            zip.text("_rels/.rels", """<Relationships xmlns="$PACKAGE_REL"><Relationship Id="rId1" Type="$DOCUMENT_REL/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            val sheetList = sheets.mapIndexed { i, sheet ->
                """<sheet name="${escape(sheet.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>"""
            }.joinToString("")
            zip.text("xl/workbook.xml", """<workbook xmlns="$SPREADSHEET" xmlns:r="$DOCUMENT_REL"><sheets>$sheetList</sheets></workbook>""")
            val rels = sheets.indices.joinToString("") { i ->
                """<Relationship Id="rId${i + 1}" Type="$DOCUMENT_REL/worksheet" Target="worksheets/sheet${i + 1}.xml"/>"""
            }
            zip.text("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$PACKAGE_REL">$rels</Relationships>""")

            sheets.forEachIndexed { i, sheet ->
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val writer = OutputStreamWriter(zip, Charsets.UTF_8).buffered()
                writer.write("""$XML_DECLARATION<worksheet xmlns="$SPREADSHEET"><sheetData>""")
                var row = 0
                sheet.writeRows { values ->
                    row++
                    require(row <= EXCEL_MAX_ROWS) { "超出 Excel 单个工作表容量，请减少这次导出的记录" }
                    writer.append("<row r=\"").append(row.toString()).append("\">")
                    values.forEachIndexed { index, value ->
                        if (value != null) {
                            val address = "${columnName(index)}$row"
                            if (value is Number && value.toDouble().isFinite()) {
                                writer.write("""<c r="$address"><v>$value</v></c>""")
                            } else {
                                writer.write("""<c r="$address" t="inlineStr"><is><t xml:space="preserve">${escape(value.toString())}</t></is></c>""")
                            }
                        }
                    }
                    writer.write("</row>")
                }
                writer.write("</sheetData></worksheet>")
                writer.flush()
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream): Book {
        val entries = readParts(input)
        val workbook = entries["xl/workbook.xml"] ?: error("文件不是有效的 .xlsx 工作簿")
        val names = linkedMapOf<String, String>()
        var date1904 = false
        parser(workbook).forEachStart { tag ->
            when (tag.name) {
                "workbookPr" -> date1904 = tag.attribute("date1904") in listOf("1", "true")
                "sheet" -> {
                    val id = tag.getAttributeValue(DOCUMENT_REL, "id")
                        ?: (0 until tag.attributeCount).firstOrNull { tag.getAttributeName(it) == "id" }
                            ?.let(tag::getAttributeValue)
                    if (id != null) names[id] = tag.attribute("name").orEmpty()
                }
            }
        }
        val rels = mutableMapOf<String, String>()
        entries["xl/_rels/workbook.xml.rels"]?.let { contents ->
            parser(contents).forEachStart { tag ->
                if (tag.name == "Relationship" && tag.attribute("TargetMode") != "External") {
                    val target = tag.attribute("Target").orEmpty().removePrefix("/")
                    val path = if (target.startsWith("xl/")) target else "xl/${target.removePrefix("./")}"
                    tag.attribute("Id")?.let { rels[it] = path }
                }
            }
        }
        val sharedStrings = ArrayList<String>()
        entries["xl/sharedStrings.xml"]?.let { contents ->
            parser(contents).forEachStart { tag ->
                if (tag.name == "si") sharedStrings.add(textParts(tag, "t"))
            }
        }
        val worksheets = names.mapNotNull { (id, name) -> rels[id]?.takeIf { it in entries }?.let { name to it } }
            .ifEmpty { entries.keys.filter(sheetPath::matches).sorted().map { it.substringAfterLast('/').substringBefore('.') to it } }
        require(worksheets.isNotEmpty()) { "Excel 文件没有可读取的工作表" }
        val result = ArrayList<Sheet>()
        var totalRows = 0
        for ((name, path) in worksheets) {
            val rows = readRows(entries.getValue(path), sharedStrings) {
                require(++totalRows <= MAX_IMPORT_ROWS) { "Excel 文件行数超过 $MAX_IMPORT_ROWS，请拆分后再导入" }
            }
            result.add(Sheet(name, rows))
        }
        return Book(result, date1904)
    }

    private fun readParts(input: InputStream): Map<String, ByteArray> {
        val parts = linkedMapOf<String, ByteArray>()
        val buffer = ByteArray(16_384)
        var total = 0L
        var count = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= 1024) { "Excel 文件包含过多组件" }
                val wanted = entry.name in setOf("xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/sharedStrings.xml") ||
                    sheetPath.matches(entry.name)
                val bytes = if (wanted && !entry.isDirectory) ByteArrayOutputStream() else null
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_XML_BYTES) { "Excel 文件解压后超过 32 MB，请拆分后再导入" }
                    bytes?.write(buffer, 0, n)
                }
                if (bytes != null) parts[entry.name] = bytes.toByteArray()
                zip.closeEntry()
            }
        }
        return parts
    }

    private fun readRows(bytes: ByteArray, strings: List<String>, rowRead: () -> Unit): List<Row> {
        val rows = ArrayList<Row>()
        parser(bytes).forEachStart { tag ->
            if (tag.name == "row") {
                rowRead()
                val line = tag.attribute("r")?.toIntOrNull() ?: (rows.lastOrNull()?.line ?: 0) + 1
                val cells = mutableMapOf<Int, String>()
                var nextColumn = 0
                val rowDepth = tag.depth
                while (tag.next() != XmlPullParser.END_DOCUMENT) {
                    if (tag.eventType == XmlPullParser.END_TAG && tag.depth == rowDepth) break
                    if (tag.eventType != XmlPullParser.START_TAG || tag.name != "c") continue
                    val index = tag.attribute("r")?.let(::columnIndex) ?: nextColumn
                    nextColumn = index + 1
                    val type = tag.attribute("t")
                    val raw = textParts(tag, if (type == "inlineStr") "t" else "v")
                    if (index in 0 until MAX_COLUMNS && raw.isNotBlank()) {
                        cells[index] = if (type == "s") raw.toIntOrNull()?.let(strings::getOrNull).orEmpty() else raw
                    }
                }
                if (cells.isNotEmpty()) rows.add(Row(line, cells))
            }
        }
        return rows
    }

    private fun parser(bytes: ByteArray): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setInput(bytes.inputStream(), null)
    }

    private inline fun XmlPullParser.forEachStart(action: (XmlPullParser) -> Unit) {
        while (next() != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) action(this)
        }
    }

    private fun XmlPullParser.attribute(name: String) = getAttributeValue(null, name)

    private fun textParts(parser: XmlPullParser, name: String): String {
        val depth = parser.depth
        return buildString {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth) break
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == name) append(parser.nextText())
            }
        }
    }

    private fun ZipOutputStream.text(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write((XML_DECLARATION + content).toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escape(text: String): String = buildString {
        for (char in text) {
            when (char) {
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\n', '\t', '\r' -> append(char)
                else -> if (char >= ' ' && char != '\uFFFE' && char != '\uFFFF') append(char)
            }
        }
    }

    private fun columnName(index: Int): String {
        var value = index + 1
        val name = StringBuilder()
        while (value > 0) {
            value--
            name.append(('A'.code + value % 26).toChar())
            value /= 26
        }
        return name.reverse().toString()
    }

    private fun columnIndex(address: String): Int {
        var index = 0
        for (char in address.takeWhile(Char::isLetter).take(5)) index = index * 26 + char.uppercaseChar().code - 'A'.code + 1
        return index - 1
    }
}
