package com.ecosense.app.core.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ecosense.app.core.model.ExperimentParameter

@Entity(
    tableName = "experiment_parameters",
    indices = [Index(value = ["experimentId"])],
    foreignKeys = [
        ForeignKey(
            entity = ExperimentEntity::class,
            parentColumns = ["id"],
            childColumns = ["experimentId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ExperimentParameterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val experimentId: String,
    val paramKey: String,
    val paramLabel: String,
    val paramValue: Double,
    val unit: String
) {
    fun toDomain(): ExperimentParameter = ExperimentParameter(
        id = id,
        experimentId = experimentId,
        paramKey = paramKey,
        paramLabel = paramLabel,
        paramValue = paramValue,
        unit = unit
    )

    companion object {
        fun fromDomain(param: ExperimentParameter): ExperimentParameterEntity = ExperimentParameterEntity(
            id = param.id,
            experimentId = param.experimentId,
            paramKey = param.paramKey,
            paramLabel = param.paramLabel,
            paramValue = param.paramValue,
            unit = param.unit
        )
    }
}
