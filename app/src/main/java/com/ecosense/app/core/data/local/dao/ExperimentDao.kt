package com.ecosense.app.core.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.ecosense.app.core.data.local.entity.ExperimentEntity
import com.ecosense.app.core.data.local.entity.ExperimentParameterEntity
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow

data class ExperimentWithParams(
    @Embedded val experiment: ExperimentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "experimentId"
    )
    val parameters: List<ExperimentParameterEntity>
) {
    fun toDomain(): Experiment = experiment.toDomain(
        parameters = parameters.map { it.toDomain() }
    )
}

@Dao
interface ExperimentDao {

    @Transaction
    @Query(
        """
        SELECT * FROM experiments
        WHERE (:type IS NULL OR pollutionType = :type)
        ORDER BY createdAt DESC
        """
    )
    fun observeWithParams(type: PollutionType? = null): Flow<List<ExperimentWithParams>>

    @Transaction
    @Query(
        """
        SELECT * FROM experiments
        WHERE (:type IS NULL OR pollutionType = :type)
          AND (:fromMs IS NULL OR createdAt >= :fromMs)
          AND (:toMs IS NULL OR createdAt <= :toMs)
        ORDER BY createdAt DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getPagedWithParams(
        type: PollutionType? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        limit: Int,
        offset: Int
    ): List<ExperimentWithParams>

    @Transaction
    @Query("SELECT * FROM experiments WHERE id = :id LIMIT 1")
    suspend fun getWithParamsById(id: String): ExperimentWithParams?

    @Query("SELECT COUNT(*) FROM experiments")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertExperiment(experiment: ExperimentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParameters(parameters: List<ExperimentParameterEntity>)

    @Query("DELETE FROM experiment_parameters WHERE experimentId = :experimentId")
    suspend fun deleteParametersByExperimentId(experimentId: String)

    @Query("DELETE FROM experiments WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE experiments SET title = :title WHERE id = :id")
    suspend fun rename(id: String, title: String): Int

    @Query("UPDATE experiments SET retestRecordId = :recordId WHERE id = :experimentId AND baselineRecordId = :baselineId")
    suspend fun updateRetest(experimentId: String, baselineId: String, recordId: String?): Int

    @Query("DELETE FROM experiments WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>): Int
}
