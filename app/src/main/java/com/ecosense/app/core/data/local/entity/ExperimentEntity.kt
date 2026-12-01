package com.ecosense.app.core.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.PollutionType

@Entity(
    tableName = "experiments",
    indices = [
        Index(value = ["pollutionType"]),
        Index(value = ["createdAt"]),
        Index(value = ["pointId"]),
        Index(value = ["baselineRecordId"]),
        Index(value = ["retestRecordId"])
    ],
    foreignKeys = [
        ForeignKey(entity = MonitoringPointEntity::class, parentColumns = ["id"], childColumns = ["pointId"],
            onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = MonitoringSessionEntity::class, parentColumns = ["id"], childColumns = ["baselineRecordId"],
            onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = MonitoringSessionEntity::class, parentColumns = ["id"], childColumns = ["retestRecordId"],
            onDelete = ForeignKey.SET_NULL)
    ]
)
data class ExperimentEntity(
    @PrimaryKey val id: String,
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
    val pointId: String? = null,
    val baselineRecordId: String? = null,
    val retestRecordId: String? = null
) {
    fun toDomain(parameters: List<ExperimentParameter> = emptyList()): Experiment = Experiment(
        id = id,
        pollutionType = pollutionType,
        title = title,
        modelName = modelName,
        beforeValue = beforeValue,
        afterValue = afterValue,
        deltaValue = deltaValue,
        unit = unit,
        summaryText = summaryText,
        assumptionsNote = assumptionsNote,
        createdAt = createdAt,
        parameters = parameters,
        pointId = pointId,
        baselineRecordId = baselineRecordId,
        retestRecordId = retestRecordId
    )

    companion object {
        fun fromDomain(experiment: Experiment): ExperimentEntity = ExperimentEntity(
            id = experiment.id,
            pollutionType = experiment.pollutionType,
            title = experiment.title,
            modelName = experiment.modelName,
            beforeValue = experiment.beforeValue,
            afterValue = experiment.afterValue,
            deltaValue = experiment.deltaValue,
            unit = experiment.unit,
            summaryText = experiment.summaryText,
            assumptionsNote = experiment.assumptionsNote,
            createdAt = experiment.createdAt,
            pointId = experiment.pointId,
            baselineRecordId = experiment.baselineRecordId,
            retestRecordId = experiment.retestRecordId
        )
    }
}
