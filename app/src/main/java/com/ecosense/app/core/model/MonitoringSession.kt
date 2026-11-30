package com.ecosense.app.core.model

data class MonitoringSession(
    val id: String,
    val pollutionType: PollutionType,
    val source: DataSource,
    val pointId: String?,
    val startTime: Long,
    val endTime: Long,
    val durationSec: Int,
    val sampleRateHz: Int? = null,
    val unit: String,
    val minValue: Double,
    val maxValue: Double,
    val avgValue: Double,
    val rmsValue: Double? = null,
    val leqValue: Double? = null,
    val dominantFreqHz: Double? = null,
    val calibrated: Boolean = false,
    val calibrationOffset: Double = 0.0,
    val clippingDetected: Boolean = false,
    val evaluationStatus: EvaluationStatus = EvaluationStatus.UNABLE_TO_EVALUATE,
    val standardId: String? = null,
    val notes: String = "",
    val title: String = ""
)
