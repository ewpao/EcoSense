package com.ecosense.app.core.data.exchange

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CourseExportTest {
    private val time = 1_730_000_000_000L
    private val session = MonitoringSession("r1", PollutionType.THERMAL, DataSource.MANUAL, "p1", time, time + 1000, 1,
        unit = "℃", minValue = -2.625, maxValue = -2.625, avgValue = -2.625,
        title = "=教室,\"A 区\"", notes = "Excel 导入 · 按行序")
    private val sample = Measurement("m1", PollutionType.THERMAL, -2.625, "℃", time, DataSource.MANUAL,
        false, "p1", sessionId = session.id, metricSubType = "AIR_TEMP", isSessionSummary = false)
    private val record = MonitoringRecord(session, listOf(sample.copy(id = "summary", isSessionSummary = true), sample))

    @Test
    fun csvMatchesSpreadsheetColumnsAndProtectsTextAtFormulaPositions(): Unit = runBlocking {
        val csv = ByteArrayOutputStream().apply {
            CourseExport.writeCsv(this, listOf(session), "教学点\n左侧") { record }
        }.toString(Charsets.UTF_8.name())
        assertTrue(csv.startsWith("\uFEFF\"记录ID\",\"记录名称\""))
        assertTrue(csv.contains("\"'=教室,\"\"A 区\"\"\""))
        assertTrue(csv.contains("\"教学点\n左侧\""))
        assertTrue(csv.contains("\"AIR_TEMP\",\"℃\",,-2.625,"))
        assertTrue(csv.endsWith("\r\n"))
        val xlsx = ByteArrayOutputStream().apply { MonitoringExcel.write(this, listOf(session), "教学点") { record } }
        val rows = XlsxWorkbook.read(xlsx.toByteArray().inputStream()).sheets.single { it.name == MonitoringExcel.SAMPLE_SHEET }.rows
        assertEquals(MonitoringExcel.sampleHeader, rows.first().cells.values.toList())
        assertEquals("-2.625", rows[1].cells[7])
    }

    @Test
    fun versionedJsonPreservesUnitsPrecisionAndExperimentProvenance(): Unit = runBlocking {
        val plan = Experiment("e1", PollutionType.THERMAL, "导热对照", "一维导热", 80.0, 40.0, 40.0, "W",
            "样例", "均质板 ΔT", time,
            parameters = listOf(ExperimentParameter(experimentId = "e1", paramKey = "thickness", paramLabel = "厚度", paramValue = 4.0, unit = "cm")),
            pointId = "p1")
        val json = ByteArrayOutputStream().apply {
            CourseExport.writeJson(this, listOf(session.id), "教学点", { record }, plan)
        }.toString(Charsets.UTF_8.name())
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals(1, root.getValue("schemaVersion").jsonPrimitive.int)
        val experiment = root.getValue("experiment").jsonObject
        assertEquals("W", experiment.getValue("unit").jsonPrimitive.content)
        assertEquals("TEACHING_SIMULATION", experiment.getValue("afterSource").jsonPrimitive.content)
        assertEquals(40.0, experiment.getValue("after").jsonPrimitive.double, 0.0)
        assertEquals("cm", experiment.getValue("parameters").jsonArray.single().jsonObject.getValue("unit").jsonPrimitive.content)
        val exported = root.getValue("records").jsonArray.single().jsonObject
        assertEquals("MANUAL", exported.getValue("source").jsonPrimitive.content)
        assertEquals(session.title, exported.getValue("title").jsonPrimitive.content)
        assertEquals(JsonNull, exported.getValue("startTimeMs"))
        val reading = exported.getValue("samples").jsonArray.single().jsonObject
        assertEquals(JsonNull, reading.getValue("timestampMs"))
        assertEquals("℃", reading.getValue("unit").jsonPrimitive.content)
        assertEquals(-2.625, reading.getValue("value").jsonPrimitive.double, 0.0)
    }
}
