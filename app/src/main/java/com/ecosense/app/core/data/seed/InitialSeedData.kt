package com.ecosense.app.core.data.seed

import android.content.Context
import androidx.room.withTransaction
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.entity.KnowledgeEntryEntity
import com.ecosense.app.core.data.local.entity.StandardEntity
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class StandardSeedDto(
    val id: String,
    val standardName: String,
    val standardCode: String,
    val standardVersion: String,
    val sourceAuthority: String,
    val pollutionType: String,
    val applicableScene: String,
    val zoneCode: String,
    val metricName: String,
    val metricSubType: String,
    val unit: String,
    val limitMin: Double? = null,
    val limitMax: Double? = null,
    val limitFormula: String? = null,
    val dayPeriod: String,
    val conditions: String
) {
    fun toEntity(): StandardEntity = StandardEntity(
        id = id,
        standardName = standardName,
        standardCode = standardCode,
        standardVersion = standardVersion,
        sourceAuthority = sourceAuthority,
        pollutionType = PollutionType.valueOf(pollutionType),
        applicableScene = applicableScene,
        zoneCode = zoneCode,
        metricName = metricName,
        metricSubType = metricSubType,
        unit = unit,
        limitMin = limitMin,
        limitMax = limitMax,
        limitFormula = limitFormula,
        dayPeriod = DayPeriod.valueOf(dayPeriod),
        conditions = conditions
    )
}

@Serializable
data class KnowledgeSeedDto(
    val id: String,
    val pollutionType: String,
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
    fun toEntity(): KnowledgeEntryEntity = KnowledgeEntryEntity(
        id = id,
        pollutionType = PollutionType.valueOf(pollutionType),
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
}

object InitialSeedData {

    private val seedMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    fun loadStandardsFromAssets(context: Context): List<StandardEntity> {
        val raw = context.assets.open("standards.json").bufferedReader().use { it.readText() }
        return json.decodeFromString<List<StandardSeedDto>>(raw).map { it.toEntity() }
    }

    fun loadKnowledgeFromAssets(context: Context): List<KnowledgeEntryEntity> {
        val raw = context.assets.open("knowledge_base.json").bufferedReader().use { it.readText() }
        return json.decodeFromString<List<KnowledgeSeedDto>>(raw).map { it.toEntity() }
    }

    suspend fun seedStandardsIfEmpty(database: EcoSenseDatabase, context: Context) {
        val standardDao = database.standardDao()
        if (standardDao.count() == 0) {
            standardDao.upsertAll(loadStandardsFromAssets(context))
        }
    }

    suspend fun seedKnowledgeIfEmpty(database: EcoSenseDatabase, context: Context) {
        val knowledgeDao = database.knowledgeDao()
        if (knowledgeDao.count() == 0) {
            knowledgeDao.upsertAll(loadKnowledgeFromAssets(context))
        }
    }

    suspend fun seedAll(database: EcoSenseDatabase, context: Context) {
        seedMutex.withLock {
            if (database.standardDao().count() > 0) {
                seedKnowledgeIfEmpty(database, context)
                return@withLock
            }
            database.withTransaction {
                seedStandardsIfEmpty(database, context)
                seedKnowledgeIfEmpty(database, context)
            }
        }
    }
}
