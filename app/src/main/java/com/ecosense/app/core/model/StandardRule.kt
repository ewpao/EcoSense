package com.ecosense.app.core.model

data class StandardRule(
    val id: String,
    val standardName: String,
    val standardCode: String,
    val standardVersion: String,
    val sourceAuthority: String,
    val pollutionType: PollutionType,
    val applicableScene: String,
    val zoneCode: String,
    val metricName: String,
    val metricSubType: String,
    val unit: String,
    val limitMin: Double? = null,
    val limitMax: Double? = null,
    val limitFormula: String? = null,
    val dayPeriod: DayPeriod,
    val conditions: String
)
