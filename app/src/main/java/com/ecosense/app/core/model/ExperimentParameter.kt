package com.ecosense.app.core.model

data class ExperimentParameter(
    val id: Long = 0L,
    val experimentId: String,
    val paramKey: String,
    val paramLabel: String,
    val paramValue: Double,
    val unit: String
)
