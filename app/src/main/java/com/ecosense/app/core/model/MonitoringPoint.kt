package com.ecosense.app.core.model

internal val NOISE_ZONE_CODES = listOf("0", "1", "2", "3", "4a", "4b")
internal val LIGHT_ZONE_LABELS = linkedMapOf(
    "" to "未指定", "E1" to "E1 天然暗环境", "E2" to "E2 低亮度", "E3" to "E3 中等亮度", "E4" to "E4 高亮度"
)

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
