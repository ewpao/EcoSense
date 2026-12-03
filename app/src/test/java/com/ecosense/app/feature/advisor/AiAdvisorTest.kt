package com.ecosense.app.feature.advisor

import androidx.lifecycle.viewModelScope
import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import java.io.StringReader
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Test

internal val fakeInvite = "eco_" + "K".repeat(43)
private val fakeAccess = AiAccess("qwen-plus", 19, 20, "2030-01-01T08:00:00+00:00")

internal class MemoryAiCredentials(private var token: String? = null) : AiCredentialStore {
    override suspend fun read(): String? = token
    override suspend fun save(token: String) { this.token = token }
    override suspend fun clear() { token = null }
}

internal class RecordingAiGateway(override val onDevice: Boolean = false) : AiGateway {
    override val configured = true
    override val host = "gateway.test"
    val requests = CopyOnWriteArrayList<AiChatRequest>()
    val statusChecks = AtomicInteger()
    private val access = if (onDevice) AiAccess(LOCAL_AI_MODEL) else fakeAccess
    var reply: () -> Flow<AiEvent> = { flowOf(AiEvent.Meta(access), AiEvent.Delta("已读取这轮内容。"), AiEvent.Done) }

    override suspend fun status(token: String): AiAccess {
        statusChecks.incrementAndGet()
        return access
    }

