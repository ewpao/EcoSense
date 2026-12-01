package com.ecosense.app.core.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.dao.ExperimentDao
import com.ecosense.app.core.data.local.entity.ExperimentEntity
import com.ecosense.app.core.data.local.entity.ExperimentParameterEntity
import com.ecosense.app.core.data.seed.InitialSeedData
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ExperimentRepository(
    private val database: EcoSenseDatabase,
    private val experimentDao: ExperimentDao,
    private val appContext: Context
) {

    suspend fun ensureSeeded() {
        InitialSeedData.seedAll(database, appContext)
    }

    fun observeExperiments(type: PollutionType? = null): Flow<List<Experiment>> =
        experimentDao.observeWithParams(type).map { list -> list.map { it.toDomain() } }

    suspend fun getPagedExperiments(
        type: PollutionType? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        limit: Int,
        offset: Int
    ): List<Experiment> {
        ensureSeeded()
        return experimentDao.getPagedWithParams(
            type = type,
            fromMs = fromMs,
            toMs = toMs,
            limit = limit,
            offset = offset
        ).map { it.toDomain() }
    }

    suspend fun getExperimentById(id: String): Experiment? {
        ensureSeeded()
        return experimentDao.getWithParamsById(id)?.toDomain()
    }

    suspend fun saveExperiment(experiment: Experiment) {
        ensureSeeded()
        database.withTransaction {
            val pointId = experiment.pointId?.takeIf { database.monitoringPointDao().getById(it) != null }
            experimentDao.upsertExperiment(ExperimentEntity.fromDomain(experiment.copy(pointId = pointId)))
            experimentDao.deleteParametersByExperimentId(experiment.id)
            if (experiment.parameters.isNotEmpty()) {
                val paramEntities = experiment.parameters.map {
                    ExperimentParameterEntity.fromDomain(it.copy(id = 0L, experimentId = experiment.id))
                }
                experimentDao.insertParameters(paramEntities)
            }
        }
    }

    suspend fun deleteExperiment(id: String) {
        ensureSeeded()
        experimentDao.deleteById(id)
    }

    suspend fun renameExperiment(id: String, title: String): Boolean = experimentDao.rename(id, title) > 0

    suspend fun linkRetest(experimentId: String, baselineId: String, retestId: String?): Boolean = database.withTransaction {
        val plan = experimentDao.getWithParamsById(experimentId)?.experiment ?: return@withTransaction false
        val sessions = database.monitoringSessionDao()
        val baseline = sessions.getById(baselineId) ?: return@withTransaction false
        if (baseline.pointId != plan.pointId || baseline.pollutionType != plan.pollutionType) return@withTransaction false
        if (retestId != null) {
            val retest = sessions.getById(retestId) ?: return@withTransaction false
            if (retest.id == baselineId || retest.pointId != baseline.pointId || retest.pollutionType != baseline.pollutionType ||
                retest.unit != baseline.unit || retest.source == DataSource.SIMULATION) return@withTransaction false
        }
        experimentDao.updateRetest(experimentId, baselineId, retestId) == 1
    }

    suspend fun deleteExperiments(ids: Set<String>): Int = database.withTransaction {
        ids.chunked(500).sumOf { experimentDao.deleteByIds(it) }
    }
}
