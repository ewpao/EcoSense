package com.ecosense.app.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.KnowledgeEntry
import com.ecosense.app.core.model.PollutionType

@Entity(
    tableName = "knowledge_base",
    indices = [Index(value = ["pollutionType"])]
)
data class KnowledgeEntryEntity(
    @PrimaryKey val id: String,
    val pollutionType: PollutionType,
    val title: String,
    val keywords: String,
    val scenarioTag: String,
    val sourceControl: String,
    val pathControl: String,
    val receiverProtection: String,
    val applicableConditions: String,
    val evaluationMethod: String,
    val standardRefs: String
) {
    fun toDomain(): KnowledgeEntry = KnowledgeEntry(
        id = id,
        pollutionType = pollutionType,
        title = title,
        keywords = keywords,
        scenarioTag = scenarioTag,
        sourceControl = sourceControl,
        pathControl = pathControl,
        receiverProtection = receiverProtection,
        applicableConditions = applicableConditions,
        evaluationMethod = evaluationMethod,
        standardRefs = standardRefs
    )

    companion object {
        fun fromDomain(entry: KnowledgeEntry): KnowledgeEntryEntity = KnowledgeEntryEntity(
            id = entry.id,
            pollutionType = entry.pollutionType,
            title = entry.title,
            keywords = entry.keywords,
            scenarioTag = entry.scenarioTag,
            sourceControl = entry.sourceControl,
            pathControl = entry.pathControl,
            receiverProtection = entry.receiverProtection,
            applicableConditions = entry.applicableConditions,
            evaluationMethod = entry.evaluationMethod,
            standardRefs = entry.standardRefs
        )
    }
}
