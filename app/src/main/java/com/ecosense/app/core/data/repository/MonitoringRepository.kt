package com.ecosense.app.core.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.dao.MeasurementDao
import com.ecosense.app.core.data.local.dao.MonitoringPointDao
import com.ecosense.app.core.data.local.dao.MonitoringSessionDao
import com.ecosense.app.core.data.local.dao.StandardDao
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.data.seed.InitialSeedData
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.savedLightZone
import com.ecosense.app.core.model.StandardRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class SessionFilter(
    val type: PollutionType? = null,
    val source: DataSource? = null,
    val pointId: String? = null,
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val unassignedOnly: Boolean = false
)

class MonitoringRepository(
    private val database: EcoSenseDatabase,
    private val pointDao: MonitoringPointDao,
    private val sessionDao: MonitoringSessionDao,
    private val measurementDao: MeasurementDao,
    private val standardDao: StandardDao,
    private val standardsEvaluator: StandardsEvaluator,
    private val appContext: Context
) {

    suspend fun ensureSeeded() {
        InitialSeedData.seedAll(database, appContext)
    }

    fun observePoints(): Flow<List<MonitoringPoint>> =
        pointDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun getAllPoints(): List<MonitoringPoint> {
        ensureSeeded()
        return pointDao.getAll().map { it.toDomain() }
    }

    suspend fun getPointById(id: String): MonitoringPoint? {
        ensureSeeded()
        return pointDao.getById(id)?.toDomain()
    }

    suspend fun upsertPoint(point: MonitoringPoint) {
        ensureSeeded()
        pointDao.upsert(MonitoringPointEntity.fromDomain(point))
    }

    suspend fun deletePoint(pointId: String) {
        ensureSeeded()
        pointDao.deleteById(pointId)
    }

    suspend fun setNoiseZone(pointId: String, code: String): Boolean =
        pointDao.updateNoiseZone(pointId, code) == 1

    suspend fun setLightZone(pointId: String, code: String): Boolean = pointDao.updateLightZone(pointId, code) == 1

    suspend fun renamePoint(pointId: String, name: String): Boolean = pointDao.renamePoint(pointId, name) == 1

    suspend fun updatePointPlacement(pointId: String, name: String, longitude: Double, latitude: Double): Boolean =
        pointDao.updatePointPlacement(pointId, name, longitude, latitude) == 1

    suspend fun renameRecord(id: String, title: String): Boolean = sessionDao.rename(id, title) == 1

    suspend fun loadRecords(ids: List<String>): List<MonitoringRecord> = database.withTransaction {
        ids.distinct().chunked(400).flatMap { batch ->
            val sessions = sessionDao.getRecordSessions(batch).associateBy { it.id }
            val rows = measurementDao.getForRecords(batch).groupBy { it.sessionId }
            batch.mapNotNull { id ->
                sessions[id]?.let { session ->
                    MonitoringRecord(session.toDomain(), rows[id].orEmpty().map(MeasurementEntity::toDomain))
                }
            }
        }
    }

    fun observeSessions(filter: SessionFilter = SessionFilter()): Flow<List<MonitoringSession>> =
        sessionDao.observeFiltered(
            type = filter.type,
            source = filter.source,
            pointId = filter.pointId,
            fromMs = filter.fromMs,
            toMs = filter.toMs,
            unassignedOnly = filter.unassignedOnly
        ).map { list -> list.map { it.toDomain() } }

    suspend fun getPagedSessions(
        filter: SessionFilter = SessionFilter(),
        limit: Int,
        offset: Int,
        excludeSimulation: Boolean = false
    ): List<MonitoringSession> {
        ensureSeeded()
        return sessionDao.getPagedFiltered(
            type = filter.type,
            source = filter.source,
            pointId = filter.pointId,
            fromMs = filter.fromMs,
            toMs = filter.toMs,
            limit = limit,
            offset = offset,
            unassignedOnly = filter.unassignedOnly,
            excludeSimulation = excludeSimulation
        ).map { it.toDomain() }
    }

    fun observeMeasurementsForPoint(
        pointId: String?,
        type: PollutionType? = null
    ): Flow<List<Measurement>> =
        measurementDao.observeForPointAndType(pointId, type)
            .map { list -> list.map { it.toDomain() } }

    suspend fun recentSampleValues(summary: Measurement, limit: Int): List<Double> {
        val sessionId = summary.sessionId ?: return emptyList()
        return measurementDao.getRecentSampleValues(
            sessionId, summary.unit, summary.metricSubType, summary.frequencyBandHz, limit
        ).asReversed()
    }

    suspend fun getPagedMeasurements(
        type: PollutionType? = null,
        source: DataSource? = null,
        pointId: String? = null,
        dayPeriod: DayPeriod? = null,
        fromMs: Long? = null,
        toMs: Long? = null,
        limit: Int,
        offset: Int
    ): List<Measurement> {
        ensureSeeded()
        return measurementDao.getPagedFiltered(
            type = type,
            source = source,
            locationId = pointId,
            dayPeriod = dayPeriod,
            fromMs = fromMs,
            toMs = toMs,
            limit = limit,
            offset = offset
        ).map { it.toDomain() }
    }

    suspend fun getLatestMeasurementsByTypeForMap(
        type: PollutionType,
        dayPeriod: DayPeriod? = null,
        fromMs: Long? = null,
        toMs: Long? = null
    ): List<Measurement> {
        ensureSeeded()
        return measurementDao.getLatestByPointForMap(
            type = type,
            dayPeriod = dayPeriod,
            fromMs = fromMs,
            toMs = toMs
        ).map { it.toDomain() }
    }

    suspend fun saveSessionWithMeasurements(
        session: MonitoringSession,
        measurements: List<Measurement>
    ) {
        saveRecords(listOf(MonitoringRecord(session, measurements)))
    }

    suspend fun saveRecords(records: List<MonitoringRecord>, requireLocationId: String? = null) {
        ensureSeeded()
        database.withTransaction {
            if (requireLocationId != null) {
                require(pointDao.getById(requireLocationId) != null) { "导入时选择的地点已删除" }
            }
            for ((session, measurements) in records) {
                sessionDao.upsert(MonitoringSessionEntity.fromDomain(session))
                if (measurements.isNotEmpty()) {
                    measurementDao.upsertAll(measurements.map(MeasurementEntity::fromDomain))
                }
            }
        }
    }

    suspend fun saveMeasurement(measurement: Measurement) {
        ensureSeeded()
        measurementDao.upsert(MeasurementEntity.fromDomain(measurement))
    }

    suspend fun deleteSession(sessionId: String) {
        ensureSeeded()
        sessionDao.deleteById(sessionId)
    }

    suspend fun deleteSessions(sessionIds: Set<String>): Int {
        ensureSeeded()
        // Keep statements within SQLite's parameter limit and commit the whole selection together.
        return database.withTransaction {
            sessionIds.chunked(500).sumOf { sessionDao.deleteByIds(it) }
        }
    }

    suspend fun getStandards(type: PollutionType? = null): List<StandardRule> {
        ensureSeeded()
        val entities = if (type == null) standardDao.getAll() else standardDao.getByType(type)
        return entities.map { it.toDomain() }
    }

    suspend fun evaluateMeasurement(
        measurement: Measurement,
        point: MonitoringPoint?,
        session: MonitoringSession? = null
    ): EvaluationResult {
        val rules = getStandards(measurement.type)
        return standardsEvaluator.evaluate(measurement, point, rules,
            session?.savedLightZone() ?: point?.lightZoneCode)
    }
}
