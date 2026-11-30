package com.ecosense.app.core.model

data class Measurement(
    val id: String,
    val type: PollutionType,
    val value: Double,
    val unit: String,
    val timestamp: Long,
    val source: DataSource,
    val calibrated: Boolean,
    val locationId: String?,
    val sessionId: String? = null,
    val metricSubType: String = "",
    val frequencyBandHz: Double? = null,
    val dayPeriod: DayPeriod = DayPeriod.UNSPECIFIED,
    val isIndoor: Boolean? = null,
    val season: String? = null,
    val isVerticalWindowPlane: Boolean? = null,
    val isSuddenPeak: Boolean = false,
    val isSessionSummary: Boolean = true,
    val sampleDurationSec: Double? = null
)
