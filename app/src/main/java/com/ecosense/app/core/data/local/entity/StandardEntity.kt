package com.ecosense.app.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule

@Entity(
    tableName = "standards",
    indices = [Index(value = ["pollutionType"])]
)
data class StandardEntity(
    @PrimaryKey val id: String,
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
    val limitMin: Double?,
    val limitMax: Double?,
    val limitFormula: String?,
    val dayPeriod: DayPeriod,
    val conditions: String
) {
    fun toDomain(): StandardRule = StandardRule(
        id = id,
        standardName = standardName,
        standardCode = standardCode,
        standardVersion = standardVersion,
        sourceAuthority = sourceAuthority,
        pollutionType = pollutionType,
        applicableScene = applicableScene,
        zoneCode = zoneCode,
        metricName = metricName,
        metricSubType = metricSubType,
        unit = unit,
        limitMin = limitMin,
        limitMax = limitMax,
        limitFormula = limitFormula,
        dayPeriod = dayPeriod,
        conditions = conditions
    )

    companion object {
        fun fromDomain(rule: StandardRule): StandardEntity = StandardEntity(
            id = rule.id,
            standardName = rule.standardName,
            standardCode = rule.standardCode,
            standardVersion = rule.standardVersion,
            sourceAuthority = rule.sourceAuthority,
            pollutionType = rule.pollutionType,
            applicableScene = rule.applicableScene,
            zoneCode = rule.zoneCode,
            metricName = rule.metricName,
            metricSubType = rule.metricSubType,
            unit = rule.unit,
            limitMin = rule.limitMin,
            limitMax = rule.limitMax,
            limitFormula = rule.limitFormula,
            dayPeriod = rule.dayPeriod,
            conditions = rule.conditions
        )
    }
}
