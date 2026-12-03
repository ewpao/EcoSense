package com.ecosense.app.feature.advisor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdvisorLibraryStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun localLibraryLoadsFiveFactorsAndRanksExplicitStandard() {
        val library = ReferenceLibrary.fromAssets(context)
        assertThat(library.articles.map { it.factor }.toSet()).containsExactlyElementsIn(PollutionType.entries)
        assertThat(library.articles.map { it.id }.distinct()).hasSize(24)
        assertThat(library.match("GB 3096 的 1 类区昼夜限值？").first().id).isEqualTo("noise-quality")
        assertThat(library.match("照明测量 GB/T 5700").first().id).isEqualTo("light-measurement")
        assertThat(library.match("你好")).isEmpty()
        val answer = requireNotNull(AdvisorQuestion("GB 3096 一类区的昼夜限值是多少？")
            .standardReply(null, library.standardRules, StandardsEvaluator()))
        assertThat(answer.sourceIds).containsExactly("noise-quality")
        assertThat(answer.text).contains("昼间限值是 55 dB(A)")
        assertThat(answer.text).contains("夜间限值是 45 dB(A)")
    }

    @Test
    fun governanceSearchStaysWithinTheFactorAndFindsTheExplicitAiSource() {
        val library = ReferenceLibrary.fromAssets(context)
        for (factor in PollutionType.entries) {
            val entry = library.governance(factor).single()
            assertThat(entry.governanceSections().map { it.first }).containsExactly(
                "污染源控制", "传播途径控制", "接收端防护", "适用条件", "效果评价方法").inOrder()
            assertThat(library.governanceForQuestion(governanceQuestion(entry.id, entry.title))?.id).isEqualTo(entry.id)
            assertThat(library[entry.id]?.summary).contains("效果评价方法")
        }
        assertThat(library.governance(PollutionType.NOISE, "施工 校园")).hasSize(1)
        assertThat(library.governance(PollutionType.LIGHT, "施工 校园")).isEmpty()
        assertThat(library.governance(PollutionType.NOISE, "海上风浪")).isEmpty()
        assertThat(library.governanceForQuestion("如何测量照度？")).isNull()
    }

    @Test
    fun experimentProtocolsCoverFiveFactorsAndAnswerOffline() = runBlocking {
        val library = ReferenceLibrary.fromAssets(context)
        val protocols = library.articles.filter { it.id.startsWith("lab-") }
        assertThat(protocols.map { it.factor }).containsExactlyElementsIn(PollutionType.entries)
        val gateway = LocalAiGateway(PocketEngine(context), library)
        for (article in protocols) {
            val events = gateway.chat("", AiChatRequest("test", "${article.code} 实验方案", emptyList(), emptyList())).toList()
            assertThat(events.filterIsInstance<AiEvent.Sources>().single().ids).containsExactly(article.id)
            val answer = events.filterIsInstance<AiEvent.Delta>().single().text
            listOf("器材与布点", "步骤", "处理", "边界").forEach { assertThat(answer).contains(it) }
            assertThat(library.experimentProtocolAnswer("${article.factor.labelZh}实验方案")?.first).isEqualTo(article)
        }
    }

    @Test
    fun workedCalculationsCoverAllFiveFactorsWithoutModelLoading() = runBlocking {
        val gateway = LocalAiGateway(PocketEngine(context), ReferenceLibrary.fromAssets(context))
        val cases = listOf(
            Triple("点声源 85 dB 在 1 m，接收距离 10 m，插入损失 10 dB，计算治理后声级", "calc-noise-distance", "55 dB"),
            Triple("60 dB(A) 与 70 dB(A) 各持续 10 秒，计算 Leq", "calc-noise-leq", "67.4036 dB(A)"),
            Triple("两个独立 60 dB 声源，总声级是多少", "calc-noise-sum", "63.0103 dB"),
            Triple("光强 100 cd，距离 2 m，垂直入射，求照度", "calc-light", "25 lx"),
            Triple("求三轴合成加速度 ax=3 m/s²，ay=4 m/s²，az=0 m/s²", "calc-vibration-axes", "5 m/s²"),
            Triple("m=10 kg，k=1000 N/m，c=0 N·s/m，f=0 Hz，求隔振传递率", "calc-vibration-isolation", "T ≈ 1"),
            Triple("λ=0.04 W/(m·K)，A=10 m²，ΔT=20 K，厚度 10 cm，求稳态导热", "calc-thermal", "80 W"),
            Triple("100 W，0 dBi，10 m，屏蔽效能 10 dB，求远场功率密度", "calc-emf", "0.007958 W/m²")
        )
        for ((question, guide, expected) in cases) {
            val events = gateway.chat("", AiChatRequest("test", question, emptyList(), emptyList())).toList()
            assertThat(events.filterIsInstance<AiEvent.Sources>().single().ids).containsExactly(guide)
            assertThat(events.filterIsInstance<AiEvent.Delta>().single().text).contains(expected)
            assertThat(events.last()).isEqualTo(AiEvent.Done)
        }
    }

    @Test
    fun missingInputsAndMixedWeightingReturnTheTemplate() {
        val library = ReferenceLibrary.fromAssets(context)
        assertThat(library.calculationAnswer("如何计算点光源照度？")?.second).startsWith("请补全")
        assertThat(library.calculationAnswer("60 dB 和 70 dB(A) 各持续10秒，求Leq")?.second).startsWith("请补全")
        assertThat(library.calculationAnswer("如何测量光照")).isNull()
    }

    @Test
    fun archivesAndReportNotesAreIndependentAndRoundTrip() {
        val saved = AdvisorArchive(
            "second", listOf(
                AdvisorConversation("first", "声级问询", turns = listOf(
                    AiTurn("怎么采样？", "先固定测点。", emptyList(), listOf("noise-sampling"))
                )),
                AdvisorConversation("second", "照度", recordIds = listOf("light-1"), draft = "如何测量？")
            )
        )
        val note = AnalysisNote("记录出现峰值。", listOf("noise-quality"))
        AdvisorStorage(context).saveArchive(saved)
        AdvisorStorage(context).saveNote("sample-1", note)
        val restored = AdvisorStorage(context)
        assertThat(restored.readArchive()).isEqualTo(saved)
        assertThat(restored.readNote("sample-1")).isEqualTo(note)
        assertThat(restored.readNote("sample-2")).isNull()
    }
}
