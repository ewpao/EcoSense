package com.ecosense.app.core.model

internal val NOISE_ZONE_CODES = listOf("0", "1", "2", "3", "4a", "4b")

data class MonitoringPoint(
    val id: String,
    val name: String,
    val zoneCategory: String,
    val noiseZoneCode: String,
    val lightZoneCode: String,
    val vibZoneCode: String,
    val mapX: Double,
    val mapY: Double,
    val description: String = "",
    val isPreset: Boolean = false,
    val createdAt: Long
)
