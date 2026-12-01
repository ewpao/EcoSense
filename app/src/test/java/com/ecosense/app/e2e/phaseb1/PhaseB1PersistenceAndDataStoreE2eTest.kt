package com.ecosense.app.e2e.phaseb1

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.insertLegacyTeachingLocations
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.data.local.entity.ExperimentEntity
import com.ecosense.app.core.data.local.entity.ExperimentParameterEntity
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.data.preferences.SettingsDataStore
import com.ecosense.app.core.data.preferences.UserSettings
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
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.e2e.phaseb1.oracles.OfflineAuditOracle
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B-1 E2E Suite for F09 — Room 7-Table Persistence & DataStore Preferences:
 * Covers T1-F09-01..05 (AC-App1) and T2-F09-02..05.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseB1PersistenceAndDataStoreE2eTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveProjectRoot(): File {
        val start = File(System.getProperty("user.dir") ?: ".")
        return generateSequence(start.absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").exists() }
            ?: error("Unable to locate project root (settings.gradle.kts) from ${start.absolutePath}")
    }

    private fun openFileDb(context: Context, name: String): EcoSenseDatabase {
        val dbFile = File(tempFolder.root, name)
        return Room.databaseBuilder(context, EcoSenseDatabase::class.java, dbFile.absolutePath)
            .addMigrations(EcoSenseDatabase.MIGRATION_1_2, EcoSenseDatabase.MIGRATION_2_3, EcoSenseDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun t1_f09_01_acApp1_fileBackedRoomWriteCloseReopenPreservesAllRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "b1_persist_reopen.db"

        val db1 = openFileDb(context, dbName)
        try {
            val monitoringRepo = MonitoringRepository(
                database = db1,
                pointDao = db1.monitoringPointDao(),
                sessionDao = db1.monitoringSessionDao(),
                measurementDao = db1.measurementDao(),
                standardDao = db1.standardDao(),
                standardsEvaluator = StandardsEvaluator(),
                appContext = context
            )
            val expRepo = ExperimentRepository(
                database = db1,
                experimentDao = db1.experimentDao(),
                appContext = context
            )

            val customPoint = MonitoringPoint(
                id = "b1-point-1",
                name = "物理楼东侧测点",
                zoneCategory = "教学楼",
                noiseZoneCode = "1",
                lightZoneCode = "E3",
                vibZoneCode = "RESIDENTIAL_EDU",
                mapX = 0.44,
                mapY = 0.52,
                description = "E2E 持久化测试点",
                isPreset = false,
                createdAt = 10_000L
            )
            monitoringRepo.upsertPoint(customPoint)

            val session = MonitoringSession(
                id = "b1-sess-1",
                pollutionType = PollutionType.NOISE,
                source = DataSource.MANUAL,
                pointId = customPoint.id,
                startTime = 20_000L,
                endTime = 50_000L,
                durationSec = 30,
                sampleRateHz = 44100,
                unit = "dB(A)",
                minValue = 45.2,
                maxValue = 51.8,
                avgValue = 48.5,
                rmsValue = 0.012,
                leqValue = 49.1,
                calibrated = true,
                calibrationOffset = 94.0,
                evaluationStatus = EvaluationStatus.WARNING,
                standardId = "GB3096-2008_1_DAY",
                notes = "课程实测"
            )
            val m1 = Measurement(
                id = "b1-m1",
                type = PollutionType.NOISE,
                value = 48.5,
                unit = "dB(A)",
                timestamp = 35_000L,
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = customPoint.id,
                sessionId = session.id,
                metricSubType = "LAeq",
                dayPeriod = DayPeriod.DAYTIME
            )
            val m2 = Measurement(
                id = "b1-m2",
                type = PollutionType.NOISE,
                value = 49.1,
                unit = "dB(A)",
                timestamp = 50_000L,
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = customPoint.id,
                sessionId = session.id,
                metricSubType = "LAeq",
                dayPeriod = DayPeriod.DAYTIME
            )
            monitoringRepo.saveSessionWithMeasurements(session, listOf(m1, m2))

            val exp = Experiment(
                id = "b1-exp-1",
                pollutionType = PollutionType.NOISE,
                title = "教学楼声屏障对比",
                modelName = "NoiseControlModel",
                beforeValue = 65.0,
                afterValue = 55.0,
                deltaValue = -10.0,
                unit = "dB",
                summaryText = "85 dB @ 1m -> 10m + 10 dB IL = 55 dB",
                assumptionsNote = "自由场点声源假设",
                createdAt = 60_000L,
                parameters = listOf(
                    ExperimentParameter(0L, "b1-exp-1", "L0", "参考声级", 85.0, "dB"),
                    ExperimentParameter(0L, "b1-exp-1", "r", "接收距离", 10.0, "m"),
                    ExperimentParameter(0L, "b1-exp-1", "IL", "插入损失", 10.0, "dB")
                )
            )
            expRepo.saveExperiment(exp)
        } finally {
            db1.close()
        }

        val db2 = openFileDb(context, dbName)
        try {
            val loadedPoint = db2.monitoringPointDao().getById("b1-point-1")
            assertNotNull(loadedPoint)
            assertEquals("物理楼东侧测点", loadedPoint!!.name)

            val loadedSession = db2.monitoringSessionDao().getById("b1-sess-1")
            assertNotNull(loadedSession)
            assertEquals(49.1, loadedSession!!.leqValue!!, 1e-6)
            assertEquals(20_000L, loadedSession.startTime)

            val sessionMeasurements = db2.measurementDao().getBySessionId("b1-sess-1")
            assertEquals(2, sessionMeasurements.size)
            assertEquals(listOf("b1-m1", "b1-m2"), sessionMeasurements.map { it.id })
            assertEquals(listOf(35_000L, 50_000L), sessionMeasurements.map { it.timestamp })

            val loadedExp = db2.experimentDao().getWithParamsById("b1-exp-1")
            assertNotNull(loadedExp)
            assertEquals("教学楼声屏障对比", loadedExp!!.experiment.title)
            assertEquals(55.0, loadedExp.experiment.afterValue, 1e-6)
            assertEquals(3, loadedExp.parameters.size)
        } finally {
            db2.close()
        }
    }

    @Test
    fun t1_f09_02_sqliteMasterHasSevenTablesNoBlobsAndSeededStandardsAndKnowledge() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "b1_schema_audit.db")
        try {
            InitialSeedData.seedAll(db, context)
            db.insertLegacyTeachingLocations()
            OfflineAuditOracle.assertSevenTablesExistAndNoBlobColumns(db)
            OfflineAuditOracle.assertBaselineSeedDataProvenance(db)
            OfflineAuditOracle.assertNoRawPcmSampleFlood(db)

            assertEquals(94, db.standardDao().count())
            assertEquals(5, db.knowledgeDao().count())
            assertEquals(10, db.monitoringPointDao().count())
        } finally {
            db.close()
        }
    }

    @Test
    fun t1_f09_03_and_t2_f09_03_measurementFilteringAndDeterministicPaging() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "b1_paging.db")
        try {
            InitialSeedData.seedAll(db, context)

            db.insertLegacyTeachingLocations()

            // Insert 15 synthetic records: 10 NOISE (in [1000..10000] & [20000..21000]), 3 LIGHT, 2 THERMAL
            val extra = (1..10).map { i ->
                MeasurementEntity(
                    id = "pg-noise-$i",
                    sessionId = null,
                    type = PollutionType.NOISE,
                    metricSubType = "LAeq",
                    frequencyBandHz = null,
                    value = 45.0 + i,
                    unit = "dB(A)",
                    timestamp = if (i <= 8) 1_000L * i else 20_000L + i,
                    source = DataSource.MANUAL,
                    calibrated = true,
                    locationId = "lab-3f",
                    dayPeriod = DayPeriod.DAYTIME,
                    isIndoor = null,
                    season = null,
                    isVerticalWindowPlane = null,
                    isSuddenPeak = false
                )
            } + (1..3).map { i ->
                MeasurementEntity(
                    id = "pg-light-$i",
                    sessionId = null,
                    type = PollutionType.LIGHT,
                    metricSubType = "ILLUMINANCE_V",
                    frequencyBandHz = null,
                    value = 5.0 + i,
                    unit = "lx",
                    timestamp = 1_500L * i,
                    source = DataSource.MANUAL,
                    calibrated = true,
                    locationId = "lab-3f",
                    dayPeriod = DayPeriod.PRE_CURFEW,
                    isIndoor = null,
                    season = null,
                    isVerticalWindowPlane = true,
                    isSuddenPeak = false
                )
            } + (1..2).map { i ->
                MeasurementEntity(
                    id = "pg-thermal-$i",
                    sessionId = null,
                    type = PollutionType.THERMAL,
                    metricSubType = "AMBIENT_TEMP_INDOOR",
                    frequencyBandHz = null,
                    value = 23.0 + i,
                    unit = "℃",
                    timestamp = 2_500L * i,
                    source = DataSource.MANUAL,
                    calibrated = true,
                    locationId = "lab-3f",
                    dayPeriod = DayPeriod.UNSPECIFIED,
                    isIndoor = true,
                    season = "SUMMER",
                    isVerticalWindowPlane = null,
                    isSuddenPeak = false
                )
            }
            db.measurementDao().upsertAll(extra)

            val page1 = db.measurementDao().getPagedFiltered(
                type = PollutionType.NOISE,
                fromMs = 1_000L,
                toMs = 8_000L,
                limit = 5,
                offset = 0
            )
            val page2 = db.measurementDao().getPagedFiltered(
                type = PollutionType.NOISE,
                fromMs = 1_000L,
                toMs = 8_000L,
                limit = 5,
                offset = 5
            )
            assertEquals(5, page1.size)
            assertEquals(3, page2.size)
            assertEquals(
                listOf("pg-noise-8", "pg-noise-7", "pg-noise-6", "pg-noise-5", "pg-noise-4"),
                page1.map { it.id }
            )
            assertEquals(
                listOf("pg-noise-3", "pg-noise-2", "pg-noise-1"),
                page2.map { it.id }
            )
            assertTrue((page1.map { it.id }.toSet() intersect page2.map { it.id }.toSet()).isEmpty())

            // T2-F09-03: offset beyond total and inverted time range return emptyList cleanly
            val beyond = db.measurementDao().getPagedFiltered(
                type = PollutionType.NOISE,
                fromMs = 1_000L,
                toMs = 8_000L,
                limit = 5,
                offset = 50
            )
            assertTrue(beyond.isEmpty())

            val inverted = db.measurementDao().getPagedFiltered(
                type = PollutionType.NOISE,
                fromMs = 9_000L,
                toMs = 1_000L,
                limit = 10,
                offset = 0
            )
            assertTrue(inverted.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun t1_f09_04_foreignKeyCascadeAndSetNullBehaviors() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "b1_fk.db")
        try {
            InitialSeedData.seedAll(db, context)

            db.monitoringPointDao().upsert(
                MonitoringPointEntity(
                    id = "fk-p1",
                    name = "FK 测试点",
                    zoneCategory = "教学楼",
                    noiseZoneCode = "1",
                    lightZoneCode = "E3",
                    vibZoneCode = "RESIDENTIAL_EDU",
                    mapX = 0.5,
                    mapY = 0.5,
                    description = "",
                    isPreset = false,
                    createdAt = 1L
                )
            )
            db.monitoringSessionDao().upsert(
                MonitoringSessionEntity(
                    id = "fk-s1",
                    pollutionType = PollutionType.NOISE,
                    source = DataSource.MANUAL,
                    pointId = "fk-p1",
                    startTime = 10L,
                    endTime = 20L,
                    durationSec = 10,
                    sampleRateHz = null,
                    unit = "dB(A)",
                    minValue = 40.0,
                    maxValue = 50.0,
                    avgValue = 45.0,
                    rmsValue = null,
                    leqValue = 45.0,
                    dominantFreqHz = null,
                    calibrated = true,
                    calibrationOffset = 0.0,
                    clippingDetected = false,
                    evaluationStatus = EvaluationStatus.COMPLIANT,
                    standardId = null,
                    notes = ""
                )
            )
            db.measurementDao().upsert(
                MeasurementEntity(
                    id = "fk-m1",
                    sessionId = "fk-s1",
                    type = PollutionType.NOISE,
                    metricSubType = "LAeq",
                    frequencyBandHz = null,
                    value = 45.0,
                    unit = "dB(A)",
                    timestamp = 20L,
                    source = DataSource.MANUAL,
                    calibrated = true,
                    locationId = "fk-p1",
                    dayPeriod = DayPeriod.DAYTIME,
                    isIndoor = null,
                    season = null,
                    isVerticalWindowPlane = null,
                    isSuddenPeak = false
                )
            )
            db.experimentDao().upsertExperiment(
                ExperimentEntity(
                    id = "fk-e1",
                    pollutionType = PollutionType.NOISE,
                    title = "FK 实验",
                    modelName = "NoiseControlModel",
                    beforeValue = 65.0,
                    afterValue = 55.0,
                    deltaValue = -10.0,
                    unit = "dB",
                    summaryText = "summary",
                    assumptionsNote = "note",
                    createdAt = 30L
                )
            )
            db.experimentDao().insertParameters(
                listOf(ExperimentParameterEntity(0L, "fk-e1", "L0", "参考声级", 85.0, "dB"))
            )

            // 1. Delete experiment -> experiment_parameters cascade removed
            db.experimentDao().deleteById("fk-e1")
            assertNull(db.experimentDao().getWithParamsById("fk-e1"))
            db.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM experiment_parameters WHERE experimentId = 'fk-e1'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }

            // 2. Delete point -> session.pointId and measurement.locationId set to NULL
            db.monitoringPointDao().deleteById("fk-p1")
            val sessionAfterPointDelete = db.monitoringSessionDao().getById("fk-s1")
            assertNotNull(sessionAfterPointDelete)
            assertNull(sessionAfterPointDelete!!.pointId)

            val measurementAfterPointDelete = db.measurementDao().getById("fk-m1")
            assertNotNull(measurementAfterPointDelete)
            assertNull(measurementAfterPointDelete!!.locationId)

            // 3. Delete session -> measurement referencing sessionId cascade removed
            db.monitoringSessionDao().deleteById("fk-s1")
            assertNull(db.measurementDao().getById("fk-m1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun t1_f09_05_and_t2_f09_05_settingsDataStoreDefaultsRoundTripAndValidation() = runBlocking {
        // Verify documented UserSettings defaults
        val defaults = UserSettings()
        assertEquals("light", defaults.themeMode)
        assertEquals("", defaults.activeSiteId)
        assertEquals(90.0, defaults.noiseCalibrationOffsetDb, 1e-9)
        assertEquals(false, defaults.noiseIsCalibrated)
        assertEquals(true, defaults.noiseAWeightingEnabled)
        assertEquals(44100, defaults.defaultSampleRateHz)
        assertEquals(0, defaults.defaultMeasureDurationSec)
        assertEquals(55.0, defaults.noiseWarningThresholdDb, 1e-9)
        assertEquals(25.0, defaults.lightWarningThresholdLx, 1e-9)
        assertEquals(2.0, defaults.idwPowerP, 1e-9)
        assertEquals(true, defaults.idwNoiseEnergyMode)
        assertEquals(0.65f, defaults.heatmapAlpha, 1e-6f)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val writerStore = SettingsDataStore(context)

        suspend fun restoreDefaults(store: SettingsDataStore) {
            store.setThemeMode(defaults.themeMode)
            store.setActiveSiteId(defaults.activeSiteId)
            store.setNoiseCalibration(defaults.noiseCalibrationOffsetDb, defaults.noiseIsCalibrated)
            store.setNoiseAWeighting(defaults.noiseAWeightingEnabled)
            store.setSamplingDefaults(defaults.defaultSampleRateHz, defaults.defaultMeasureDurationSec)
            store.setThresholds(defaults.noiseWarningThresholdDb, defaults.lightWarningThresholdLx)
            store.setIdwSettings(defaults.idwPowerP, defaults.idwNoiseEnergyMode, defaults.heatmapAlpha)
            store.setLabDefaultsJson(defaults.labDefaultsJson)
        }

        try {
            // Mutate through writerStore
            writerStore.setThemeMode("dark")
            writerStore.setActiveSiteId("south-gate")
            writerStore.setNoiseCalibration(94.5, true)
            writerStore.setNoiseAWeighting(false)
            writerStore.setSamplingDefaults(48000, 60)
            writerStore.setThresholds(50.0, 15.0)
            writerStore.setIdwSettings(3.0, false, 0.45f)
            writerStore.setLabDefaultsJson("""{"noise":{"l0":90.0}}""")

            // Recreate SettingsDataStore instance and verify persistence
            val readerStore = SettingsDataStore(context)
            val persisted = readerStore.settingsFlow.first()
            assertEquals("dark", persisted.themeMode)
            assertEquals("south-gate", persisted.activeSiteId)
            assertEquals(94.5, persisted.noiseCalibrationOffsetDb, 1e-6)
            assertEquals(true, persisted.noiseIsCalibrated)
            assertEquals(false, persisted.noiseAWeightingEnabled)
            assertEquals(48000, persisted.defaultSampleRateHz)
            assertEquals(60, persisted.defaultMeasureDurationSec)
            assertEquals(50.0, persisted.noiseWarningThresholdDb, 1e-6)
            assertEquals(15.0, persisted.lightWarningThresholdLx, 1e-6)
            assertEquals(3.0, persisted.idwPowerP, 1e-6)
            assertEquals(false, persisted.idwNoiseEnergyMode)
            assertEquals(0.45f, persisted.heatmapAlpha, 1e-6f)
            assertEquals("""{"noise":{"l0":90.0}}""", persisted.labDefaultsJson)

            // Reset to defaults via setters and verify exact UserSettings equality
            restoreDefaults(readerStore)
            assertEquals(defaults, writerStore.settingsFlow.first())

            // Verify input domain validation guards
            val invalidCalls: List<suspend () -> Unit> = listOf(
                { writerStore.setNoiseCalibration(Double.NaN, true) },
                { writerStore.setSamplingDefaults(0, 30) },
                { writerStore.setSamplingDefaults(44100, -1) },
                { writerStore.setThresholds(55.0, -0.1) },
                { writerStore.setIdwSettings(0.0, true, 0.5f) },
                { writerStore.setIdwSettings(2.0, true, 1.2f) }
            )
            for (call in invalidCalls) {
                var threw = false
                try {
                    call()
                } catch (_: IllegalArgumentException) {
                    threw = true
                }
                assertTrue("Expected IllegalArgumentException on invalid DataStore update", threw)
            }
        } finally {
            // Leave shared Robolectric DataStore singleton clean for sibling tests
            restoreDefaults(writerStore)
        }
    }

    @Test
    fun t2_f09_02_exportedRoomSchemaMatchesDatabaseVersionAndIdentityHash() {
        val root = resolveProjectRoot()
        val schemaFile = File(
            root,
            "app/schemas/com.ecosense.app.core.data.local.EcoSenseDatabase/4.json"
        )
        assertTrue("Expected exported Room schema at ${schemaFile.absolutePath}", schemaFile.exists())

        val schemaJson = Json.parseToJsonElement(schemaFile.readText(Charsets.UTF_8)).jsonObject
        val databaseObj = schemaJson["database"]!!.jsonObject
        assertEquals(4, databaseObj["version"]!!.jsonPrimitive.int)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "b1_current_schema.db")
        try {
            db.openHelper.writableDatabase.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(cursor.getString(0), databaseObj["identityHash"]!!.jsonPrimitive.content)
            }
        } finally {
            db.close()
        }

        val tableNames = databaseObj["entities"]!!.jsonArray
            .map { it.jsonObject["tableName"]!!.jsonPrimitive.content }
            .toSet()
        assertEquals(OfflineAuditOracle.REQUIRED_ROOM_TABLES, tableNames)
    }

    @Test
    fun v1DatabaseMigratesInPlaceAndKeepsExistingMeasurements() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "actual-v1-record-migration.db"
        val path = File(tempFolder.root, name)
        val source = File(resolveProjectRoot(), "app/schemas/com.ecosense.app.core.data.local.EcoSenseDatabase/1.json")
        val schema = Json.parseToJsonElement(source.readText()).jsonObject.getValue("database").jsonObject
        try {
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use { v1 ->
                for (entry in schema.getValue("entities").jsonArray) {
                    val entity = entry.jsonObject
                    val table = entity.getValue("tableName").jsonPrimitive.content
                    fun statement(value: kotlinx.serialization.json.JsonElement) =
                        value.jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                    v1.execSQL(statement(entity.getValue("createSql")))
                    entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                        v1.execSQL(statement(index.jsonObject.getValue("createSql")))
                    }
                }
                schema.getValue("setupQueries").jsonArray.forEach { v1.execSQL(it.jsonPrimitive.content) }
                v1.execSQL("""INSERT INTO monitoring_sessions
                    (id,pollutionType,source,startTime,endTime,durationSec,unit,minValue,maxValue,avgValue,
                        calibrated,calibrationOffset,clippingDetected,evaluationStatus,notes)
                    VALUES ('legacy-session','NOISE','MANUAL',1000,2000,1,'dB(A)',48,48,48,0,0,0,
                        'UNABLE_TO_EVALUATE','legacy notes')""")
                v1.execSQL("""INSERT INTO measurements
                    (id,sessionId,type,metricSubType,value,unit,timestamp,source,calibrated,dayPeriod,isSuddenPeak)
                    VALUES ('legacy-reading','legacy-session','NOISE','LAeq',48,'dB(A)',2000,'MANUAL',0,'DAYTIME',0)""")
                v1.execSQL("""INSERT INTO experiments
                    (id,pollutionType,title,modelName,beforeValue,afterValue,deltaValue,unit,summaryText,assumptionsNote,createdAt)
                    VALUES ('legacy-experiment','NOISE','旧实验','自由声场点声源 v1',65,55,-10,'dB','','',2000)""")
                v1.version = 1
            }
            val db = openFileDb(context, name)
            try {
                val session = requireNotNull(db.monitoringSessionDao().getById("legacy-session"))
                val measurement = requireNotNull(db.measurementDao().getById("legacy-reading"))
                assertEquals("", session.title)
                assertEquals("legacy notes", session.notes)
                assertEquals(48.0, measurement.value, 0.0)
                assertTrue(measurement.isSessionSummary)
                assertEquals(null, measurement.sampleDurationSec)
                val experiment = requireNotNull(db.experimentDao().getWithParamsById("legacy-experiment")).experiment
                assertEquals(null, experiment.pointId)
                assertEquals(null, experiment.baselineRecordId)
                assertEquals(null, experiment.retestRecordId)
                assertEquals(55.0, experiment.afterValue, 0.0)
            } finally {
                db.close()
            }
        } finally {
            android.database.sqlite.SQLiteDatabase.deleteDatabase(path)
        }
    }

    @Test
    fun t2_f09_04_atomicTransactionRollsBackExperimentAndParametersOnFailure() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "b1_tx_rollback.db")
        try {
            InitialSeedData.seedAll(db, context)

            var rolledBack = false
            try {
                db.withTransaction {
                    db.experimentDao().upsertExperiment(
                        ExperimentEntity(
                            id = "tx-rollback-exp",
                            pollutionType = PollutionType.NOISE,
                            title = "未提交实验",
                            modelName = "NoiseControlModel",
                            beforeValue = 65.0,
                            afterValue = 55.0,
                            deltaValue = -10.0,
                            unit = "dB",
                            summaryText = "partial",
                            assumptionsNote = "note",
                            createdAt = 100L
                        )
                    )
                    db.experimentDao().insertParameters(
                        listOf(
                            ExperimentParameterEntity(
                                id = 0L,
                                experimentId = "tx-rollback-exp",
                                paramKey = "L0",
                                paramLabel = "参考声级",
                                paramValue = 85.0,
                                unit = "dB"
                            )
                        )
                    )
                    // Trigger FK constraint violation mid-transaction
                    db.experimentDao().insertParameters(
                        listOf(
                            ExperimentParameterEntity(
                                id = 0L,
                                experimentId = "NON_EXISTENT_PARENT_ID",
                                paramKey = "r",
                                paramLabel = "距离",
                                paramValue = 10.0,
                                unit = "m"
                            )
                        )
                    )
                }
            } catch (_: Exception) {
                rolledBack = true
            }

            assertTrue("Expected transaction to fail and roll back", rolledBack)
            assertNull(db.experimentDao().getWithParamsById("tx-rollback-exp"))
            assertEquals(0, db.experimentDao().count())
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM experiment_parameters").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        } finally {
            db.close()
        }
    }
}
