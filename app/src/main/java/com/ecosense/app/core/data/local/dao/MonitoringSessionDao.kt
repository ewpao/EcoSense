package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow

@Dao
interface MonitoringSessionDao {

    @Query(
        """
        SELECT * FROM monitoring_sessions
        WHERE (:type IS NULL OR pollutionType = :type)
          AND (:source IS NULL OR source = :source)
          AND (:pointId IS NULL OR pointId = :pointId)
          AND (:unassignedOnly = 0 OR pointId IS NULL OR pointId IN (SELECT id FROM monitoring_points WHERE isPreset = 1))
          AND (:fromMs IS NULL OR startTime >= :fromMs)
          AND (:toMs IS NULL OR startTime <= :toMs)
        ORDER BY startTime DESC, id DESC
        """
    )
    fun observeFiltered(
        type: PollutionType? = null,
        source: DataSource? = null,
        pointId: String? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        unassignedOnly: Boolean = false
    ): Flow<List<MonitoringSessionEntity>>

    @Query(
        """
        SELECT * FROM monitoring_sessions
        WHERE (:type IS NULL OR pollutionType = :type)
          AND (:source IS NULL OR source = :source)
          AND (:pointId IS NULL OR pointId = :pointId)
          AND (:unassignedOnly = 0 OR pointId IS NULL OR pointId IN (SELECT id FROM monitoring_points WHERE isPreset = 1))
          AND (:excludeSimulation = 0 OR source != 'SIMULATION')
          AND (:fromMs IS NULL OR startTime >= :fromMs)
          AND (:toMs IS NULL OR startTime <= :toMs)
        ORDER BY startTime DESC, id DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getPagedFiltered(
        type: PollutionType? = null,
        source: DataSource? = null,
        pointId: String? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        limit: Int,
        offset: Int,
        unassignedOnly: Boolean = false,
        excludeSimulation: Boolean = false
    ): List<MonitoringSessionEntity>

    @Query("SELECT * FROM monitoring_sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MonitoringSessionEntity?

    @Query("SELECT * FROM monitoring_sessions WHERE id IN (:ids)")
    suspend fun getRecordSessions(ids: List<String>): List<MonitoringSessionEntity>

    @Query("UPDATE monitoring_sessions SET title = :title WHERE id = :id")
    suspend fun rename(id: String, title: String): Int

    @Query("SELECT COUNT(*) FROM monitoring_sessions")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(session: MonitoringSessionEntity)

    @Query("DELETE FROM monitoring_sessions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM monitoring_sessions WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>): Int
}
