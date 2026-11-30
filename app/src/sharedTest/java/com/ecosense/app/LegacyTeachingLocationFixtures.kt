package com.ecosense.app

import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType

private const val SEED_BASE_TIMESTAMP_MS = 1_764_240_000_000L

internal suspend fun EcoSenseDatabase.insertLegacyTeachingLocations() {
    monitoringPointDao().insertIgnoreAll(presetMonitoringPoints())
    measurementDao().insertIgnoreAll(baselineSimulationMeasurements())
}

/**
 * 10 preset campus monitoring points covering all 9 campus zone categories
 * (教学楼, 图书馆, 学生宿舍, 操场, 食堂, 校门, 道路, 施工区域, 绿化区域)
 * plus the 3 UI prototype stations (lab-3f, south-gate, substation).
 */
private fun presetMonitoringPoints(baseTimeMs: Long = SEED_BASE_TIMESTAMP_MS): List<MonitoringPointEntity> =
    listOf(
        MonitoringPointEntity(
            id = "lab-3f",
            name = "实验楼 3F",
            zoneCategory = "教学楼",
            noiseZoneCode = "1",
            lightZoneCode = "E3",
            vibZoneCode = "RESIDENTIAL_EDU",
            mapX = 0.35,
            mapY = 0.38,
            description = "1 类声环境 · 科教区（物理性污染控制课程实验基准测点）",
            isPreset = true,
            createdAt = baseTimeMs
        ),
        MonitoringPointEntity(
            id = "library",
            name = "图书馆",
            zoneCategory = "图书馆",
            noiseZoneCode = "1",
            lightZoneCode = "E2",
            vibZoneCode = "RESIDENTIAL_EDU",
            mapX = 0.52,
            mapY = 0.34,
            description = "1 类声环境 · 核心静区阅览室周边",
            isPreset = true,
            createdAt = baseTimeMs + 1
        ),
        MonitoringPointEntity(
            id = "dorm-north",
            name = "学生宿舍北区",
            zoneCategory = "学生宿舍",
            noiseZoneCode = "1",
            lightZoneCode = "E3",
            vibZoneCode = "RESIDENTIAL_EDU",
            mapX = 0.26,
            mapY = 0.18,
            description = "1 类声环境 / E3 夜间干扰光重点关注区",
            isPreset = true,
            createdAt = baseTimeMs + 2
        ),
        MonitoringPointEntity(
            id = "playground",
            name = "中心田径场",
            zoneCategory = "操场",
            noiseZoneCode = "2",
            lightZoneCode = "E3",
            vibZoneCode = "MIXED_COMMERCIAL",
            mapX = 0.74,
            mapY = 0.44,
            description = "2 类声环境 · 户外体育活动与高杆照明区",
            isPreset = true,
            createdAt = baseTimeMs + 3
        ),
        MonitoringPointEntity(
            id = "canteen",
            name = "第一食堂",
            zoneCategory = "食堂",
            noiseZoneCode = "2",
            lightZoneCode = "E3",
            vibZoneCode = "MIXED_COMMERCIAL",
            mapX = 0.48,
            mapY = 0.56,
            description = "2 类声环境 · 高峰人流及排风热湿负荷区",
            isPreset = true,
            createdAt = baseTimeMs + 4
        ),
        MonitoringPointEntity(
            id = "main-gate",
            name = "校园东校门",
            zoneCategory = "校门",
            noiseZoneCode = "2",
            lightZoneCode = "E4",
            vibZoneCode = "ARTERIAL_ROAD",
            mapX = 0.90,
            mapY = 0.52,
            description = "校门出入口 · 车流与门禁LED照明交汇区",
            isPreset = true,
            createdAt = baseTimeMs + 5
        ),
        MonitoringPointEntity(
            id = "south-gate",
            name = "校园南门路段",
            zoneCategory = "道路",
            noiseZoneCode = "4a",
            lightZoneCode = "E4",
            vibZoneCode = "ARTERIAL_ROAD",
            mapX = 0.50,
            mapY = 0.90,
            description = "4a 类 · 交通干线两侧",
            isPreset = true,
            createdAt = baseTimeMs + 6
        ),
        MonitoringPointEntity(
            id = "construction-site",
            name = "新实验楼施工区",
            zoneCategory = "施工区域",
            noiseZoneCode = "3",
            lightZoneCode = "E4",
            vibZoneCode = "INDUSTRIAL",
            mapX = 0.80,
            mapY = 0.76,
            description = "施工区域 · 机械振动与高强度间歇噪声源",
            isPreset = true,
            createdAt = baseTimeMs + 7
        ),
        MonitoringPointEntity(
            id = "green-belt",
            name = "中心湿地绿地",
            zoneCategory = "绿化区域",
            noiseZoneCode = "0",
            lightZoneCode = "E1",
            vibZoneCode = "SPECIAL_RESIDENTIAL",
            mapX = 0.20,
            mapY = 0.64,
            description = "绿化区域 · 校园生态降噪缓冲带（0 类参考区）",
            isPreset = true,
            createdAt = baseTimeMs + 8
        ),
        MonitoringPointEntity(
            id = "substation",
            name = "配电室周边",
            zoneCategory = "教学楼",
            noiseZoneCode = "1",
            lightZoneCode = "E3",
            vibZoneCode = "RESIDENTIAL_EDU",
            mapX = 0.64,
            mapY = 0.68,
            description = "电磁与低频噪声重点点位",
            isPreset = true,
            createdAt = baseTimeMs + 9
        )
    )

/**
 * Baseline teaching SIMULATION readings (never DataSource.SENSOR) so campus IDW map
 * and summary views have deterministic initial data without falsifying real sensor logs.
 */
private fun baselineSimulationMeasurements(baseTimeMs: Long = SEED_BASE_TIMESTAMP_MS): List<MeasurementEntity> {
    val noiseValues = listOf(
        "lab-3f" to 48.2,
        "library" to 42.5,
        "dorm-north" to 46.8,
        "playground" to 58.4,
        "canteen" to 62.1,
        "main-gate" to 64.5,
        "south-gate" to 68.7,
        "construction-site" to 72.3,
        "green-belt" to 41.0,
        "substation" to 53.6
    )
    return noiseValues.mapIndexed { idx, (pointId, valueDb) ->
        MeasurementEntity(
            id = "sim_seed_noise_$pointId",
            sessionId = null,
            type = PollutionType.NOISE,
            metricSubType = "LAeq",
            frequencyBandHz = null,
            value = valueDb,
            unit = "dB(A)",
            timestamp = baseTimeMs + idx * 60_000L,
            source = DataSource.SIMULATION,
            calibrated = false,
            locationId = pointId,
            dayPeriod = DayPeriod.DAYTIME,
            isIndoor = null,
            season = null,
            isVerticalWindowPlane = null,
            isSuddenPeak = false
        )
    }
}
