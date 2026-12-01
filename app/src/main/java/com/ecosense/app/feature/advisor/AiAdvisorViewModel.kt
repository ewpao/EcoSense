package com.ecosense.app.feature.advisor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class AiTurn(
    val question: String,
    val reply: String,
    val attachment: List<AiAttachment>,
    val sourceIds: List<String> = emptyList(),
    val experimentAttachment: List<AiExperimentAttachment> = emptyList()
)

internal data class AiSendPreview(
    val request: AiChatRequest,
    val attachment: List<AiAttachment>,
    val experimentAttachment: List<AiExperimentAttachment> = emptyList()
)

internal data class AiAdvisorState(
    val configured: Boolean,
    val serviceHost: String?,
    val hasCredential: Boolean = false,
    val connectionBusy: Boolean = true,
    val access: AiAccess? = null,
    val connectionMessage: String? = null,
    val selectedIds: List<String> = emptyList(),
    val draft: String = "",
    val turns: List<AiTurn> = emptyList(),
    val active: AiTurn? = null,
    val partial: AiTurn? = null,
    val preparing: Boolean = false,
    val preview: AiSendPreview? = null,
    val message: String? = null,
    val retryable: Boolean = false,
    val onDevice: Boolean = false,
    val historyLoading: Boolean = false,
    val activeConversation: String = "",
    val conversations: List<AdvisorConversation> = emptyList(),
    val selectedExperimentIds: List<String> = emptyList()
) {
    val busy: Boolean get() = preparing || active != null
    val hasAttachments: Boolean get() = selectedIds.isNotEmpty() || selectedExperimentIds.isNotEmpty()
}

