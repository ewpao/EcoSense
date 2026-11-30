package com.ecosense.app.core.data

import com.ecosense.app.core.data.exchange.ExcelAiWorkbook
import com.ecosense.app.core.data.exchange.ExcelImportTarget
import com.ecosense.app.core.data.exchange.XlsxWorkbook
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExcelAiWorkbookTest {
    private val zone = ZoneId.of("UTC")
    private val noise = ExcelImportTarget("lab", PollutionType.NOISE, "dB(A)", "LAeq")

    @Test
    fun irregularColumnMappingPreservesSamplesAndSkipsInvalidRows() = runBlocking {
        val workbook = ExcelAiWorkbook(noiseSheet().inputStream(), noise, zone)
        val layout = workbook.candidates().first()
        assertThat(layout.firstRow).isEqualTo(4)
        assertThat(layout.valueColumn).isEqualTo(2)
        assertThat(layout.timeColumn).isEqualTo(1)

        val preview = workbook.preview(layout, nowMs = 0)
        val record = preview.records.single()
        assertThat(record.session.pointId).isEqualTo("lab")
        assertThat(record.session.unit).isEqualTo("dB(A)")
        assertThat(record.rows.map { it.value }).containsExactly(51.2, 48.9).inOrder()
        assertThat(record.rows.first().timestamp).isEqualTo(Instant.parse("2026-11-29T08:07:00Z").toEpochMilli())
        assertThat(preview.skippedExamples).containsExactly(6, 7).inOrder()
        assertThat(preview.examples.map { it.line }).containsExactly(4, 5).inOrder()
    }

    @Test
    fun previewRejectsNoiseUnitsForLightAndCanUseRowOrder() = runBlocking {
        val wrong = ExcelAiWorkbook(noiseSheet().inputStream(), noise.copy(type = PollutionType.LIGHT, unit = "lx"), zone)
        val layout = wrong.candidates().first { it.valueColumn == 2 && it.firstRow == 4 }
        val error = assertThrows(IllegalArgumentException::class.java) { wrong.preview(layout, nowMs = 0) }
        assertThat(error.message).contains("dB(A)")

        val workbook = ExcelAiWorkbook(noiseSheet().inputStream(), noise, zone)
        val seed = 1_800_000_000_000L
        val record = workbook.preview(layout.copy(timeColumn = null, lastRow = 5), seed).records.single()
        assertThat(record.rows.map { it.timestamp }).containsExactly(seed, seed + 1).inOrder()
        assertThat(record.session.notes).contains("按行序")
    }

    private suspend fun noiseSheet(): ByteArray = ByteArrayOutputStream().use { output ->
        XlsxWorkbook.write(output, listOf(XlsxWorkbook.OutputSheet("实测") { row ->
            row(listOf("校园实测数据"))
            row(listOf("设备 07"))
            row(listOf("序号", "采集时刻", "等效连续 A 声级（dBA）"))
            row(listOf(1, "2026/11/29 8:07", 51.2))
            row(listOf(2, "2026-11-29T08:08:00Z", 48.9))
            row(listOf(3, "无法识别的日期", 47.0))
            row(listOf("合计", null, 49.0))
        }))
        output.toByteArray()
    }
}
