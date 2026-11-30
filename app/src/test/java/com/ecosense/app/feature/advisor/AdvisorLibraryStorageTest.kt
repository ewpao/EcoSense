package com.ecosense.app.feature.advisor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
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
        assertThat(library.articles.map { it.id }.distinct()).hasSize(11)
        assertThat(library.match("GB 3096 的 1 类区昼夜限值？").first().id).isEqualTo("noise-quality")
        assertThat(library.match("照明测量 GB/T 5700").first().id).isEqualTo("light-measurement")
        assertThat(library.match("你好")).isEmpty()
        val (source, answer) = requireNotNull(library.noiseLimitAnswer("GB 3096 一类区的昼夜限值是多少？"))
        assertThat(source.id).isEqualTo("noise-quality")
        assertThat(answer).contains("昼间限值是 55 dB(A)")
        assertThat(answer).contains("夜间限值是 45 dB(A)")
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
