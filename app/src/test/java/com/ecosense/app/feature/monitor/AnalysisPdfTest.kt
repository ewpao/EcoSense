package com.ecosense.app.feature.monitor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.feature.advisor.AnalysisNote
import com.ecosense.app.feature.advisor.ReferenceLibrary
import com.google.common.truth.Truth.assertThat
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnalysisPdfTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val stamp = Instant.parse("2026-11-29T01:10:00Z").toEpochMilli()
    private val interpretation = "读数在采样时段内波动，峰值高于均值。下次记录相同点位的工况和功能区，再比对治理前后的数据。"

    @Test
    fun exportedReportIncludesChineseRecordChartEvaluationAndReferences() {
        val bytes = createPdf(interpretation)
        PDDocument.load(bytes).use { pdf ->
            assertThat(pdf.numberOfPages).isEqualTo(1)
            val text = PDFTextStripper().getText(pdf)
            listOf("环境物理分析报告", "实验楼东侧早间噪声", "校园实验楼", "记录趋势",
                "54.2", "暂无法评价", "端侧 AI 解读", "参考资料", "GB 3096-2008").forEach {
                assertThat(text).contains(it)
            }
        }
        saveSample("report-preview.pdf", bytes)
    }

    @Test
    fun longInterpretationContinuesAcrossPagesWithFooter() {
        val bytes = createPdf((1..42).joinToString("\n") { "第 $it 段　$interpretation" })
        PDDocument.load(bytes).use { pdf ->
            assertThat(pdf.numberOfPages).isGreaterThan(1)
            val text = PDFTextStripper().getText(pdf)
            assertThat(text).contains("第 42 段")
            assertThat(text).contains("第 2 页")
        }
        saveSample("report-multipage.pdf", bytes)
    }

    @Test
    fun experimentPdfShowsSavedParametersComparisonAndModelScope() {
        val experiment = Experiment(
            "experiment", PollutionType.NOISE, "噪声治理实验", "自由声场点声源 v1",
            65.0, 55.0, -10.0, "dB", "屏障插入损失对照", "教学用理想自由声场。", stamp,
            listOf(
                ExperimentParameter(experimentId = "experiment", paramKey = "L0", paramLabel = "参考声级", paramValue = 85.0, unit = "dB"),
                ExperimentParameter(experimentId = "experiment", paramKey = "r0", paramLabel = "参考距离", paramValue = 1.0, unit = "m"),
                ExperimentParameter(experimentId = "experiment", paramKey = "r", paramLabel = "接收距离", paramValue = 10.0, unit = "m"),
                ExperimentParameter(experimentId = "experiment", paramKey = "barrier", paramLabel = "屏障开启", paramValue = 1.0, unit = ""),
                ExperimentParameter(experimentId = "experiment", paramKey = "IL", paramLabel = "屏障插入损失", paramValue = 10.0, unit = "dB")
            )
        )
        val bytes = ByteArrayOutputStream().use { output ->
            AnalysisPdf.writeExperiment(context, output, experiment, stamp + 60_000)
            output.toByteArray()
        }
        PDDocument.load(bytes).use { pdf ->
            assertThat(pdf.numberOfPages).isEqualTo(1)
            val text = PDFTextStripper().getText(pdf)
            listOf("物理性污染实验报告", "教学模拟", "65", "55", "模型预测声级降低 10.0 dB",
                "接收距离", "治理前（实线）", "治理后（虚线）", "50 m", "现场达标评价需依据实测数据"
            ).forEach { assertThat(text).contains(it) }
            assertThat(text).doesNotContain("记录概况")
        }
        saveSample("experiment-preview.pdf", bytes)
    }

    private fun createPdf(note: String): ByteArray {
        val sequence = listOf(47.1, 48.6, 48.4, 50.0, 54.2, 51.3, 51.0, 52.7, 49.6, 50.3, 48.7)
        val session = MonitoringSession(
            id = "sample-session", pollutionType = PollutionType.NOISE, source = DataSource.MANUAL, pointId = "sample-point",
            startTime = stamp, endTime = stamp + 60_000, durationSec = 60,
            unit = "dB(A)", minValue = sequence.min(), maxValue = sequence.max(), avgValue = sequence.average(),
            leqValue = 50.5, calibrated = true, title = "实验楼东侧早间噪声"
        )
        val rows = sequence.mapIndexed { index, value ->
            Measurement(
                id = "sample-$index", type = PollutionType.NOISE, value = value, unit = "dB(A)",
                timestamp = stamp + index * 6_000, source = DataSource.MANUAL, calibrated = true,
                locationId = "sample-point", sessionId = session.id, metricSubType = "LAeq", isSessionSummary = false
            )
        }
        val source = requireNotNull(ReferenceLibrary.fromAssets(context)["noise-quality"])
        val data = AnalysisPdfData(
            MonitoringRecord(session, rows), "校园实验楼",
            EvaluationResult(EvaluationStatus.UNABLE_TO_EVALUATE, reason = "缺少有效的声环境功能区"),
            AnalysisNote(note, listOf(source.id)), listOf(source), stamp + 180_000
        )
        return ByteArrayOutputStream().use { output ->
            AnalysisPdf.write(context, output, data)
            output.toByteArray()
        }
    }

    private fun saveSample(name: String, bytes: ByteArray) {
        System.getenv("ECOSENSE_PDF_SAMPLE_DIR")?.let { File(it, name).writeBytes(bytes) }
    }
}
