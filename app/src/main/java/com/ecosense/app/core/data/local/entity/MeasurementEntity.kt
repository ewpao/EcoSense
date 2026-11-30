package com.ecosense.app.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.PollutionType

@Entity(
    tableName = "measurements",
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["type"]),
        Index(value = ["timestamp"]),
        Index(value = ["locationId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = MonitoringSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MonitoringPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["locationId"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class MeasurementEntity(
    @PrimaryKey val id: String,
    val sessionId: String?,
    val type: PollutionType,
    val metricSubType: String,
    val frequencyBandHz: Double?,
    val value: Double,
    val unit: String,
    val timestamp: Long,
    val source: DataSource,
    val calibrated: Boolean,
    val locationId: String?,
    val dayPeriod: DayPeriod,
    val isIndoor: Boolean?,
    val season: String?,
    val isVerticalWindowPlane: Boolean?,
    val isSuddenPeak: Boolean,
    @ColumnInfo(defaultValue = "1") val isSessionSummary: Boolean = true,
    val sampleDurationSec: Double? = null
) {
    fun toDomain(): Measurement = Measurement(
        id = id,
        type = type,
        value = value,
        unit = unit,
        timestamp = timestamp,
        source = source,
        calibrated = calibrated,
        locationId = locationId,
        sessionId = sessionId,
        metricSubType = metricSubType,
        frequencyBandHz = frequencyBandHz,
        dayPeriod = dayPeriod,
        isIndoor = isIndoor,
        season = season,
        isVerticalWindowPlane = isVerticalWindowPlane,
        isSuddenPeak = isSuddenPeak,
        isSessionSummary = isSessionSummary,
        sampleDurationSec = sampleDurationSec
    )

    companion object {
        fun fromDomain(measurement: Measurement): MeasurementEntity = MeasurementEntity(
            id = measurement.id,
            sessionId = measurement.sessionId,
            type = measurement.type,
            metricSubType = measurement.metricSubType,
            frequencyBandHz = measurement.frequencyBandHz,
            value = measurement.value,
            unit = measurement.unit,
            timestamp = measurement.timestamp,
            source = measurement.source,
            calibrated = measurement.calibrated,
            locationId = measurement.locationId,
            dayPeriod = measurement.dayPeriod,
            isIndoor = measurement.isIndoor,
            season = measurement.season,
            isVerticalWindowPlane = measurement.isVerticalWindowPlane,
            isSuddenPeak = measurement.isSuddenPeak,
            isSessionSummary = measurement.isSessionSummary,
            sampleDurationSec = measurement.sampleDurationSec
        )
    }
}
