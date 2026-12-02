package com.ecosense.app.feature.advisor

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ByokAdvisorTest {
    @Test
    fun cloudRequiresUserOptInAndScopesHistoryAndRecordPreviews(): Unit = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val local = ChatProbe(onDevice = true)
        val api = ChatProbe(onDevice = false)
        val store = TestByokStore()
        val vm = AiAdvisorViewModel(local, null, AiRecordSource { ids ->
            ids.mapIndexed { index, _ ->
                AiAttachment(summary("R${index + 1}"), "私人记录名称", "私人测点名称")
            }
        }, dispatcher, byokStore = store, byokGatewayFactory = { api })
        try {
            advanceUntilIdle()
            assertTrue(vm.state.value.onDevice)
            val localId = vm.state.value.activeConversation
            vm.editDraft("端侧记录信息")
            vm.prepareSend()
            advanceUntilIdle()
            assertEquals(1, local.requests.size)
            assertTrue(api.requests.isEmpty())
            assertEquals(0, api.probes)

            vm.saveByok("https://models.example.com/v1", "qwen-plus", "unit-test-api-key")
            advanceUntilIdle()
            assertTrue(vm.state.value.byokActive)
            val cloudId = vm.state.value.activeConversation
            assertNotEquals(localId, cloudId)
            assertTrue(vm.state.value.turns.isEmpty())
            assertTrue(api.requests.isEmpty())
            assertEquals(0, api.probes)
            assertEquals("unit-test-api-key", store.profile?.key)
            vm.generateAnalysisNote("report-record")
            advanceUntilIdle()
            assertNotNull(vm.reportStates.value["report-record"]?.note)
            assertEquals(2, local.requests.size)
            assertTrue(api.requests.isEmpty())

            vm.openConversation(localId)
            assertFalse(vm.state.value.conversationMatchesConnection)
            assertEquals("端侧记录信息", vm.state.value.turns.single().question)
            vm.editDraft("尝试给错连接发送")
            vm.prepareSend()
            advanceUntilIdle()
            assertTrue(api.requests.isEmpty())
            vm.openConversation(cloudId)
            assertTrue(vm.state.value.conversationMatchesConnection)
            vm.testConnection()
            advanceUntilIdle()
            assertEquals(1, api.probes)

            vm.selectRecords(listOf("internal-record-id"))
            vm.editDraft("为什么无法评价？")
            vm.prepareSend()
            advanceUntilIdle()
            val preview = requireNotNull(vm.state.value.preview)
            assertEquals("models.example.com/v1", preview.byokSettings?.recipient)
            assertEquals("R1", preview.request.records.single().ref)
            assertTrue(preview.request.history.isEmpty())
            assertTrue(api.requests.isEmpty())
            val wire = encodeByokRequest(requireNotNull(preview.byokSettings), preview.request)
            assertFalse(wire.contains("私人"))
            assertFalse(wire.contains("internal-record-id"))
            assertFalse(wire.contains("unit-test-api-key"))
            vm.confirmSend()
            advanceUntilIdle()
            assertEquals(1, api.requests.size)
            assertEquals("回答", vm.state.value.turns.single().reply)
            vm.editDraft("怎么补测？")
            vm.prepareSend()
            advanceUntilIdle()
            assertEquals(2, vm.state.value.preview?.request?.history?.size)
            vm.setByokEnabled(false)
            advanceUntilIdle()
            assertTrue(vm.state.value.onDevice)
            assertNull(vm.state.value.preview)
            vm.confirmSend()
            advanceUntilIdle()
            assertEquals(1, api.requests.size)
            vm.setByokEnabled(true)
            advanceUntilIdle()
            vm.openConversation(cloudId)
            assertTrue(vm.state.value.conversationMatchesConnection)
            assertNotNull(vm.state.value.byokSettings)
            vm.clearByok()
            advanceUntilIdle()
            assertNull(store.profile)
            assertTrue(vm.state.value.onDevice)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun restoredApiProfileDoesNotSendDuringStartupOrKeyReplacement(): Unit = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val store = TestByokStore(ByokProfile.create(ByokSettings.parse("https://models.example.com/v1", "qwen-plus"), "old-test-key"))
        val remote = ChatProbe(false)
        val vm = AiAdvisorViewModel(ChatProbe(true), null, AiRecordSource { emptyList() }, dispatcher,
            byokStore = store, byokGatewayFactory = { remote })
        try {
            advanceUntilIdle()
            assertTrue(vm.state.value.byokActive)
            assertTrue(vm.state.value.conversationMatchesConnection)
            assertEquals(0, remote.probes)
            assertTrue(remote.requests.isEmpty())
            val id = vm.state.value.activeConversation
            vm.saveByok("https://models.example.com/v1", "qwen-plus", "new-test-key")
            advanceUntilIdle()
            assertNotEquals(id, vm.state.value.activeConversation)
            vm.openConversation(id)
            assertFalse(vm.state.value.conversationMatchesConnection)
            assertTrue(remote.requests.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun webSearchIsOptInAndKeepsTheRecordConfirmationAndCitationHistory(): Unit = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sources = listOf(AiWebSource("https://example.org/standard", "标准原文"))
        val remote = ChatProbe(onDevice = false, webSources = sources)
        val vm = AiAdvisorViewModel(ChatProbe(true), null, AiRecordSource { ids ->
            ids.map { AiAttachment(summary("R1"), "本地记录名称", "本地测点名称") }
        }, dispatcher, byokStore = TestByokStore(), byokGatewayFactory = { remote })
        try {
            advanceUntilIdle()
            vm.setWebSearch(true)
            assertFalse(vm.state.value.webSearchEnabled)
            val preset = ByokSettings.DeepSeek
            vm.saveByok(preset.baseUrl, preset.model, "synthetic-test-key")
            advanceUntilIdle()
            assertTrue(vm.state.value.webSearchAvailable)
            assertFalse(vm.state.value.webSearchEnabled)

            vm.editDraft("怎么测量环境噪声？")
            vm.prepareSend()
            advanceUntilIdle()
            assertFalse(remote.requests.single().webSearch)

            vm.selectRecords(listOf("local-record-id"))
            vm.setWebSearch(true)
            vm.editDraft("找一份适用于 R1 的公开标准。")
            vm.prepareSend()
            advanceUntilIdle()
            val preview = checkNotNull(vm.state.value.preview)
            assertTrue(preview.request.webSearch)
            assertEquals(listOf("R1"), preview.request.records.map(AiRecordSummary::ref))
            assertTrue(preview.request.history.isEmpty())
            assertEquals(1, remote.requests.size)

            vm.setWebSearch(false)
            vm.confirmSend()
            advanceUntilIdle()
            val sent = remote.requests.last()
            assertEquals(preview.request, sent)
            val payload = encodeByokRequest(preset, sent)
            assertFalse(payload.contains("本地记录名称"))
            assertFalse(payload.contains("本地测点名称"))
            val completed = vm.state.value.turns.single()
            assertTrue(completed.webSearch)
            assertEquals(sources, completed.webSources)
            assertTrue(completed.sourceIds.isEmpty())
            val id = vm.state.value.activeConversation
            vm.newConversation()
            assertFalse(vm.state.value.webSearchEnabled)
            vm.openConversation(id)
            assertEquals(sources, vm.state.value.turns.single().webSources)

            vm.setByokEnabled(false)
            advanceUntilIdle()
            assertFalse(vm.state.value.webSearchAvailable)
            assertFalse(vm.state.value.webSearchEnabled)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class TestByokStore(var profile: ByokProfile? = null) : ByokConfigStore {
        override suspend fun read() = profile
        override suspend fun save(profile: ByokProfile) { this.profile = profile }
        override suspend fun clear() { profile = null }
    }

    private class ChatProbe(
        override val onDevice: Boolean,
        private val webSources: List<AiWebSource> = emptyList()
    ) : AiGateway {
        override val configured = true
        override val host = if (onDevice) null else "models.example.com/v1"
        var probes = 0
        val requests = mutableListOf<AiChatRequest>()
        override suspend fun status(token: String): AiAccess {
            probes++
            return AiAccess("test-model")
        }
        override fun chat(token: String, request: AiChatRequest): Flow<AiEvent> = flow {
            requests.add(request)
            emit(AiEvent.Meta(AiAccess("test-model")))
            emit(AiEvent.Delta("回答"))
            if (request.webSearch && webSources.isNotEmpty()) emit(AiEvent.WebSources(webSources))
            emit(AiEvent.Done)
        }
    }

    private fun summary(id: String) = AiRecordSummary(id, "NOISE", "LAeq", "dB(A)", "MANUAL",
        calibrated = false, sampleCount = 1, mean = 42.0,
        evaluation = AiEvaluation("UNABLE_TO_EVALUATE", reason = "缺少声环境功能区"))
}
