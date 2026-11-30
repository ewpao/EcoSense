package com.ecosense.app.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType

@Entity(
    tableName = "monitoring_sessions",
    indices = [
        Index(value = ["pollutionType"]),
        Index(value = ["pointId"]),
        Index(value = ["startTime"]),
        Index(value = ["standardId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = MonitoringPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pointId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = StandardEntity::class,
            parentColumns = ["id"],
            childColumns = ["standardId"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class MonitoringSessionEntity(
    @PrimaryKey val id: String,
    val pollutionType: PollutionType,
    val source: DataSource,
    val pointId: String?,
    val startTime: Long,
    val endTime: Long,
    val durationSec: Int,
    val sampleRateHz: Int?,
    val unit: String,
    val minValue: Double,
    val maxValue: Double,
    val avgValue: Double,
    val rmsValue: Double?,
    val leqValue: Double?,
    val dominantFreqHz: Double?,
    val calibrated: Boolean,
    val calibrationOffset: Double,
    val clippingDetected: Boolean,
    val evaluationStatus: EvaluationStatus,
    val standardId: String?,
    val notes: String,
    @ColumnInfo(defaultValue = "''") val title: String = ""
) {
    fun toDomain(): MonitoringSession = MonitoringSession(
        id = id,
        pollutionType = pollutionType,
        source = source,
        pointId = pointId,
        startTime = startTime,
        endTime = endTime,
        durationSec = durationSec,
        sampleRateHz = sampleRateHz,
        unit = unit,
        minValue = minValue,
        maxValue = maxValue,
        avgValue = avgValue,
        rmsValue = rmsValue,
        leqValue = leqValue,
        dominantFreqHz = dominantFreqHz,
        calibrated = calibrated,
        calibrationOffset = calibrationOffset,
        clippingDetected = clippingDetected,
        evaluationStatus = evaluationStatus,
        standardId = standardId,
        notes = notes,
        title = title
    )

    companion object {
        fun fromDomain(session: MonitoringSession): MonitoringSessionEntity = MonitoringSessionEntity(
            id = session.id,
            pollutionType = session.pollutionType,
            source = session.source,
            pointId = session.pointId,
            startTime = session.startTime,
            endTime = session.endTime,
            durationSec = session.durationSec,
            sampleRateHz = session.sampleRateHz,
            unit = session.unit,
            minValue = session.minValue,
            maxValue = session.maxValue,
            avgValue = session.avgValue,
            rmsValue = session.rmsValue,
            leqValue = session.leqValue,
            dominantFreqHz = session.dominantFreqHz,
            calibrated = session.calibrated,
            calibrationOffset = session.calibrationOffset,
            clippingDetected = session.clippingDetected,
            evaluationStatus = session.evaluationStatus,
            standardId = session.standardId,
            notes = session.notes,
            title = session.title
        )
    }
}
