package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow

@Dao
interface MeasurementDao {

    @Query(
        """
        SELECT * FROM measurements
        WHERE isSessionSummary = 1 AND (:locationId IS NULL OR locationId = :locationId)
          AND (:type IS NULL OR type = :type)
        ORDER BY timestamp DESC
        """
    )
    fun observeForPointAndType(
        locationId: String? = null,
        type: PollutionType? = null
    ): Flow<List<MeasurementEntity>>

    @Query(
        """
        SELECT * FROM measurements
        WHERE isSessionSummary = 1 AND (:type IS NULL OR type = :type)
          AND (:source IS NULL OR source = :source)
          AND (:locationId IS NULL OR locationId = :locationId)
          AND (:dayPeriod IS NULL OR dayPeriod = :dayPeriod)
          AND (:fromMs IS NULL OR timestamp >= :fromMs)
          AND (:toMs IS NULL OR timestamp <= :toMs)
        ORDER BY timestamp DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getPagedFiltered(
        type: PollutionType? = null,
        source: DataSource? = null,
        locationId: String? = null,
        dayPeriod: DayPeriod? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        limit: Int,
        offset: Int
    ): List<MeasurementEntity>

    @Query(
        """
        SELECT m.* FROM measurements m
        INNER JOIN (
            SELECT locationId, MAX(timestamp) AS maxTs
            FROM measurements
            WHERE type = :type AND isSessionSummary = 1
              AND locationId IS NOT NULL
              AND (:dayPeriod IS NULL OR dayPeriod = :dayPeriod)
              AND (:fromMs IS NULL OR timestamp >= :fromMs)
              AND (:toMs IS NULL OR timestamp <= :toMs)
            GROUP BY locationId
        ) latest
          ON m.locationId = latest.locationId AND m.timestamp = latest.maxTs
        WHERE m.type = :type AND m.isSessionSummary = 1
          AND (:dayPeriod IS NULL OR m.dayPeriod = :dayPeriod)
          AND (:fromMs IS NULL OR m.timestamp >= :fromMs)
          AND (:toMs IS NULL OR m.timestamp <= :toMs)
        """
    )
    suspend fun getLatestByPointForMap(
        type: PollutionType,
        dayPeriod: DayPeriod? = null,
        fromMs: Long? = null,
        toMs: Long? = null
    ): List<MeasurementEntity>

    @Query("SELECT * FROM measurements WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getBySessionId(sessionId: String): List<MeasurementEntity>

    @Query(
        """
        SELECT value FROM measurements
        WHERE sessionId = :sessionId AND isSessionSummary = 0
          AND unit = :unit AND metricSubType = :metric AND frequencyBandHz IS :frequencyBandHz
        ORDER BY timestamp DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentSampleValues(
        sessionId: String, unit: String, metric: String, frequencyBandHz: Double?, limit: Int
    ): List<Double>

    @Query("SELECT * FROM measurements WHERE sessionId IN (:ids) ORDER BY timestamp ASC, id ASC")
    suspend fun getForRecords(ids: List<String>): List<MeasurementEntity>

    @Query("SELECT * FROM measurements WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MeasurementEntity?

    @Query("SELECT COUNT(*) FROM measurements")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(measurements: List<MeasurementEntity>)

    @Upsert
    suspend fun upsert(measurement: MeasurementEntity)

    @Upsert
    suspend fun upsertAll(measurements: List<MeasurementEntity>)

    @Query("DELETE FROM measurements WHERE id = :id")
    suspend fun deleteById(id: String)
}
