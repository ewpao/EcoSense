package com.ecosense.app.feature.advisor

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

@Serializable
internal data class AdvisorConversation(
    val id: String,
    val name: String = "",
    val updatedAt: Long = 0L,
    val draft: String = "",
    val recordIds: List<String> = emptyList(),
    val turns: List<AiTurn> = emptyList(),
    val experimentIds: List<String> = emptyList(),
    val byokProfileId: String? = null,
    val localContinuation: AdvisorContinuation? = null
) {
    val title: String get() = name.ifBlank {
        turns.firstOrNull()?.question?.lineSequence()?.firstOrNull()?.trim()?.take(32)
            ?.takeIf(String::isNotBlank) ?: "新对话"
    }
}

@Serializable
internal data class AdvisorArchive(val activeId: String, val conversations: List<AdvisorConversation>)

@Serializable
internal data class AnalysisNote(
    val text: String,
    val sourceIds: List<String> = emptyList(),
    val includesLocalFacts: Boolean = false
)

internal data class AnalysisNoteState(
    val note: AnalysisNote? = null,
    val draft: String = "",
    val running: Boolean = false,
    val error: String? = null
)

internal class AdvisorStorage(context: Context) {
    private val preferences = context.getSharedPreferences("ecosense_advisor", Context.MODE_PRIVATE)

    fun readArchive(): AdvisorArchive? = read("conversations")
    fun saveArchive(archive: AdvisorArchive) = write("conversations", archive)
    fun readNote(id: String): AnalysisNote? = read("report.$id")
    fun saveNote(id: String, note: AnalysisNote) = write("report.$id", note)

    private inline fun <reified T> read(key: String): T? {
        val raw = preferences.getString(key, null) ?: return null
        return try {
            aiJson.decodeFromString<T>(raw)
        } catch (_: SerializationException) {
            null
        }
    }

    private inline fun <reified T> write(key: String, value: T) {
        preferences.edit().putString(key, aiJson.encodeToString(value)).apply()
    }
}
