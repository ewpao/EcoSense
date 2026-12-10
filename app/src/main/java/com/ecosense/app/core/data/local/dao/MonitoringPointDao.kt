package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MonitoringPointDao {

    @Query("SELECT * FROM monitoring_points ORDER BY isPreset DESC, createdAt ASC")
    fun observeAll(): Flow<List<MonitoringPointEntity>>

    @Query("SELECT * FROM monitoring_points ORDER BY isPreset DESC, createdAt ASC")
    suspend fun getAll(): List<MonitoringPointEntity>

    @Query("SELECT * FROM monitoring_points WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MonitoringPointEntity?

    @Query("SELECT * FROM monitoring_points WHERE zoneCategory = :zoneCategory ORDER BY createdAt ASC")
    suspend fun getByZoneCategory(zoneCategory: String): List<MonitoringPointEntity>

    @Query("SELECT COUNT(*) FROM monitoring_points")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(points: List<MonitoringPointEntity>)

    @Upsert
    suspend fun upsert(point: MonitoringPointEntity)

    @Upsert
    suspend fun upsertAll(points: List<MonitoringPointEntity>)

    @Query("DELETE FROM monitoring_points WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE monitoring_points SET noiseZoneCode = :code WHERE id = :id")
    suspend fun updateNoiseZone(id: String, code: String): Int

    @Query("UPDATE monitoring_points SET lightZoneCode = :code WHERE id = :id")
    suspend fun updateLightZone(id: String, code: String): Int

    @Query("UPDATE monitoring_points SET name = :name WHERE id = :id")
    suspend fun renamePoint(id: String, name: String): Int

    @Query("UPDATE monitoring_points SET name = :name, mapX = :longitude, mapY = :latitude WHERE id = :id")
    suspend fun updatePointPlacement(id: String, name: String, longitude: Double, latitude: Double): Int
}
