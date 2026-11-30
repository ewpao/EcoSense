package com.ecosense.app.e2e.phaseb1

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.core.data.local.Converters
import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.data.seed.StandardSeedDto
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.AcousticsEngine
import com.ecosense.app.core.physics.IdwInterpolator
import com.ecosense.app.core.physics.MathGuards
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.StatisticsEngine
import com.ecosense.app.e2e.phaseb1.oracles.OfflineAuditOracle
import com.ecosense.app.e2e.phaseb1.oracles.StandardsOracle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B-1 E2E Suite for F02 — Offline-First Boundary & Pure Domain Layer:
 * Covers T1-F02-01..04 and T2-F02-01/03/04/05.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseB1DomainBoundaryE2eTest {

    private fun resolveProjectRoot(): File {
        val start = File(System.getProperty("user.dir") ?: ".")
        return generateSequence(start.absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").exists() }
            ?: error("Unable to locate project root (settings.gradle.kts) from ${start.absolutePath}")
    }

    @Test
    fun t1_f02_01_m1PhysicsAndDomainModelsExecuteDeterministicallyWithoutAndroidUiDependencies() {
        assertEquals(2.0, MathGuards.requirePositive(2.0, "x"), 1e-12)
        val norm = AcousticsEngine.normalizePcm16(ShortArray(64) { 16384 })
        val rms = AcousticsEngine.computeRms(norm)
        assertEquals(0.5, rms, 1e-9)

        val stats = StatisticsEngine.computeSummary(listOf(40.0, 50.0, 60.0))
        assertEquals(50.0, stats.arithmeticMean, 1e-9)

        val idw = IdwInterpolator.interpolatePoint(
            queryX = 0.2,
            queryY = 0.3,
            points = listOf(IdwInterpolator.SpatialPoint(0.2, 0.3, 45.0))
        )
        assertEquals(45.0, idw!!, 1e-9)

        val noise = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = 10.0,
            barrierOn = true,
            insertionLossDb = 10.0
        )
        assertEquals(55.0, noise.lpAfterDb, 1e-6)
    }

    @Suppress("DEPRECATION")
    @Test
    fun t1_f02_02_manifestAllowsHttpsAdvisorWithoutNetworkStatePermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OfflineAuditOracle.assertOfflinePermissions(context)

        val root = resolveProjectRoot()
        val manifestFile = File(root, "app/src/main/AndroidManifest.xml")
        OfflineAuditOracle.assertOfflineManifest(manifestFile)

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(requested.contains("android.permission.RECORD_AUDIO"))
    }

    @Test
    fun t1_f02_03_domainEnumsHaveExactEntriesAndChineseLabels() {
        assertEquals(
            listOf(
                PollutionType.NOISE,
                PollutionType.LIGHT,
                PollutionType.VIBRATION,
                PollutionType.THERMAL,
                PollutionType.ELECTROMAGNETIC
            ),
            PollutionType.entries
        )
        assertEquals("噪声", PollutionType.NOISE.labelZh)
        assertEquals("dB(A)", PollutionType.NOISE.defaultUnit)
        assertEquals("光污染", PollutionType.LIGHT.labelZh)
        assertEquals("lx", PollutionType.LIGHT.defaultUnit)
        assertEquals("环境振动", PollutionType.VIBRATION.labelZh)
        assertEquals("m/s²", PollutionType.VIBRATION.defaultUnit)
        assertEquals("热环境", PollutionType.THERMAL.labelZh)
        assertEquals("℃", PollutionType.THERMAL.defaultUnit)
        assertEquals("电磁辐射", PollutionType.ELECTROMAGNETIC.labelZh)
        assertEquals("V/m", PollutionType.ELECTROMAGNETIC.defaultUnit)

        assertEquals(
            listOf(DataSource.SENSOR, DataSource.MANUAL, DataSource.SIMULATION),
            DataSource.entries
        )
        assertEquals("实测", DataSource.SENSOR.labelZh)
        assertEquals("手动", DataSource.MANUAL.labelZh)
        assertEquals("模拟", DataSource.SIMULATION.labelZh)

        assertEquals(
            listOf(
                DayPeriod.DAYTIME,
                DayPeriod.NIGHTTIME,
                DayPeriod.PRE_CURFEW,
                DayPeriod.CURFEW,
                DayPeriod.UNSPECIFIED
            ),
            DayPeriod.entries
        )

        assertEquals(
            listOf(
                EvaluationStatus.COMPLIANT,
                EvaluationStatus.WARNING,
                EvaluationStatus.EXCEEDED,
                EvaluationStatus.UNABLE_TO_EVALUATE
            ),
            EvaluationStatus.entries
        )
        assertEquals("达标", EvaluationStatus.COMPLIANT.labelZh)
        assertEquals("临界", EvaluationStatus.WARNING.labelZh)
        assertEquals("超限", EvaluationStatus.EXCEEDED.labelZh)
        assertEquals("暂无法评价", EvaluationStatus.UNABLE_TO_EVALUATE.labelZh)
    }

    @Test
    fun t1_f02_04_measurementPreservesAllRequiredAndOptionalFieldsAcrossPollutionTypes() {
        val samples = PollutionType.entries.mapIndexed { idx, type ->
            Measurement(
                id = "m-$idx",
                type = type,
                value = 42.5 + idx,
                unit = type.defaultUnit,
                timestamp = 1_700_000_000_000L + idx,
                source = DataSource.entries[idx % DataSource.entries.size],
                calibrated = idx % 2 == 0,
                locationId = "lab-3f",
                sessionId = "sess-$idx",
                metricSubType = "SUB_$idx",
                frequencyBandHz = if (type == PollutionType.ELECTROMAGNETIC) 50.0 else null,
                dayPeriod = DayPeriod.DAYTIME,
                isIndoor = if (type == PollutionType.THERMAL) true else null,
                season = if (type == PollutionType.THERMAL) "SUMMER" else null,
                isVerticalWindowPlane = if (type == PollutionType.LIGHT) true else null,
                isSuddenPeak = false
            )
        }

        assertEquals(5, samples.size)
        val first = samples[0]
        val copied = first.copy(value = 50.0, source = DataSource.MANUAL)
        assertEquals(42.5, first.value, 1e-12)
        assertEquals(DataSource.SENSOR, first.source)
        assertEquals(50.0, copied.value, 1e-12)
        assertEquals(DataSource.MANUAL, copied.source)
        assertEquals(first.id, copied.id)
        assertEquals(first.locationId, copied.locationId)
        assertEquals(first.sessionId, copied.sessionId)
    }

    @Test
    fun t2_f02_01_coreModelAndCorePhysicsHaveZeroAndroidOrNetworkImports() {
        val root = resolveProjectRoot()
        val sourceDirs = listOf(
            File(root, "app/src/main/java/com/ecosense/app/core/model"),
            File(root, "app/src/main/java/com/ecosense/app/core/physics")
        )
        val forbiddenImportRegex = Regex("""^\s*import\s+(android|androidx|java\.net|okhttp|retrofit2)\.""")

        var scannedFiles = 0
        for (dir in sourceDirs) {
            assertTrue("Expected directory to exist: ${dir.absolutePath}", dir.exists())
            val ktFiles = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            assertTrue("Expected Kotlin source files in ${dir.name}", ktFiles.isNotEmpty())
            for (file in ktFiles) {
                scannedFiles++
                file.readLines(Charsets.UTF_8).forEachIndexed { lineIdx, line ->
                    assertFalse(
                        "Forbidden import in ${file.name}:${lineIdx + 1}: $line",
                        forbiddenImportRegex.containsMatchIn(line)
                    )
                }
            }
        }
        assertTrue("Expected >= 10 pure domain/physics files, scanned $scannedFiles", scannedFiles >= 10)
    }

    @Test
    fun t2_f02_03_nullableContextFieldsHandledSafelyWithUnableToEvaluate() {
        val evaluator = StandardsEvaluator()
        val point = MonitoringPoint(
            id = "lab-3f",
            name = "实验楼 3F",
            zoneCategory = "教学楼",
            noiseZoneCode = "1",
            lightZoneCode = "E3",
            vibZoneCode = "RESIDENTIAL_EDU",
            mapX = 0.35,
            mapY = 0.38,
            createdAt = 0L
        )

        val noiseMissingContext = Measurement(
            id = "null-ctx-noise",
            type = PollutionType.NOISE,
            value = 48.0,
            unit = "dB(A)",
            timestamp = 100L,
            source = DataSource.MANUAL,
            calibrated = true,
            locationId = null,
            sessionId = null,
            frequencyBandHz = null,
            dayPeriod = DayPeriod.UNSPECIFIED,
            isIndoor = null,
            season = null,
            isVerticalWindowPlane = null
        )
        assertNull(noiseMissingContext.locationId)
        assertNull(noiseMissingContext.sessionId)
        val noiseResult = evaluator.evaluate(noiseMissingContext, null, emptyList())
        StandardsOracle.assertMatchesOracle(noiseResult, noiseMissingContext, null)
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, noiseResult.status)

        val emfMissingBand = Measurement(
            id = "null-ctx-emf",
            type = PollutionType.ELECTROMAGNETIC,
            value = 15.0,
            unit = "V/m",
            timestamp = 100L,
            source = DataSource.MANUAL,
            calibrated = true,
            locationId = "lab-3f",
            metricSubType = "EMF_E",
            frequencyBandHz = null
        )
        val emfResult = evaluator.evaluate(emfMissingBand, point, emptyList())
        StandardsOracle.assertMatchesOracle(emfResult, emfMissingBand, point)
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, emfResult.status)
    }

    @Test
    fun t2_f02_04_concurrentInterleavedPhysicsCallsAreBitForBitDeterministic() = runTest {
        val expectedNorm = AcousticsEngine.normalizePcm16(ShortArray(256) { ((it * 97) % 16000).toShort() })
        val expectedWeighted = AcousticsEngine.applyAWeighting(expectedNorm, 44100)
        val expectedRms = AcousticsEngine.computeRms(expectedWeighted)
        val expectedLeq = AcousticsEngine.computeLeq(
            listOf(
                AcousticsEngine.LeqSegment(60.0, 10.0),
                AcousticsEngine.LeqSegment(70.0, 10.0)
            )
        )
        val expectedStats = StatisticsEngine.computeSummary(
            values = listOf(40.0, 50.0, 60.0),
            timestampsMs = listOf(0L, 1000L, 2000L),
            weights = listOf(1.0, 2.0, 1.0),
            baselineValue = 55.0,
            includeLeq = true
        )
        val idwPoints = listOf(
            IdwInterpolator.SpatialPoint(0.0, 0.0, 40.0),
            IdwInterpolator.SpatialPoint(3.0, 0.0, 80.0),
            IdwInterpolator.SpatialPoint(1.5, 2.0, 55.0)
        )
        val expectedIdw = IdwInterpolator.interpolatePoint(1.0, 0.5, idwPoints, power = 2.0, logEnergyMode = true)!!
        val expectedNoise = NoiseControlModel.evaluate(85.0, 1.0, 10.0, true, 10.0)

        withContext(Dispatchers.Default) {
            val jobs = (0 until 100).map { idx ->
                async {
                    val norm = AcousticsEngine.normalizePcm16(ShortArray(256) { ((it * 97) % 16000).toShort() })
                    val weighted = AcousticsEngine.applyAWeighting(norm, 44100)
                    val rms = AcousticsEngine.computeRms(weighted)
                    val leq = AcousticsEngine.computeLeq(
                        listOf(
                            AcousticsEngine.LeqSegment(60.0, 10.0),
                            AcousticsEngine.LeqSegment(70.0, 10.0)
                        )
                    )
                    val stats = StatisticsEngine.computeSummary(
                        values = listOf(40.0, 50.0, 60.0),
                        timestampsMs = listOf(0L, 1000L, 2000L),
                        weights = listOf(1.0, 2.0, 1.0),
                        baselineValue = 55.0,
                        includeLeq = true
                    )
                    val idw = IdwInterpolator.interpolatePoint(1.0, 0.5, idwPoints, power = 2.0, logEnergyMode = true)!!
                    val noise = NoiseControlModel.evaluate(85.0, 1.0, 10.0, true, 10.0)

                    assertEquals("Iteration $idx RMS mismatch", expectedRms.toBits(), rms.toBits())
                    assertEquals("Iteration $idx Leq mismatch", expectedLeq.toBits(), leq.toBits())
                    assertEquals("Iteration $idx Stats mismatch", expectedStats, stats)
                    assertEquals("Iteration $idx IDW mismatch", expectedIdw.toBits(), idw.toBits())
                    assertEquals("Iteration $idx Noise mismatch", expectedNoise, noise)
                }
            }
            jobs.awaitAll()
        }
    }

    @Test
    fun t2_f02_05_unknownOrCorruptEnumStringsFailExplicitlyWithoutFabricatingTypes() {
        val converters = Converters()
        assertThrows(IllegalArgumentException::class.java) {
            converters.toPollutionType("IONIZING_RAD")
        }
        assertThrows(IllegalArgumentException::class.java) {
            converters.toDataSource("UNKNOWN_SOURCE")
        }
        assertThrows(IllegalArgumentException::class.java) {
            converters.toDayPeriod("MIDNIGHT_CUSTOM")
        }
        assertThrows(IllegalArgumentException::class.java) {
            converters.toEvaluationStatus("PASS_APPROX")
        }

        val corruptJson = """[{"id":"bad","standardName":"X","standardCode":"X","standardVersion":"1","sourceAuthority":"X","pollutionType":"IONIZING_RAD","applicableScene":"X","zoneCode":"1","metricName":"X","metricSubType":"X","unit":"Sv","dayPeriod":"DAYTIME","conditions":"X"}]"""
        try {
            val decoded = Json.decodeFromString<List<StandardSeedDto>>(corruptJson)
            decoded.map { it.toEntity() }
            fail("Expected corrupt enum string IONIZING_RAD to throw")
        } catch (e: Exception) {
            assertTrue(
                "Expected IllegalArgumentException or SerializationException, got ${e::class.java.name}",
                e is IllegalArgumentException || e is SerializationException
            )
        }
    }
}
