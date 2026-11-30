package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.KnowledgeEntryEntity
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow

@Dao
interface KnowledgeDao {

    @Query("SELECT * FROM knowledge_base ORDER BY pollutionType ASC, id ASC")
    fun observeAll(): Flow<List<KnowledgeEntryEntity>>

    @Query("SELECT * FROM knowledge_base WHERE pollutionType = :type ORDER BY id ASC")
    fun observeByType(type: PollutionType): Flow<List<KnowledgeEntryEntity>>

    @Query("SELECT * FROM knowledge_base ORDER BY pollutionType ASC, id ASC")
    suspend fun getAll(): List<KnowledgeEntryEntity>

    @Query("SELECT * FROM knowledge_base WHERE pollutionType = :type ORDER BY id ASC")
    suspend fun getByType(type: PollutionType): List<KnowledgeEntryEntity>

    @Query("SELECT COUNT(*) FROM knowledge_base")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertAll(entries: List<KnowledgeEntryEntity>)

    @Query("DELETE FROM knowledge_base WHERE id = :id")
    suspend fun deleteById(id: String)
}