internal class AiAdvisorViewModel(
    private val gateway: AiGateway,
    private val credentials: AiCredentialStore?,
    private val recordSource: AiRecordSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val storage: AdvisorStorage? = null,
    val referenceLibrary: ReferenceLibrary = ReferenceLibrary(),
    private val experimentSource: AiExperimentSource = AiExperimentSource { emptyList() }
) : ViewModel() {
    private val initialConversation = AdvisorConversation(UUID.randomUUID().toString())
    private var archive = AdvisorArchive(initialConversation.id, listOf(initialConversation))
    private val _state = MutableStateFlow(
        AiAdvisorState(
            gateway.configured, gateway.host, connectionBusy = !gateway.onDevice, onDevice = gateway.onDevice,
            historyLoading = storage != null, activeConversation = archive.activeId, conversations = archive.conversations
        )
    )
    val state = _state.asStateFlow()
    private val _reportStates = MutableStateFlow<Map<String, AnalysisNoteState>>(emptyMap())
    val reportStates = _reportStates.asStateFlow()
    private var credential: String? = null
    private var turnJob: Job? = null
    private var generation = 0L
    private var reportJob: Job? = null
    private var generatingReportId: String? = null
    private var reportGeneration = 0L

    init {
        if (storage != null) viewModelScope.launch {
            val stored = withContext(io) { storage.readArchive() }
            val active = stored?.conversations?.firstOrNull { it.id == stored.activeId }
            if (stored != null && active != null) {
                archive = stored
                showConversation(active)
            }
            _state.update { it.copy(historyLoading = false) }
        }
        if (!gateway.onDevice) viewModelScope.launch {
            try {
                credential = credentials?.read()
                _state.update { it.copy(hasCredential = credential != null) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                connectionMessage("credential_storage")
            } finally {
                _state.update { it.copy(connectionBusy = false) }
            }
        }
    }

    fun saveCredential(value: String) {
        val cleaned = value.trim()
        if (!aiCredentialPattern.matches(cleaned)) {
            connectionMessage("credential_format")
            return
        }
        updateCredential(cleaned)
    }

    fun clearCredential() = updateCredential(null)

    private fun updateCredential(value: String?) {
        val storage = credentials ?: return
        if (_state.value.connectionBusy) return
        cancelTurn()
        _state.update { it.copy(connectionBusy = true, connectionMessage = null) }
        viewModelScope.launch {
            try {
                if (value == null) storage.clear() else storage.save(value)
                credential = value
                _state.update {
                    it.copy(
                        hasCredential = value != null, access = null, turns = emptyList(), selectedIds = emptyList(),
                        selectedExperimentIds = emptyList(), draft = "", partial = null, message = null, retryable = false,
                        connectionMessage = if (value == null) "内测凭证已清除。" else "内测凭证已保存。"
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                connectionMessage("credential_storage")
            } finally {
                _state.update { it.copy(connectionBusy = false) }
            }
        }
    }

    fun testConnection() {
        if (_state.value.connectionBusy || _state.value.busy) return
        val token = activeCredential()
        if (!gateway.configured || token == null) {
            connectionMessage(if (gateway.configured) "credential_required" else "unconfigured")
            return
        }
        _state.update { it.copy(connectionBusy = true, connectionMessage = null) }
        viewModelScope.launch {
            try {
                val status = gateway.status(token)
                _state.update {
                    it.copy(access = status, connectionMessage = if (gateway.onDevice) "内置模型已成功加载。" else "代理连接通过。")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(access = null) }
                connectionMessage((error as? AiFailure)?.code ?: if (gateway.onDevice) "local_generation" else "network")
            } finally {
                _state.update { it.copy(connectionBusy = false) }
            }
        }
    }

    fun selectRecords(ids: List<String>) = selectAttachments(ids.distinct().take(3), emptyList())

    fun selectExperiments(ids: List<String>) {
        if (gateway.onDevice) selectAttachments(emptyList(), ids.distinct().take(3))
    }

    private fun selectAttachments(recordIds: List<String>, experimentIds: List<String>) {
        val state = _state.value
        if (state.historyLoading || (recordIds.toSet() == state.selectedIds.toSet() &&
                experimentIds.toSet() == state.selectedExperimentIds.toSet())) return
        if (state.turns.isNotEmpty() || state.active != null || state.partial != null) {
            openNewConversation(recordIds, experimentIds, state.active?.question ?: state.draft)
            return
        }
        cancelTurn()
        _state.update {
            it.copy(
                selectedIds = recordIds, selectedExperimentIds = experimentIds, turns = emptyList(), partial = null,
                message = null, retryable = false
            )
        }
        saveConversation()
    }

    fun newConversation() {
        if (!_state.value.historyLoading) openNewConversation(emptyList(), emptyList(), "")
    }

    private fun openNewConversation(ids: List<String>, experimentIds: List<String>, draft: String) {
        cancelTurn()
        saveConversation()
        val item = AdvisorConversation(UUID.randomUUID().toString(), updatedAt = System.currentTimeMillis(),
            draft = draft, recordIds = ids, experimentIds = experimentIds)
        archive = AdvisorArchive(item.id, archive.conversations + item)
        showConversation(item)
        saveArchive()
    }

    fun openConversation(id: String) {
        if (_state.value.historyLoading || id == archive.activeId || archive.conversations.none { it.id == id }) return
        cancelTurn()
        saveConversation()
        val next = archive.conversations.first { it.id == id }
        archive = archive.copy(activeId = id)
        showConversation(next)
        saveArchive()
    }

    fun renameConversation(id: String, title: String) {
        val cleaned = title.trim().take(60)
        if (_state.value.historyLoading || cleaned.isBlank()) return
        archive = archive.copy(conversations = archive.conversations.map { if (it.id == id) it.copy(name = cleaned) else it })
        saveArchive()
    }

    fun deleteConversation(id: String) {
        if (_state.value.historyLoading || archive.conversations.none { it.id == id }) return
        val keep = archive.conversations.filterNot { it.id == id }
        if (archive.activeId == id) {
            cancelTurn()
            val next = keep.maxByOrNull { it.updatedAt } ?: AdvisorConversation(UUID.randomUUID().toString())
            archive = AdvisorArchive(next.id, keep.ifEmpty { listOf(next) })
            showConversation(next)
        } else archive = archive.copy(conversations = keep)
        saveArchive()
    }

    private fun showConversation(conversation: AdvisorConversation) {
        _state.update {
            it.copy(activeConversation = conversation.id, selectedIds = conversation.recordIds,
                selectedExperimentIds = conversation.experimentIds,
                turns = conversation.turns, draft = conversation.draft, partial = null, active = null,
                preparing = false, preview = null, message = null, retryable = false,
                conversations = archive.conversations.sortedByDescending(AdvisorConversation::updatedAt))
        }
    }

    private fun saveConversation(touch: Boolean = false) {
        val current = _state.value
        archive = archive.copy(conversations = archive.conversations.map { item ->
            if (item.id == archive.activeId) item.copy(
                turns = current.turns, recordIds = current.selectedIds, draft = current.draft,
                experimentIds = current.selectedExperimentIds,
                updatedAt = if (touch) System.currentTimeMillis() else item.updatedAt
            ) else item
        })
        saveArchive()
    }

    private fun saveArchive() {
        storage?.saveArchive(archive)
        _state.update { it.copy(conversations = archive.conversations.sortedByDescending(AdvisorConversation::updatedAt)) }
    }

    fun editDraft(text: String) {
        if (_state.value.busy || _state.value.preview != null || _state.value.historyLoading) return
        _state.update { it.copy(draft = text.take(MAX_AI_QUESTION_LENGTH), message = null, retryable = false) }
    }

    fun prepareSend() {
        val snapshot = _state.value
        if (snapshot.busy || snapshot.preview != null || snapshot.connectionBusy || snapshot.historyLoading ||
            snapshot.draft.isBlank()) return
        val token = activeCredential()
        if (!gateway.configured || token == null) {
            turnMessage(if (gateway.configured) "credential_required" else "unconfigured")
            return
        }
        val version = ++generation
        _state.update { it.copy(preparing = true, partial = null, message = null, retryable = false) }
        turnJob = viewModelScope.launch {
            val prepared = try {
                val question = snapshot.draft.trim()
                if (snapshot.selectedExperimentIds.isNotEmpty()) {
                    if (!gateway.onDevice) throw AiFailure("experiment_local_only")
                    val experiments = withContext(io) { experimentSource.load(snapshot.selectedExperimentIds) }
                    if (experiments.size != snapshot.selectedExperimentIds.size) throw AiFailure("experiments_missing")
                    val request = buildRequest(question, snapshot.turns, emptyList())
                        .copy(experiments = experiments.map(AiExperimentAttachment::summary))
                    AiSendPreview(request, emptyList(), experiments)
                } else {
                    val attachments = withContext(io) { recordSource.load(snapshot.selectedIds) }
                    val summaries = attachments.map(AiAttachment::summary)
                    if (!aiRecordsAreCompatible(summaries)) throw AiFailure("records_incompatible")
                    AiSendPreview(buildRequest(question, snapshot.turns, summaries), attachments)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == generation) {
                    _state.update { it.copy(preparing = false) }
                    turnMessage((error as? AiFailure)?.code
                        ?: if (snapshot.selectedExperimentIds.isNotEmpty()) "experiment_read" else "record_read")
                }
                return@launch
            }
            if (version != generation) return@launch
            if (prepared.attachment.isNotEmpty() || prepared.experimentAttachment.isNotEmpty()) {
                _state.update { it.copy(preparing = false, preview = prepared) }
            } else {
                generate(token, prepared, version)
            }
        }
    }

    fun dismissPreview() {
        _state.update { it.copy(preview = null) }
    }

    fun confirmSend() {
        val snapshot = _state.value
        val prepared = snapshot.preview ?: return
        val token = activeCredential() ?: return
        if (snapshot.busy || snapshot.connectionBusy) return
        val version = ++generation
        _state.update { it.copy(preview = null, preparing = true) }
        turnJob = viewModelScope.launch { generate(token, prepared, version) }
    }

    fun stop() {
        val snapshot = _state.value
        if (!snapshot.busy) return
        cancelTurn()
        _state.update { it.copy(
            partial = snapshot.active?.takeIf { turn -> turn.reply.isNotBlank() },
            message = "已停止生成。", retryable = true
        ) }
    }

    private suspend fun generate(token: String, prepared: AiSendPreview, version: Long) {
        val starting = AiTurn(prepared.request.question, "", prepared.attachment,
            experimentAttachment = prepared.experimentAttachment)
        _state.update { it.copy(active = starting, preparing = false, partial = null, draft = "") }
        val reply = StringBuilder()
        var sourceIds = emptyList<String>()
        var completed = false
        try {
            gateway.chat(token, prepared.request).collect { event ->
                if (generation != version) return@collect
                when (event) {
                    is AiEvent.Meta -> _state.update { it.copy(access = event.access) }
                    is AiEvent.Sources -> sourceIds = event.ids
                    is AiEvent.Delta -> {
                        reply.append(event.text)
                        if (reply.length > 16_000) throw AiFailure("upstream_protocol")
                        _state.update {
                            it.copy(active = starting.copy(reply = displayReply(reply.toString()), sourceIds = sourceIds))
                        }
                    }
                    AiEvent.Done -> completed = true
                }
            }
            val finalReply = displayReply(reply.toString()).trim()
            if (!completed || finalReply.isBlank()) throw AiFailure("incomplete_reply")
            if (generation == version) {
                _state.update {
                    it.copy(active = null, turns = (it.turns + starting.copy(reply = finalReply, sourceIds = sourceIds)).takeLast(40))
                }
                saveConversation(touch = true)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (generation == version) {
                val code = (error as? AiFailure)?.code ?: if (gateway.onDevice) "local_generation" else "network"
                _state.update {
                    it.copy(
                        active = null, draft = starting.question,
                        partial = it.active?.takeIf { turn -> turn.reply.isNotBlank() },
                        message = aiErrorMessage(code), retryable = true,
                        access = if (code == "invalid_credential" || code == "expired_credential") null else it.access
                    )
                }
            }
        }
    }

    fun loadAnalysisNote(id: String) {
        if (_reportStates.value.containsKey(id) || storage == null) return
        viewModelScope.launch {
            val note = withContext(io) { storage.readNote(id) }
            _reportStates.update { if (it.containsKey(id)) it else it + (id to AnalysisNoteState(note = note)) }
        }
    }

    fun generateAnalysisNote(id: String) {
        if (generatingReportId == id) return
        stopAnalysisNote()
        val previous = _reportStates.value[id]?.note
        val token = activeCredential()
        if (!gateway.configured || token == null) {
            setReport(id, AnalysisNoteState(note = previous, error = "端侧模型暂时不可用。"))
            return
        }
        generatingReportId = id
        val version = ++reportGeneration
        setReport(id, AnalysisNoteState(note = previous, running = true))
        reportJob = viewModelScope.launch {
            try {
                val record = withContext(io) { recordSource.load(listOf(id)).single() }
                val facts = analysisRecordFacts(record.summary)
                val adviceContext = record.summary.copy(
                    minimum = null, maximum = null, mean = null, leq = null, trend = null
                )
                val request = AiChatRequest(
                    UUID.randomUUID().toString(),
                    "这类记录下一次应该怎样布点、测量或校准？只写两到三项可操作的补测建议。避免复述本次读数、限值或合规结论，也避免猜测频段和污染源。",
                    emptyList(), listOf(adviceContext)
                )
                fun reportText(advice: String) = if (advice.isBlank()) facts else "$facts\n\nAI 补测建议\n$advice"
                setReport(id, AnalysisNoteState(note = previous, draft = facts, running = true))
                val body = StringBuilder()
                var sources = emptyList<String>()
                var completed = false
                gateway.chat(token, request).collect { event ->
                    if (version != reportGeneration) return@collect
                    when (event) {
                        is AiEvent.Sources -> sources = event.ids
                        is AiEvent.Delta -> {
                            body.append(event.text)
                            if (body.length > 16_000) throw AiFailure("local_generation")
                            val draft = reportText(displayReply(body.toString()))
                            setReport(id, AnalysisNoteState(note = previous, draft = draft, running = true))
                        }
                        AiEvent.Done -> completed = true
                        is AiEvent.Meta -> Unit
                    }
                }
                val text = displayReply(body.toString()).trim()
                if (!completed || text.isEmpty()) throw AiFailure("local_generation")
                if (version != reportGeneration) return@launch
                val note = AnalysisNote(reportText(text), sources, includesLocalFacts = true)
                storage?.saveNote(id, note)
                setReport(id, AnalysisNoteState(note = note))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == reportGeneration) {
                    setReport(id, AnalysisNoteState(note = previous, error = aiErrorMessage((error as? AiFailure)?.code ?: "local_generation")))
                }
            } finally {
                if (version == reportGeneration) generatingReportId = null
            }
        }
    }

    fun stopAnalysisNote() {
        val id = generatingReportId ?: return
        reportGeneration++
        generatingReportId = null
        reportJob?.cancel()
        setReport(id, AnalysisNoteState(note = _reportStates.value[id]?.note, error = "已停止生成。"))
    }

    private fun setReport(id: String, state: AnalysisNoteState) = _reportStates.update { it + (id to state) }

    private fun cancelTurn() {
        generation++
        turnJob?.cancel()
        _state.update { it.copy(
            active = null, preparing = false, preview = null,
            draft = it.active?.question ?: it.draft
        ) }
    }

    private fun turnMessage(code: String) {
        _state.update { it.copy(message = aiErrorMessage(code), retryable = false) }
    }

    private fun connectionMessage(code: String) {
        _state.update { it.copy(connectionMessage = aiErrorMessage(code)) }
    }

    private fun activeCredential(): String? = if (gateway.onDevice) "" else credential

    private fun displayReply(text: String): String {
        val trimmed = text.trimStart()
        return if (gateway.onDevice && trimmed.startsWith(FENCE)) {
            trimmed.substringAfter('\n', "").trimEnd().trimEnd('`').trimEnd()
        } else text
    }
}

private const val FENCE = "```"

private fun buildRequest(question: String, turns: List<AiTurn>, records: List<AiRecordSummary>): AiChatRequest {
    val id = UUID.randomUUID().toString()
    var history = turns.takeLast(4).flatMap { turn ->
        listOf(AiHistoryMessage("user", turn.question), AiHistoryMessage("assistant", turn.reply.take(4_000)))
    }
    while (true) {
        val request = AiChatRequest(id, question, history, records)
        if (aiJson.encodeToString(request).toByteArray(Charsets.UTF_8).size <= MAX_AI_REQUEST_BYTES) return request
        if (history.isEmpty()) throw AiFailure("request_too_large")
        history = history.drop(2)
    }
}
