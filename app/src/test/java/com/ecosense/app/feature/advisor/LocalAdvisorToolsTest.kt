package com.ecosense.app.feature.advisor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalAdvisorToolsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val references = ReferenceLibrary.fromAssets(context)
    private val tools = tools { _, _ -> error("The selected question should not load the model") }

    @Test
    fun gatewayEmitsAnOfflineResultAndReusesTheChangedSecondDuration() = runBlocking {
        val gateway = LocalAiGateway(PocketEngine(context), references)
        val first = gateway.chat("", request("60 和 70 dB(A) 各持续 10 秒")).toList()
        val state = first.filterIsInstance<AiEvent.Continuation>().single().state
        assertThat(first.filterIsInstance<AiEvent.Delta>().single().text).contains("67.4036 dB(A)")
        assertThat(first.filterIsInstance<AiEvent.Sources>().single().ids).containsExactly("calc-noise-leq")
        assertThat(first.last()).isEqualTo(AiEvent.Done)

        val second = gateway.chat("", request("第二段改成 20 秒", state)).toList()
        assertThat(second.filterIsInstance<AiEvent.Delta>().single().text).contains("68.451 dB(A)")
        val newConversation = requireNotNull(tools.answer(request("第二段改成 20 秒")))
        assertThat(newConversation.text).contains("原题")
    }

    @Test
    fun clarificationRetainsKnownInputsAndAsksForOneMissingField() = runBlocking {
        val missing = requireNotNull(tools.answer(request("100 cd，垂直入射，点光源照度是多少？")))
        assertThat(missing.text).contains("接收距离")
        assertThat(missing.text).doesNotContain("入射角")
        val badUnit = requireNotNull(tools.answer(request("2 秒", missing.continuation)))
        assertThat(badUnit.text).contains("接收距离")
        val solved = requireNotNull(tools.answer(request("200 厘米", badUnit.continuation)))
        assertThat(solved.text).contains("25 lx")
        val revised = requireNotNull(tools.answer(request("距离改为 4 m", solved.continuation)))
        assertThat(revised.text).contains("6.25 lx")

        val weighting = requireNotNull(tools.answer(request("60 dB 和 70 dB(A) 各持续10秒，求 Leq")))
        assertThat(weighting.text).contains("相同计权")
        assertThat(weighting.text).doesNotContain("≈")
        val partial = requireNotNull(tools.answer(request("60 dB(A) 持续 10 秒，随后是 70 dB(A)，求 Leq")))
        assertThat(partial.text).contains("第 2 段持续时间")
        val finished = requireNotNull(tools.answer(request("20 秒", partial.continuation)))
        assertThat(finished.text).contains("68.451 dB(A)")
    }

    @Test
    fun convertsOnlyCompatibleQuantitiesAndNormalizesFormulaInputs() = runBlocking {
        val cases = mapOf(
            "２００厘米等于多少米？" to "2 m",
            "2 min 换算为 s" to "120 s",
            "0.25 klx 等于多少 lx" to "250 lx",
            "1 g 转换为 m/s²" to "9.80665 m/s²",
            "20 ℃ 换算为 K" to "293.15 K",
            "60 dB 换算为 dB(A)" to "缺少可直接转换",
            "60 dB(A) 和 70 dB(A) 各持续 0.5 min，求 Leq" to "67.4036 dB(A)",
            "单轴的三次读数 3、4、5 m/s²，把平方的平均数再开方是多少？" to "4.0825 m/s²"
        )
        for ((question, expected) in cases) {
            assertThat(requireNotNull(tools.answer(request(question))).text).contains(expected)
        }
    }

    @Test
    fun modelCanChooseOneWhitelistedFormulaAndCannotSupplyValues() = runBlocking {
        var calls = 0
        val withSelection = tools { _, allowed ->
            calls++
            assertThat(allowed).containsExactly(AdvisorFormula.NOISE_SUM, AdvisorFormula.NOISE_LEQ)
            AdvisorFormula.NOISE_SUM
        }
        val query = request("两台设备各 60 dB，一起工作是多少？")
        assertThat(requireNotNull(withSelection.answer(query)).text).contains("63.0103 dB")
        assertThat(calls).isEqualTo(1)
        val outOfScope = tools { _, _ -> AdvisorFormula.THERMAL }
        assertThat(requireNotNull(outOfScope.answer(query)).text).contains("请说明想算哪一项")
    }

    @Test
    fun looksUpAllFiveFactorsAndRetainsTheFrequencyQueryContext() = runBlocking {
        val cases = mapOf(
            "GB 3096 2 类夜间限值是多少" to "夜间限值是 50 dB(A)",
            "GB 10070 居民文教区昼间限值" to "昼间限值是 70 dB",
            "GB/T 35626 E2 熄灯时段限值" to "窗外垂直面",
            "GB/T 18883 室内夏季温度范围" to "22–28 ℃",
            "GBZ 2.2 WBGT Ⅱ级 接触时间率 75% 限值" to "WBGT",
            "GB 8702 50 Hz 的磁感应强度限值" to "100 μT"
        )
        for ((question, expected) in cases) {
            val answer = requireNotNull(tools.answer(request(question)))
            assertThat(answer.text).contains(expected)
            assertThat(references[answer.sourceIds.single()]).isNotNull()
        }

        val missingFrequency = requireNotNull(tools.answer(request("GB 8702 磁感应强度限值是多少？")))
        assertThat(missingFrequency.text).contains("补充电磁场频率")
        val complete = requireNotNull(tools.answer(request("50 Hz", missingFrequency.continuation)))
        assertThat(complete.text).contains("100 μT")
        val unsupported = requireNotNull(tools.answer(request("GB 3096-1993 的 2 类昼间限值")))
        assertThat(unsupported.text).contains("没有这份标准或所问版本")
    }

    @Test
    fun comparesAttachedRecordsUsingTheirActualSummariesAndConditions() = runBlocking {
        val first = record("R1", leq = 60.3)
        val second = record("R2", leq = 64.2, calibrated = false, period = "NIGHTTIME")
        val answer = requireNotNull(tools.answer(request("分析 R1 和 R2 的差异", records = listOf(first, second))))
        assertThat(answer.text).contains(analysisRecordFacts(first, "R1"))
        assertThat(answer.text).contains("R2 − R1 Leq：+3.9 dB")
        assertThat(answer.text).contains("时段、校准状态")
        assertThat(answer.sourceIds).containsExactly("noise-quality")
        val maximum = requireNotNull(tools.answer(request("第一条和第二条的最大值相差多少",
            records = listOf(first, second.copy(maximum = 72.5)))))
        assertThat(maximum.text).contains("R2 − R1 最大值：+2.5 dB")

        val reason = requireNotNull(tools.answer(request("R1 为什么无法评价", records = listOf(first))))
        assertThat(reason.text).contains(first.evaluation.reason)
        val advice = requireNotNull(tools.answer(request("给出补测建议", records = listOf(first)).copy(localReportAdvice = true)))
        assertThat(advice.text).contains("设置测点的实际声环境功能区")
        assertThat(advice.sourceIds).contains("noise-sampling")
        val missing = requireNotNull(tools.answer(request("比较教室最近两次监测记录")))
        assertThat(missing.text).contains("请先从加号")
        val inaccessible = requireNotNull(tools.answer(request("对比 R1 和 R3", records = listOf(first, second))))
        assertThat(inaccessible.text).contains("核对引用的 R 编号")
    }

    @Test
    fun separatesExperimentPredictionsAndShowsWhichParameterChanged() = runBlocking {
        val first = AiExperimentSummary("E1", PollutionType.NOISE, 60.0, 50.0, 10.0, "dB(A)",
            "同一接收点", true, "noise:false", mapOf("插入损失" to "10 dB"))
        val second = first.copy(ref = "E2", after = 45.0, reduction = 15.0,
            parameters = mapOf("插入损失" to "15 dB"))
        val reply = requireNotNull(tools.answer(request("对比 E1 和 E2").copy(experiments = listOf(first, second))))
        assertThat(reply.text).contains("基线实测 60 dB(A)，模型预测 50 dB(A)")
        assertThat(reply.text).contains("插入损失 10 dB → 15 dB")
        assertThat(reply.text).contains("在相同条件下对照")
        assertThat(reply.interpretedExperimentRefs).containsExactly("E1", "E2")
        val gateway = LocalAiGateway(PocketEngine(context), references)
        val askedForOne = gateway.chat("", request("解读 E2").copy(experiments = listOf(first, second))).toList()
        assertThat(askedForOne.filterIsInstance<AiEvent.ExperimentInterpretation>().single().refs).containsExactly("E2")
        val invalid = second.copy(modelId = "another-model")
        val incompatible = requireNotNull(tools.answer(request("对比 E1 和 E2").copy(experiments = listOf(first, invalid))))
        assertThat(incompatible.text).contains("无法直接比较降幅")
    }

    @Test
    fun continuationSurvivesArchiveRoundTripAndStaysOutOfTheNetworkRequest() = runBlocking {
        val reply = requireNotNull(tools.answer(request("100 cd，垂直入射，求点光源照度")))
        val original = AdvisorConversation("saved", localContinuation = reply.continuation)
        val restored = aiJson.decodeFromString<AdvisorConversation>(aiJson.encodeToString(original))
        assertThat(restored).isEqualTo(original)
        assertThat(aiJson.decodeFromString<AdvisorConversation>("""{"id":"old"}""").localContinuation).isNull()
        val next = requireNotNull(tools.answer(request("2 m", restored.localContinuation)))
        assertThat(next.text).contains("25 lx")
        val wire = aiJson.encodeToString(request("2 m", restored.localContinuation).copy(localReportAdvice = true))
        assertThat(wire).doesNotContain("localContinuation")
        assertThat(wire).doesNotContain("localReportAdvice")
        assertThat(wire).doesNotContain("intensity")
    }

    private fun tools(select: suspend (String, List<AdvisorFormula>) -> AdvisorFormula?) =
        LocalAdvisorTools(references, StandardsEvaluator(), { references.standardRules }, select)

    private fun request(
        question: String,
        continuation: AdvisorContinuation? = null,
        records: List<AiRecordSummary> = emptyList()
    ) = AiChatRequest("local-test", question, emptyList(), records, localContinuation = continuation)

    private fun record(ref: String, leq: Double, calibrated: Boolean = true, period: String = "DAYTIME") =
        AiRecordSummary(ref, "NOISE", "LAeq", "dB(A)", "SENSOR", 10, period, calibrated, 10,
            40.0, 70.0, 55.4, leq, AiTrendSummary("relative_time", 3.4),
            AiEvaluation("UNABLE_TO_EVALUATE", "GB 3096—2008", "缺少有效的声环境功能区"))
}
