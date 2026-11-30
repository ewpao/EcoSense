package com.ecosense.app.core.data

import com.ecosense.app.core.data.exchange.MonitoringExcel
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MonitoringExcelTest {
    private val target = ExcelImportTarget("library", PollutionType.NOISE, "dB(A)", "LAeq")
    private val now = Instant.parse("2026-11-29T01:00:00Z").toEpochMilli()
    private val utc = ZoneId.of("UTC")

    @Test
    fun importsSharedStringsAndExcelDatesAsTwoNamedRecordsAtOneLocation() {
        val records = MonitoringExcel.read(workbook().inputStream(), target, now, utc)
        assertThat(records.map { it.session.title }).containsExactly("北门 & 上午", "北门晚间").inOrder()
        assertThat(records.map { it.session.pointId }.distinct()).containsExactly("library")
        assertThat(records.first().rows.map { it.value }).containsExactly(61.0, 63.0).inOrder()
        assertThat(records.first().rows.first().timestamp)
            .isEqualTo(Instant.parse("2024-01-01T12:00:00Z").toEpochMilli())
        assertThat(records.first().session.avgValue).isEqualTo(62.0)
        assertThat(records.first().session.source).isEqualTo(DataSource.MANUAL)
        assertThat(records.first().session.leqValue).isNull()
        assertThat(records.last().rows.single().timestamp).isGreaterThan(now)
        assertThat(records.last().session.notes).contains("按行序")
    }

    @Test
    fun exportsAStandardsWorkbookAndRoundTripsBothRecordsAndAllRows() = runBlocking {
        val records = MonitoringExcel.read(workbook().inputStream(), target, now, utc)
        val sink = ByteArrayOutputStream()
        MonitoringExcel.write(sink, records.map { it.session }, "图书馆") { id ->
            records.single { it.session.id == id }
        }
        val bytes = sink.toByteArray()
        val names = mutableSetOf<String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) names += (zip.nextEntry ?: break).name
        }
        assertThat(names).containsAtLeast("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml")
        val restored = MonitoringExcel.read(bytes.inputStream(), target.copy(pointId = "east-wing"), now, utc)
        assertThat(restored.map { it.session.title }).containsExactly("北门 & 上午", "北门晚间").inOrder()
        assertThat(restored.flatMap { it.rows }.map { it.value }).containsExactly(61.0, 63.0, 57.0).inOrder()
        assertThat(restored.map { it.session.pointId }.distinct()).containsExactly("east-wing")
        assertThat(restored.last().session.notes).contains("按行序")
    }

    private fun workbook(): ByteArray {
        val xml = mapOf(
            "xl/workbook.xml" to """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="采集数据" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/data.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>记录名称</t></si><si><t>数值</t></si><si><t>时间</t></si><si><r><t>北门 &amp; </t></r><r><t>上午</t></r></si><si><t>北门晚间</t></si></sst>""",
            "xl/worksheets/data.xml" to """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c><c r="D1" t="s"><v>2</v></c></row>
                <row r="2"><c r="A2" t="s"><v>3</v></c><c r="C2"><v>61</v></c><c r="D2"><v>45292.5</v></c></row>
                <row r="3"><c r="A3" t="s"><v>3</v></c><c r="C3"><v>63</v></c><c r="D3"><v>45292.75</v></c></row>
                <row r="4"><c r="A4" t="s"><v>4</v></c><c r="C4"><v>57</v></c></row>
                </sheetData></worksheet>"""
        )
        val sink = ByteArrayOutputStream()
        ZipOutputStream(sink).use { zip ->
            xml.forEach { (name, contents) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(contents.toByteArray())
                zip.closeEntry()
            }
        }
        return sink.toByteArray()
    }
}
