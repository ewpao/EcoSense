package com.ecosense.app.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.insertLegacyTeachingLocations
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.entity.ExperimentEntity
import com.ecosense.app.core.data.local.entity.ExperimentParameterEntity
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.repository.ExperimentRepository
import com.ecosense.app.core.data.repository.MonitoringRepository
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.data.seed.InitialSeedData
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EcoSenseDatabasePersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun freshDatabase_seedsStandardsAndKnowledgeWithNoLocationsOrReadings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "seed_test.db")
        val db = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()

        try {
            InitialSeedData.seedAll(db, context)

            assertEquals(0, db.monitoringPointDao().count())
            assertEquals(0, db.measurementDao().count())

            val standards = db.standardDao().getAll()
            assertTrue("Expected >= 90 standards, got ${standards.size}", standards.size >= 90)

            val kb = db.knowledgeDao().getAll()
            assertTrue(kb.size >= 5)
            assertEquals(PollutionType.entries.toSet(), kb.map { it.pollutionType }.toSet())

        } finally {
            db.close()
        }
    }

    @Test
    fun writeCloseReopen_preservesMonitoringAndExperimentRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "persist_test.db")

        val db1 = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            InitialSeedData.seedAll(db1, context)

            db1.monitoringPointDao().upsert(
                MonitoringPointEntity(
                    id = "custom-point-1",
                    name = "自定义测点A",
                    zoneCategory = "教学楼",
                    noiseZoneCode = "1",
                    lightZoneCode = "E3",
                    vibZoneCode = "RESIDENTIAL_EDU",
                    mapX = 0.42,
                    mapY = 0.61,
                    description = "持久化测试",
                    isPreset = false,
                    createdAt = 1000L
                )
            )
            db1.monitoringSessionDao().upsert(
                MonitoringSessionEntity(
                    id = "sess-1",
                    pollutionType = PollutionType.NOISE,
                    source = DataSource.MANUAL,
                    pointId = "custom-point-1",
                    startTime = 2000L,
                    endTime = 32000L,
                    durationSec = 30,
                    sampleRateHz = 44100,
                    unit = "dB(A)",
                    minValue = 48.0,
                    maxValue = 54.0,
                    avgValue = 51.0,
                    rmsValue = 0.01,
                    leqValue = 51.5,
                    dominantFreqHz = null,
                    calibrated = true,
                    calibrationOffset = 92.0,
                    clippingDetected = false,
                    evaluationStatus = EvaluationStatus.WARNING,
                    standardId = "GB3096-2008_1_DAY",
                    notes = "手工校准记录"
                )
            )
            db1.measurementDao().upsert(
                MeasurementEntity(
                    id = "meas-1",
                    sessionId = "sess-1",
                    type = PollutionType.NOISE,
                    metricSubType = "LAeq",
                    frequencyBandHz = null,
                    value = 51.5,
                    unit = "dB(A)",
                    timestamp = 32000L,
                    source = DataSource.MANUAL,
                    calibrated = true,
                    locationId = "custom-point-1",
                    dayPeriod = DayPeriod.DAYTIME,
                    isIndoor = null,
                    season = null,
                    isVerticalWindowPlane = null,
                    isSuddenPeak = false
                )
            )
            db1.experimentDao().upsertExperiment(
                ExperimentEntity(
                    id = "exp-1",
                    pollutionType = PollutionType.NOISE,
                    title = "声屏障降噪实验",
                    modelName = "FreeFieldPointSource",
                    beforeValue = 65.0,
                    afterValue = 55.0,
                    deltaValue = -10.0,
                    unit = "dB",
                    summaryText = "85 dB @ 1m -> 10m + 10dB IL = 55 dB",
                    assumptionsNote = "自由声场假设",
                    createdAt = 50000L
                )
            )
            db1.experimentDao().insertParameters(
                listOf(
                    ExperimentParameterEntity(0L, "exp-1", "L0", "参考声级", 85.0, "dB"),
                    ExperimentParameterEntity(0L, "exp-1", "r", "接收距离", 10.0, "m"),
                    ExperimentParameterEntity(0L, "exp-1", "IL", "插入损失", 10.0, "dB")
                )
            )
        } finally {
            db1.close()
        }

        // Reopen exact same SQLite file to verify durable persistence
        val db2 = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val loadedPoint = db2.monitoringPointDao().getById("custom-point-1")
            assertNotNull(loadedPoint)
            assertEquals("自定义测点A", loadedPoint!!.name)

            val loadedSession = db2.monitoringSessionDao().getById("sess-1")
            assertNotNull(loadedSession)
            assertEquals(51.5, loadedSession!!.leqValue!!, 1e-6)
            assertEquals(DataSource.MANUAL, loadedSession.source)

            val loadedMeasurements = db2.measurementDao().getPagedFiltered(
                type = PollutionType.NOISE,
                source = DataSource.MANUAL,
                locationId = "custom-point-1",
                limit = 10,
                offset = 0
            )
            assertEquals(1, loadedMeasurements.size)
            assertEquals("meas-1", loadedMeasurements[0].id)

            val loadedExp = db2.experimentDao().getWithParamsById("exp-1")
            assertNotNull(loadedExp)
            assertEquals(55.0, loadedExp!!.experiment.afterValue, 1e-6)
            assertEquals(3, loadedExp.parameters.size)
        } finally {
            db2.close()
        }
    }

    @Test
    fun repositoriesAndDataStore_roundTripPagingFilteringAndSettings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "repo_test.db")
        val db = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .addMigrations(EcoSenseDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val monitoringRepo = MonitoringRepository(
                database = db,
                pointDao = db.monitoringPointDao(),
                sessionDao = db.monitoringSessionDao(),
                measurementDao = db.measurementDao(),
                standardDao = db.standardDao(),
                standardsEvaluator = StandardsEvaluator(),
                appContext = context
            )
            val expRepo = ExperimentRepository(
                database = db,
                experimentDao = db.experimentDao(),
                appContext = context
            )

            db.insertLegacyTeachingLocations()
            val session = MonitoringSession(
                id = "repo-sess-1",
                pollutionType = PollutionType.NOISE,
                source = DataSource.MANUAL,
                pointId = "lab-3f",
                startTime = 10_000L,
                endTime = 40_000L,
                durationSec = 30,
                unit = "dB(A)",
                minValue = 45.0,
                maxValue = 50.0,
                avgValue = 47.5,
                leqValue = 48.0,
                calibrated = true
            )
            val meas = Measurement(
                id = "repo-meas-1",
                type = PollutionType.NOISE,
                value = 48.0,
                unit = "dB(A)",
                timestamp = 40_000L,
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = "lab-3f",
                sessionId = "repo-sess-1",
                metricSubType = "LAeq",
                dayPeriod = DayPeriod.DAYTIME
            )
            monitoringRepo.saveSessionWithMeasurements(session, listOf(meas))

            val labPoint = monitoringRepo.getPointById("lab-3f")
            assertNotNull(labPoint)
            val eval = monitoringRepo.evaluateMeasurement(meas, labPoint)
            assertEquals(EvaluationStatus.WARNING, eval.status) // 48 >= 0.85*55=46.75

            val page1 = monitoringRepo.getPagedMeasurements(
                type = PollutionType.NOISE,
                limit = 5,
                offset = 0
            )
            val page2 = monitoringRepo.getPagedMeasurements(
                type = PollutionType.NOISE,
                limit = 5,
                offset = 5
            )
            assertEquals(5, page1.size)
            assertEquals(5, page2.size)
            assertTrue((page1.map { it.id } intersect page2.map { it.id }.toSet()).isEmpty())

            val exp = Experiment(
                id = "repo-exp-1",
                pollutionType = PollutionType.NOISE,
                title = "噪声实验",
                modelName = "NoiseControlModel",
                beforeValue = 65.0,
                afterValue = 55.0,
                deltaValue = -10.0,
                unit = "dB",
                summaryText = "65->55",
                assumptionsNote = "自由场",
                createdAt = 60_000L,
                parameters = listOf(
                    ExperimentParameter(0L, "repo-exp-1", "L0", "参考声级", 85.0, "dB")
                )
            )
            expRepo.saveExperiment(exp)
            val loadedExp = expRepo.getExperimentById("repo-exp-1")
            assertNotNull(loadedExp)
            assertEquals(1, loadedExp!!.parameters.size)

            val dataStore = SettingsDataStore(context)
            dataStore.setThemeMode("dark")
            dataStore.setActiveSiteId("south-gate")
            dataStore.setNoiseCalibration(95.5, true)
            dataStore.setNoiseAWeighting(false)
            dataStore.setSamplingDefaults(48000, 60)
            dataStore.setThresholds(60.0, 10.0)
            dataStore.setIdwSettings(2.5, false, 0.8f)

            val settings = dataStore.settingsFlow.first()
            assertEquals("dark", settings.themeMode)
            assertEquals("south-gate", settings.activeSiteId)
            assertEquals(95.5, settings.noiseCalibrationOffsetDb, 1e-6)
            assertEquals(true, settings.noiseIsCalibrated)
            assertEquals(false, settings.noiseAWeightingEnabled)
            assertEquals(48000, settings.defaultSampleRateHz)
            assertEquals(60, settings.defaultMeasureDurationSec)
            assertEquals(60.0, settings.noiseWarningThresholdDb, 1e-6)
            assertEquals(10.0, settings.lightWarningThresholdLx, 1e-6)
            assertEquals(2.5, settings.idwPowerP, 1e-6)
            assertEquals(false, settings.idwNoiseEnergyMode)
            assertEquals(0.8f, settings.heatmapAlpha, 1e-6f)
        } finally {
            db.close()
        }
    }

    @Test
    fun deleteAllPointsAndMeasurements_persistsAcrossReopenWithoutReseedingDeletedRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "delete_persist_test.db")

        val db1 = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val repo1 = MonitoringRepository(
                database = db1,
                pointDao = db1.monitoringPointDao(),
                sessionDao = db1.monitoringSessionDao(),
                measurementDao = db1.measurementDao(),
                standardDao = db1.standardDao(),
                standardsEvaluator = StandardsEvaluator(),
                appContext = context
            )
            db1.insertLegacyTeachingLocations()
            val initialPoints = repo1.getAllPoints()
            assertEquals(10, initialPoints.size)
            val initialMeasurements = repo1.getPagedMeasurements(limit = 50, offset = 0)
            assertEquals(10, initialMeasurements.size)

            for (point in initialPoints) {
                repo1.deletePoint(point.id)
            }
            for (measurement in initialMeasurements) {
                db1.measurementDao().deleteById(measurement.id)
            }

            assertEquals(0, db1.monitoringPointDao().count())
            assertEquals(0, db1.measurementDao().count())
        } finally {
            db1.close()
        }

        val db2 = Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val repo2 = MonitoringRepository(
                database = db2,
                pointDao = db2.monitoringPointDao(),
                sessionDao = db2.monitoringSessionDao(),
                measurementDao = db2.measurementDao(),
                standardDao = db2.standardDao(),
                standardsEvaluator = StandardsEvaluator(),
                appContext = context
            )
            // Trigger ensureSeeded() via repository queries and direct InitialSeedData.seedAll
            InitialSeedData.seedAll(db2, context)
            assertEquals(0, repo2.getAllPoints().size)
            assertEquals(0, repo2.getPagedMeasurements(limit = 50, offset = 0).size)
            assertTrue(repo2.getStandards().size >= 90)
            assertTrue(db2.knowledgeDao().count() >= 5)
        } finally {
            db2.close()
        }
    }
}
