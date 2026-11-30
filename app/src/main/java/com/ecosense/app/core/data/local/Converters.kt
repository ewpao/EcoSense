package com.ecosense.app.core.data.local

import androidx.room.TypeConverter
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.PollutionType

class Converters {

    @TypeConverter
    fun fromPollutionType(value: PollutionType): String = value.name

    @TypeConverter
    fun toPollutionType(value: String): PollutionType = PollutionType.valueOf(value)

    @TypeConverter
    fun fromDataSource(value: DataSource): String = value.name

    @TypeConverter
    fun toDataSource(value: String): DataSource = DataSource.valueOf(value)

    @TypeConverter
    fun fromDayPeriod(value: DayPeriod): String = value.name

    @TypeConverter
    fun toDayPeriod(value: String): DayPeriod = DayPeriod.valueOf(value)

    @TypeConverter
    fun fromEvaluationStatus(value: EvaluationStatus): String = value.name

    @TypeConverter
    fun toEvaluationStatus(value: String): EvaluationStatus = EvaluationStatus.valueOf(value)
}
