package com.ecosense.app.core.model

data class KnowledgeEntry(
    val id: String,
    val pollutionType: PollutionType,
    val title: String,
    val keywords: String,
    val scenarioTag: String,
    val sourceControl: String,
    val pathControl: String,
    val receiverProtection: String,
    val applicableConditions: String,
    val evaluationMethod: String,
    val standardRefs: String
)
