package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.StandardEntity
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow

@Dao
interface StandardDao {

    @Query("SELECT * FROM standards ORDER BY pollutionType ASC, standardCode ASC, zoneCode ASC")
    fun observeAll(): Flow<List<StandardEntity>>

    @Query("SELECT * FROM standards WHERE pollutionType = :type ORDER BY standardCode ASC, zoneCode ASC")
    fun observeByType(type: PollutionType): Flow<List<StandardEntity>>

    @Query("SELECT * FROM standards ORDER BY pollutionType ASC, standardCode ASC, zoneCode ASC")
    suspend fun getAll(): List<StandardEntity>

    @Query("SELECT * FROM standards WHERE pollutionType = :type")
    suspend fun getByType(type: PollutionType): List<StandardEntity>

    @Query(
        """
        SELECT * FROM standards
        WHERE pollutionType = :type
          AND (:zoneCode IS NULL OR zoneCode = :zoneCode)
          AND (:dayPeriod IS NULL OR dayPeriod = :dayPeriod)
        """
    )
    suspend fun findMatching(
        type: PollutionType,
        zoneCode: String? = null,
        dayPeriod: DayPeriod? = null
    ): List<StandardEntity>

    @Query("SELECT COUNT(*) FROM standards")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertAll(standards: List<StandardEntity>)

    @Query("DELETE FROM standards WHERE id = :id")
    suspend fun deleteById(id: String)
}