    override fun chat(token: String, request: AiChatRequest): Flow<AiEvent> {
        requests += request
        return reply()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AiAdvisorTest {
    @Test
    fun localQuestionAndModelCheckWorkWithoutCredentials() = runTest {
        withAdvisor(onDevice = true) { vm, gateway ->
            vm.testConnection()
            advanceUntilIdle()
            assertThat(vm.state.value.access?.model).isEqualTo(LOCAL_AI_MODEL)
            assertThat(vm.state.value.hasCredential).isFalse()
            vm.editDraft("噪声怎么采样？")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests.single().question).isEqualTo("噪声怎么采样？")
            assertThat(vm.state.value.turns.single().reply).isEqualTo("已读取这轮内容。")
        }
    }

    @Test
    fun identityAndPurposeUseActualApplicationFeatures() = runTest {
        for (onDevice in listOf(true, false)) {
            withAdvisor(onDevice = onDevice) { vm, gateway ->
                for (question in listOf("你是谁", "请问 EcoSense 是做什么的？", "你是谁？这款应用有什么用？")) {
                    vm.editDraft(question)
                    vm.prepareSend()
                    advanceUntilIdle()

                    val reply = vm.state.value.turns.last().reply
                    assertThat(reply).contains("EcoSense 的问询助手")
                    assertThat(reply).contains("物理性污染控制")
                    for (factor in PollutionType.entries) assertThat(reply).contains(factor.labelZh)
                    assertThat(reply).contains("导出报告")
                    assertThat(reply).doesNotContain("空气质量")
                    assertThat(reply).doesNotContain("水质")
                }
                assertThat(gateway.requests).isEmpty()

                vm.editDraft("你是谁？噪声治理后怎样复测？")
                vm.prepareSend()
                advanceUntilIdle()
                assertThat(gateway.requests.single().question).isEqualTo("你是谁？噪声治理后怎样复测？")
            }
        }
    }

    @Test
    fun localRecordAnalysisStartsWithTheSelectedSummariesAndNoPreview() = runTest {
        withAdvisor(onDevice = true) { vm, gateway ->
            vm.selectRecords(listOf("stored-a", "stored-b"))
            vm.editDraft("分析")
            vm.prepareSend()
            advanceUntilIdle()

            assertThat(vm.state.value.preview).isNull()
            assertThat(gateway.requests.single().records.map(AiRecordSummary::ref)).containsExactly("R1", "R2").inOrder()
            val turn = vm.state.value.turns.single()
            assertThat(turn.question).isEqualTo("分析")
            assertThat(turn.attachment.map(AiAttachment::localTitle))
                .containsExactly("内部记录 stored-a", "内部记录 stored-b").inOrder()
            assertThat(turn.reply).isNotEmpty()
        }
    }

    @Test
    fun analysisReportStartsWithMeasuredRangeAndSeparateMeanAndLeq() = runTest {
        val summary = sampleSummary("R1").copy(
            source = "SENSOR", calibrated = true, durationSec = 10, sampleCount = 10,
            minimum = -38.7, maximum = 22.2, mean = 17.433012788133194, leq = 20.4,
            trend = AiTrendSummary("relative_time", 13.072396812045364)
        )
        withAdvisor(onDevice = true, recordSource = AiRecordSource {
            listOf(AiAttachment(summary, "图书馆夜间", null))
        }) { vm, gateway ->
            gateway.reply = { flowOf(AiEvent.Delta("下次补记仪器校准与测点高度。"), AiEvent.Done) }
            vm.generateAnalysisNote("saved-noise")
            advanceUntilIdle()

            val note = requireNotNull(vm.reportStates.value["saved-noise"]?.note)
            assertThat(note.includesLocalFacts).isTrue()
            val report = note.text
            val observations = report.substringBefore("\n\n")
            assertThat(observations).contains("-38.7")
            assertThat(observations).contains("22.2")
            assertThat(observations).contains("17.4")
            assertThat(observations).contains("20.4")
            assertThat(observations).contains("+13.1")
            assertThat(observations).doesNotContain("稳定")
            assertThat(report).doesNotContain("17.4330")
            assertThat(report).contains("缺少声环境功能区")
            assertThat(report).contains("下次补记仪器校准与测点高度。")
            val modelContext = gateway.requests.single().records.single()
            assertThat(modelContext.mean).isNull()
            assertThat(modelContext.leq).isNull()
        }
    }

    @Test
    fun explicitConfirmationScopeIsolationAndHistoryBound() = runTest {
        withAdvisor { vm, gateway ->
            repeat(6) { index ->
                vm.editDraft("普通问题$index")
                vm.prepareSend()
                advanceUntilIdle()
            }
            assertThat(gateway.requests.last().history).hasSize(8)
            assertThat(gateway.requests.last().history.first().text).isEqualTo("普通问题1")
            assertThat(gateway.requests.last().records).isEmpty()

            vm.selectRecords(listOf("stored-a"))
            vm.editDraft("为什么暂无法评价")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests).hasSize(6)
            val preview = requireNotNull(vm.state.value.preview)
            assertThat(preview.request.history).isEmpty()
            assertThat(preview.attachment.single().localTitle).isEqualTo("内部记录 stored-a")
            assertThat(aiJson.encodeToString(preview.request)).doesNotContain("内部记录")
            vm.confirmSend()
            advanceUntilIdle()
            assertThat(gateway.requests.last()).isEqualTo(preview.request)
            vm.selectRecords(emptyList())
            vm.editDraft("新的普通问询")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests.last().history).isEmpty()
            assertThat(gateway.requests.last().records).isEmpty()
        }
    }

    @Test
    fun cancellationAndFailureRestoreDraftAndDiscardPartialHistory() = runTest {
        withAdvisor { vm, gateway ->
            var closed = false
            gateway.reply = { flow {
                try {
                    emit(AiEvent.Meta(fakeAccess))
                    emit(AiEvent.Delta("部分回答"))
                    awaitCancellation()
                } finally {
                    closed = true
                }
            } }
            vm.editDraft("如何测噪声")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.active?.reply).isEqualTo("部分回答")
            vm.stop()
            advanceUntilIdle()
            assertThat(closed).isTrue()
            assertThat(vm.state.value.draft).isEqualTo("如何测噪声")
            assertThat(vm.state.value.turns).isEmpty()
            gateway.reply = { flow { throw AiFailure("expired_credential") } }
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.message).contains("已过期")
            assertThat(vm.state.value.draft).isEqualTo("如何测噪声")
            assertThat(gateway.requests.last().history).isEmpty()
        }
    }

    @Test
    fun localToolInputsCommitOnlyAfterDoneAndResetWithAttachmentScope() = runTest {
        withAdvisor(onDevice = true) { vm, gateway ->
            val prior = AdvisorCalculationState(AdvisorFormula.LIGHT, mapOf(
                "intensity" to AdvisorQuantity(100.0, AdvisorUnit.CANDELA)
            ), waitingFor = "distance")
            val uncommitted = prior.copy(waitingFor = "angle")
            gateway.reply = { flowOf(AiEvent.Delta("请补充距离"), AiEvent.Continuation(prior), AiEvent.Done) }
            vm.editDraft("已知光强 100 cd，求照度")
            vm.prepareSend()
            advanceUntilIdle()

            gateway.reply = { flow {
                emit(AiEvent.Delta("准备下一步"))
                emit(AiEvent.Continuation(uncommitted))
                awaitCancellation()
            } }
            vm.editDraft("2 m")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests.last().localContinuation).isEqualTo(prior)
            vm.stop()
            advanceUntilIdle()

            gateway.reply = { flowOf(AiEvent.Delta("请补充距离"), AiEvent.Continuation(prior), AiEvent.Done) }
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests.last().localContinuation).isEqualTo(prior)
            vm.selectRecords(listOf("record"))
            vm.editDraft("分析 R1")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(gateway.requests.last().localContinuation).isNull()
        }
    }

    @Test
    fun incompatibleAndDeletedRecordsNeverStartGeneration() = runTest {
        withAdvisor { vm, gateway ->
            vm.selectRecords(listOf("stored-a", "different-unit"))
            vm.editDraft("比较这两条")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.message).contains("相同的因子、指标和单位")
            vm.selectRecords(listOf("deleted"))
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.message).contains("重新选择")
            assertThat(gateway.requests).isEmpty()
        }
    }

    @Test
    fun appSseClientSendsOnlyInviteAndBoundedWireData() = runBlocking {
        val observed = AtomicReference<String>()
        val base = "https://gateway.test/ecosense-ai"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            check(req.url.encodedPath == "/ecosense-ai/v1/ai/chat")
            check(req.header("Authorization") == "Bearer $fakeInvite")
            val value = Buffer().also { requireNotNull(req.body).writeTo(it) }.readUtf8()
            observed.set(value)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(wireFrames().toResponseBody("text/event-stream".toMediaType()))
                .header("Content-Type", "text/event-stream").build()
        }.build()
        val summary = sampleSummary("R1")
        val req = AiChatRequest("test-1", "这条记录如何评价", emptyList(), listOf(summary))
        val events = HttpsAiGateway(base, client).chat(fakeInvite, req).toList()
        assertThat(events).containsExactly(AiEvent.Meta(fakeAccess), AiEvent.Delta("可追溯的答复"), AiEvent.Done).inOrder()
        assertThat(aiJson.decodeFromString<AiChatRequest>(observed.get())).isEqualTo(req)
        assertThat(HttpsAiGateway("http://gateway.test", client).configured).isFalse()
    }

    @Test
    fun streamRequiresMatchingRequestMetadataAndFinishedFrame() {
        val mismatch = runCatching { readAiEvents(StringReader(wireFrames()).buffered(), "other") { true } }
        assertThat((mismatch.exceptionOrNull() as? AiFailure)?.code).isEqualTo("upstream_protocol")
        val partial = StringReader(wireFrames().substringBefore("event: done")).buffered()
        val truncated = runCatching { readAiEvents(partial, "test-1") { true } }
        assertThat((truncated.exceptionOrNull() as? AiFailure)?.code).isEqualTo("incomplete_reply")
    }

    @Test
    fun storedRecordOnlyContributesStatisticsWithNoNamesIdsOrTime() {
        val privateTimestamp = 1_797_001_234_567L
        val session = MonitoringSession(
            id = "private_session_id", pollutionType = PollutionType.NOISE, source = DataSource.MANUAL,
            pointId = "private_place_id", startTime = privateTimestamp, endTime = privateTimestamp + 45_000,
            durationSec = 45, unit = "dB(A)", minValue = 50.0, maxValue = 54.0, avgValue = 52.0,
            leqValue = 52.3, evaluationStatus = EvaluationStatus.UNABLE_TO_EVALUATE,
            title = "秘密实验场地", notes = "Excel 导入 · 按行序 · 分组原始元数据"
        )
        val measurement = Measurement(
            id = "private_summary", type = PollutionType.NOISE, value = 52.0, unit = "dB(A)",
            timestamp = privateTimestamp, source = DataSource.MANUAL, calibrated = false,
            locationId = session.pointId, sessionId = session.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME
        )
        val local = MonitoringRecord(session, listOf(
            measurement, measurement.copy(id = "private_row_a", value = 50.0, isSessionSummary = false),
            measurement.copy(id = "private_row_b", value = 54.0, isSessionSummary = false)
        ))
        val output = summarizeForAi(local, "R1", EvaluationResult(EvaluationStatus.UNABLE_TO_EVALUATE, reason = "缺少声环境功能区"))
        val encoded = aiJson.encodeToString(output)
        assertThat(output.mean).isEqualTo(52.0)
        assertThat(output.trend).isEqualTo(AiTrendSummary("sample_order", 4.0))
        assertThat(output.evaluation.status).isEqualTo("UNABLE_TO_EVALUATE")
        assertThat(output.source).isEqualTo("EXCEL")
        assertThat(output.durationSec).isNull()
        listOf("private_", "秘密实验场地", "分组原始元数据", privateTimestamp.toString(), "measurements").forEach {
            assertThat(encoded).doesNotContain(it)
        }
    }

    @Test
    fun localExperimentsStaySeparateFromMonitoringHistoryAndRemotePayload() = runTest {
        val summary = AiExperimentSummary("E1", PollutionType.NOISE, 65.0, 55.0, 10.0, "dB", "接收距离 10 m")
        withAdvisor(onDevice = true, experimentSource = AiExperimentSource {
            assertThat(it).containsExactly("experiment-local")
            listOf(AiExperimentAttachment(summary, "本机实验名称"))
        }) { vm, gateway ->
            vm.selectRecords(listOf("record-local"))
            vm.editDraft("为什么无法评价？")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.preview).isNull()
            val recordConversation = vm.state.value.activeConversation
            vm.selectExperiments(listOf("experiment-local"))
            assertThat(vm.state.value.activeConversation).isNotEqualTo(recordConversation)
            vm.editDraft("解释 E1")
            vm.prepareSend()
            advanceUntilIdle()
            assertThat(vm.state.value.preview).isNull()
            assertThat(vm.state.value.turns.single().experimentAttachment.single().localTitle).isEqualTo("本机实验名称")
            assertThat(gateway.requests).hasSize(2)
            val request = gateway.requests.last()
            assertThat(request.experiments).containsExactly(summary)
            assertThat(request.records).isEmpty()
            assertThat(request.history).isEmpty()
            assertThat(aiJson.encodeToString(request)).doesNotContain("experiments")
            vm.openConversation(recordConversation)
            assertThat(vm.state.value.selectedIds).containsExactly("record-local")
            assertThat(vm.state.value.selectedExperimentIds).isEmpty()
        }
    }

    private suspend fun TestScope.withAdvisor(
        onDevice: Boolean = false,
        recordSource: AiRecordSource? = null,
        experimentSource: AiExperimentSource = AiExperimentSource { emptyList() },
        test: suspend TestScope.(AiAdvisorViewModel, RecordingAiGateway) -> Unit
    ) {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val gateway = RecordingAiGateway(onDevice)
        val credentials = if (onDevice) null else MemoryAiCredentials(fakeInvite)
        val vm = AiAdvisorViewModel(gateway, credentials, recordSource ?: AiRecordSource { ids ->
            if ("deleted" in ids) throw AiFailure("records_missing")
            ids.mapIndexed { index, id ->
                val summary = sampleSummary("R${index + 1}").copy(unit = if (id == "different-unit") "dB" else "dB(A)")
                AiAttachment(summary, "内部记录 $id", "本机地点")
            }
        }, dispatcher, experimentSource = experimentSource)
        try {
            advanceUntilIdle()
            test(vm, gateway)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private fun sampleSummary(alias: String) = AiRecordSummary(
        ref = alias, factor = "NOISE", metric = "LAeq", unit = "dB(A)", source = "MANUAL",
        calibrated = false, sampleCount = 1, mean = 43.2,
        evaluation = AiEvaluation("UNABLE_TO_EVALUATE", reason = "缺少声环境功能区")
    )

    private fun wireFrames(): String = """
        event: meta
        data: {"requestId":"test-1","model":"qwen-plus","remaining":19,"dailyLimit":20,"expiresAt":"2030-01-01T08:00:00+00:00"}

        event: delta
        data: {"text":"可追溯的答复"}

        event: done
        data: {}

    """.trimIndent().trimEnd() + "\n\n"
}
