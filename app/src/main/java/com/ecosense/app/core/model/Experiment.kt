package com.ecosense.app.core.model

data class Experiment(
    val id: String,
    val pollutionType: PollutionType,
    val title: String,
    val modelName: String,
    val beforeValue: Double,
    val afterValue: Double,
    val deltaValue: Double,
    val unit: String,
    val summaryText: String,
    val assumptionsNote: String,
    val createdAt: Long,
    val parameters: List<ExperimentParameter> = emptyList(),
    val pointId: String? = null,
    val baselineRecordId: String? = null,
    val retestRecordId: String? = null
)
