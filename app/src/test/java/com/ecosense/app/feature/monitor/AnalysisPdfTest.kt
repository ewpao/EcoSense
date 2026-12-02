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

    @Test
    fun measuredExperimentPdfDistinguishesPredictionFromRetest() {
        fun reading(id: String, time: Long, value: Double): NoiseRecordContext {
            val session = MonitoringSession(id, PollutionType.NOISE, DataSource.MANUAL, null,
                time, time, 1, unit = "dB(A)", minValue = value, maxValue = value, avgValue = value, title = id)
            return requireNotNull(MonitoringRecord(session, listOf(Measurement(
                "reading-$id", PollutionType.NOISE, value, "dB(A)", time, DataSource.MANUAL, true,
                null, sessionId = id, metricSubType = "LAeq"
            ))).noiseContext())
        }
        val before = reading("施工前", stamp, 66.0)
        val after = reading("施工后", stamp + 20_000, 60.0)
        val plan = Experiment("measured", PollutionType.NOISE, "屏障治理方案", MEASURED_NOISE_MODEL,
            66.0, 58.0, -8.0, "dB(A)", "实测基线与治理方案预测", SAME_RECEIVER_NOTE, stamp + 10_000,
            baselineRecordId = before.session.id, retestRecordId = after.session.id)
        val bytes = ByteArrayOutputStream().use { output ->
            AnalysisPdf.writeExperiment(context, output, plan, stamp + 30_000,
                verification = requireNotNull(plan.noiseVerification(before, after)))
            output.toByteArray()
        }
        PDDocument.load(bytes).use { pdf ->
            val text = PDFTextStripper().getText(pdf)
            listOf("实测基线与模型预测", "预测复测", "复测验证", "施工前", "施工后", "实测降幅", "实测值减预测值")
                .forEach { assertThat(text).contains(it) }
            assertThat(text).doesNotContain("尚无可用")
        }
        saveSample("noise-governance-preview.pdf", bytes)
    }

    @Test
    fun phaseThreePdfRetainsModelUnitsAndPlots() {
        for (lab in TeachingSimulation.entries) {
            val values = requireNotNull(lab.parse(lab.defaults()))
            val plan = requireNotNull(lab.createExperiment(lab.name, null, stamp, values))
            val result = requireNotNull(lab.restore(plan))
            val bytes = ByteArrayOutputStream().use { output ->
                AnalysisPdf.writeExperiment(context, output, plan, stamp + 30_000, location = "教学测点")
                output.toByteArray()
            }
            PDDocument.load(bytes).use { pdf ->
                val text = PDFTextStripper().getText(pdf)
                listOf("教学模拟", "教学测点", lab.modelName, lab.metric, lab.unit, lab.afterLabel,
                    simulationNumber(plan.afterValue), "${result.curve.xLabel}与${result.curve.yLabel}")
                    .forEach { assertThat(text).contains(it) }
                assertThat(text).doesNotContain("距离与声级")
            }
            saveSample("phase3-${lab.name.lowercase()}.pdf", bytes)
        }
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
