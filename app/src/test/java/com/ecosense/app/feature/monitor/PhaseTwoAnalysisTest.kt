package com.ecosense.app.feature.monitor

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringRecord
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.compareRecordValues
import com.ecosense.app.core.model.sampleStats
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseTwoAnalysisTest {
    @Test
    fun localDayUsesDstAndPagingKeepsTiesAndUnassignedSeparate() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, EcoSenseDatabase::class.java).build()
        try {
            val dao = db.monitoringSessionDao()
            val repository = MonitoringRepository(db, db.monitoringPointDao(), dao, db.measurementDao(), db.standardDao(),
                StandardsEvaluator(), context)
            val localDay = LocalDate.of(2024, 3, 10).toEpochDay()
            val zone = ZoneId.of("America/New_York")
            val filter = historySessionFilter(PollutionType.NOISE, null, localDay, localDay, zone)
            val start = requireNotNull(filter.fromMs)
            val end = requireNotNull(filter.toMs)
            assertThat(end - start + 1).isEqualTo(23 * 60 * 60 * 1000L)
            val point = MonitoringPoint("known", "固定测点", "", "", "", "", 0.0, 0.0, createdAt = start)
            db.monitoringPointDao().upsert(MonitoringPointEntity.fromDomain(point))
            val sessions = listOf(
                session("tie-a", end),
                session("tie-b", end),
                session("first", start),
                session("yesterday", start - 1),
                session("tomorrow", end + 1),
                session("assigned", end).copy(pointId = point.id),
                session("simulation", end).copy(source = DataSource.SIMULATION)
            )
            sessions.forEach { dao.upsert(MonitoringSessionEntity.fromDomain(it)) }
            val first = repository.getPagedSessions(filter, 2, 0, excludeSimulation = true)
            val second = repository.getPagedSessions(filter, 2, 2, excludeSimulation = true)
            assertThat(first.map { it.id }).containsExactly("tie-b", "tie-a").inOrder()
            assertThat(second.map { it.id }).containsExactly("first")
            assertThat(repository.getPagedSessions(filter.copy(pointId = point.id, unassignedOnly = false), 3, 0).map { it.id })
                .containsExactly("assigned")
            assertThat(repository.getPagedSessions(filter.copy(type = PollutionType.LIGHT), 3, 0)).isEmpty()
        } finally {
            db.close()
        }
    }

    @Test
    fun comparesArithmeticMeanAndLeqSeparatelyAndRequiresAllWeights() {
        val before = record("before", 70.0, 70.75, listOf(1.0, 3.0))
        val after = record("after", 50.0, 50.25, listOf(1.0, null))
        val beforeStats = before.sampleStats()
        assertThat(beforeStats.standardDeviation!!).isWithin(1e-8).of(1.0)
        assertThat(beforeStats.weightedMean!!).isWithin(1e-8).of(70.5)
        assertThat(after.sampleStats().weightedMean).isNull()
        val differences = requireNotNull(compareRecordValues(before, after))
        assertThat(differences.map { it.delta }).containsExactly(-20.0, -20.5).inOrder()
        assertThat(requireNotNull(compareRecordValues(after, before)).map { it.delta }).containsExactly(20.0, 20.5).inOrder()
        val otherMetric = after.copy(measurements = after.measurements.map { it.copy(metricSubType = "SPL_RAW", unit = "dB") },
            session = after.session.copy(unit = "dB"))
        assertThat(compareRecordValues(before, otherMetric)).isNull()
    }

    private fun session(id: String, start: Long) = MonitoringSession(id, PollutionType.NOISE, DataSource.MANUAL,
        null, start, start + 1, 1, unit = "dB(A)", minValue = 1.0, maxValue = 1.0, avgValue = 1.0)

    private fun record(id: String, mean: Double, leq: Double, durations: List<Double?>): MonitoringRecord {
        val session = session(id, 1L).copy(avgValue = mean, leqValue = leq)
        return MonitoringRecord(session, durations.mapIndexed { i, dt ->
            Measurement("$id-$i", PollutionType.NOISE, mean - 1 + 2 * i, "dB(A)", i.toLong(),
                DataSource.MANUAL, true, null, sessionId = id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME,
                isSessionSummary = false, sampleDurationSec = dt)
        })
    }
}
