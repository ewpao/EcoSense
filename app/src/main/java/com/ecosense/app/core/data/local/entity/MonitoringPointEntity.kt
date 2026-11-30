package com.ecosense.app.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.MonitoringPoint

@Entity(tableName = "monitoring_points")
data class MonitoringPointEntity(
    @PrimaryKey val id: String,
    val name: String,
    val zoneCategory: String,
    val noiseZoneCode: String,
    val lightZoneCode: String,
    val vibZoneCode: String,
    val mapX: Double,
    val mapY: Double,
    val description: String,
    val isPreset: Boolean,
    val createdAt: Long
) {
    fun toDomain(): MonitoringPoint = MonitoringPoint(
        id = id,
        name = name,
        zoneCategory = zoneCategory,
        noiseZoneCode = noiseZoneCode,
        lightZoneCode = lightZoneCode,
        vibZoneCode = vibZoneCode,
        mapX = mapX,
        mapY = mapY,
        description = description,
        isPreset = isPreset,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(point: MonitoringPoint): MonitoringPointEntity = MonitoringPointEntity(
            id = point.id,
            name = point.name,
            zoneCategory = point.zoneCategory,
            noiseZoneCode = point.noiseZoneCode,
            lightZoneCode = point.lightZoneCode,
            vibZoneCode = point.vibZoneCode,
            mapX = point.mapX,
            mapY = point.mapY,
            description = point.description,
            isPreset = point.isPreset,
            createdAt = point.createdAt
        )
    }
}
