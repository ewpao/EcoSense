package com.ecosense.app.e2e.phaseb1

import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.data.seed.StandardSeedDto
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule
import com.ecosense.app.core.physics.StatisticsEngine
import com.ecosense.app.e2e.phaseb1.oracles.StandardsOracle
import java.io.File
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B-1 E2E Suite for F08 Statistics & Authoritative Standards Evaluation,
 * plus F05/F06/F07 standards evaluator & anti-misuse verification:
 * - F08: T1-F08-01..06, T2-F08-01..06
 * - F05: T1-F05-03/04, T2-F05-01/03/04
 * - F06: T1-F06-04, T2-F06-01/05
 * - F07: T1-F07-02/04/05, T2-F07-02..06
 */
class PhaseB1StatisticsAndStandardsE2eTest {

    private val evaluator = StandardsEvaluator()
    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveProjectRoot(): File {
        val start = File(System.getProperty("user.dir") ?: ".")
        return generateSequence(start.absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").exists() }
            ?: error("Unable to locate project root (settings.gradle.kts) from ${start.absolutePath}")
    }

    private fun loadAuthoritativeStandards(): List<StandardRule> {
        val file = File(resolveProjectRoot(), "app/src/main/assets/standards.json")
        val raw = file.readText(Charsets.UTF_8)
        return json.decodeFromString<List<StandardSeedDto>>(raw).map { it.toEntity().toDomain() }
    }

    private fun testPoint(
        noiseZone: String = "1",
        lightZone: String = "E3",
        vibZone: String = "RESIDENTIAL_EDU"
    ) = MonitoringPoint(
        id = "p-test",
        name = "标准测试点",
        zoneCategory = "教学楼",
        noiseZoneCode = noiseZone,
        lightZoneCode = lightZone,
        vibZoneCode = vibZone,
        mapX = 0.35,
        mapY = 0.38,
        createdAt = 0L
    )

    // --- F08 Statistics ---

    @Test
    fun t1_f08_01_statisticsSummaryComputesAllMetricsCorrectly() {
        val summary = StatisticsEngine.computeSummary(
            values = listOf(40.0, 50.0, 60.0),
            timestampsMs = listOf(0L, 1000L, 2000L),
            weights = listOf(1.0, 2.0, 1.0),
            baselineValue = 55.0,
            includeLeq = true
        )
        assertEquals(3, summary.count)
        assertEquals(40.0, summary.min, 1e-9)
        assertEquals(60.0, summary.max, 1e-9)
        assertEquals(50.0, summary.arithmeticMean, 1e-9)
        assertEquals(50.0, summary.weightedMean!!, 1e-9)
        assertEquals(sqrt(200.0 / 3.0), summary.stdDev, 1e-6)
        assertEquals(50.66228, summary.rms, 1e-4)
        assertNotNull(summary.leq)
        assertTrue(summary.trendSlopePerSec!! > 0.0)
        assertEquals(10.0, summary.trendSlopePerSec!!, 1e-9)
        assertEquals(-5.0, summary.deltaFromBaseline!!, 1e-9)
    }

    @Test
    fun t2_f08_01_statisticsRejectsEmptyNaNInfinityMismatchedAndZeroWeights() {
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(listOf(Double.NaN))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(listOf(1.0, Double.POSITIVE_INFINITY))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(listOf(10.0, 20.0), weights = listOf(1.0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(listOf(10.0, 20.0), weights = listOf(0.0, 0.0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.computeSummary(listOf(10.0, 20.0), weights = listOf(-1.0, 2.0))
        }
    }

    @Test
    fun t2_f08_02_statisticsConstantSeriesAndSingleElementBehavior() {
        val constant = StatisticsEngine.computeSummary(
            values = listOf(40.0, 40.0, 40.0),
            timestampsMs = listOf(0L, 1000L, 2000L)
        )
        assertEquals(40.0, constant.min, 1e-9)
        assertEquals(40.0, constant.max, 1e-9)
        assertEquals(40.0, constant.arithmeticMean, 1e-9)
        assertEquals(0.0, constant.stdDev, 1e-9)
        assertEquals(0.0, constant.trendSlopePerSec!!, 1e-9)

        // M1 contract: single element returns stdDev=0.0, trendSlopePerSec=null; trendSlope throws IAE
        val single = StatisticsEngine.computeSummary(listOf(42.0))
        assertEquals(0.0, single.stdDev, 1e-9)
        assertNull(single.trendSlopePerSec)
        assertThrows(IllegalArgumentException::class.java) {
            StatisticsEngine.trendSlope(listOf(42.0), listOf(0L))
        }
    }

    // --- F08 Authoritative Standards DB & GB 3096—2008 / GBZ 2.2—2007 ---

    @Test
    fun t1_f08_02_authoritativeStandardsAssetContainsAllSixNationalStandards() {
        val rules = loadAuthoritativeStandards()
        assertEquals(94, rules.size)

        val codes = rules.map { it.standardCode }.toSet()
        assertEquals(
            setOf(
                "GB 3096—2008",
                "GB 10070—88",
                "GB 8702—2014",
                "GB/T 35626—2017",
                "GB/T 18883—2022",
                "GBZ 2.2—2007"
            ),
            codes
        )
        assertTrue(rules.all { it.sourceAuthority.isNotBlank() && it.standardVersion.isNotBlank() })
        assertEquals(
            setOf("0", "1", "2", "3", "4a", "4b"),
            rules.filter { it.standardCode == "GB 3096—2008" }.map { it.zoneCode }.toSet()
        )
        assertEquals(
            11,
            rules.filter { it.standardCode == "GB 8702—2014" }.map { it.zoneCode }.toSet().size
        )
        assertEquals(
            setOf("E1", "E2", "E3", "E4"),
            rules.filter { it.standardCode == "GB/T 35626—2017" }.map { it.zoneCode }.toSet()
        )
    }

    @Test
    fun t1_f08_03_and_t2_f08_03_gb3096Zone1DaytimeClassificationAndBoundaries() {
        val rules = loadAuthoritativeStandards()
        val point = testPoint(noiseZone = "1")

        val samples = listOf(42.6, 46.74, 46.75, 48.0, 55.00, 55.01, 61.0)
        for ((idx, value) in samples.withIndex()) {
            val m = Measurement(
                id = "n-$idx",
                type = PollutionType.NOISE,
                value = value,
                unit = "dB(A)",
                timestamp = idx.toLong(),
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = point.id,
                metricSubType = "LAeq",
                dayPeriod = DayPeriod.DAYTIME
            )
            val result = evaluator.evaluate(m, point, rules)
            StandardsOracle.assertMatchesOracle(result, m, point)
        }

        // Spot-check exact boundary expectations
        assertEquals(
            EvaluationStatus.COMPLIANT,
            evaluator.evaluate(
                Measurement("b1", PollutionType.NOISE, 46.74, "dB(A)", 1L, DataSource.MANUAL, true, point.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
                point,
                rules
            ).status
        )
        assertEquals(
            EvaluationStatus.WARNING,
            evaluator.evaluate(
                Measurement("b2", PollutionType.NOISE, 46.75, "dB(A)", 1L, DataSource.MANUAL, true, point.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
                point,
                rules
            ).status
        )
        assertEquals(
            EvaluationStatus.WARNING,
            evaluator.evaluate(
                Measurement("b3", PollutionType.NOISE, 55.00, "dB(A)", 1L, DataSource.MANUAL, true, point.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
                point,
                rules
            ).status
        )
        assertEquals(
            EvaluationStatus.EXCEEDED,
            evaluator.evaluate(
                Measurement("b4", PollutionType.NOISE, 55.01, "dB(A)", 1L, DataSource.MANUAL, true, point.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
                point,
                rules
            ).status
        )
    }

    @Test
    fun t1_f08_04_gb3096AllZonesAndNightSuddenPeakRule() {
        val rules = loadAuthoritativeStandards()

        val zone4b = testPoint(noiseZone = "4b")
        val steadyNight = Measurement(
            id = "4b-night",
            type = PollutionType.NOISE,
            value = 58.0,
            unit = "dB(A)",
            timestamp = 1L,
            source = DataSource.MANUAL,
            calibrated = true,
            locationId = zone4b.id,
            metricSubType = "LAeq",
            dayPeriod = DayPeriod.NIGHTTIME
        )
        val steadyRes = evaluator.evaluate(steadyNight, zone4b, rules)
        StandardsOracle.assertMatchesOracle(steadyRes, steadyNight, zone4b)
        assertEquals(EvaluationStatus.WARNING, steadyRes.status)

        // Lmax_NIGHT_PEAK requires isSuddenPeak = true alongside DayPeriod.NIGHTTIME
        val suddenPeakExceeded = Measurement(
            id = "4b-peak-over",
            type = PollutionType.NOISE,
            value = 76.0,
            unit = "dB(A)",
            timestamp = 2L,
            source = DataSource.MANUAL,
            calibrated = true,
            locationId = zone4b.id,
            metricSubType = "Lmax_NIGHT_PEAK",
            dayPeriod = DayPeriod.NIGHTTIME,
            isSuddenPeak = true
        )
        val peakRes = evaluator.evaluate(suddenPeakExceeded, zone4b, rules)
        StandardsOracle.assertMatchesOracle(peakRes, suddenPeakExceeded, zone4b)
        assertEquals(EvaluationStatus.EXCEEDED, peakRes.status)
        assertEquals(75.0, peakRes.limitMax!!, 1e-6)

        // Without isSuddenPeak = true, StandardsEvaluator evaluates against LAeq (60.0)
        val withoutFlag = suddenPeakExceeded.copy(id = "4b-no-flag", value = 65.0, isSuddenPeak = false)
        val noFlagRes = evaluator.evaluate(withoutFlag, zone4b, rules)
        StandardsOracle.assertMatchesOracle(noFlagRes, withoutFlag, zone4b)
        assertEquals(60.0, noFlagRes.limitMax!!, 1e-6)
        assertEquals(EvaluationStatus.EXCEEDED, noFlagRes.status)

        // Spot check zones 0, 2, 3, 4a
        for ((zone, dayLimit, nightLimit) in listOf(
            Triple("0", 50.0, 40.0),
            Triple("2", 60.0, 50.0),
            Triple("3", 65.0, 55.0),
            Triple("4a", 70.0, 55.0)
        )) {
            val pt = testPoint(noiseZone = zone)
            val mDay = Measurement("d-$zone", PollutionType.NOISE, dayLimit * 0.7, "dB(A)", 1L, DataSource.MANUAL, true, pt.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME)
            val mNight = Measurement("n-$zone", PollutionType.NOISE, nightLimit + 0.5, "dB(A)", 2L, DataSource.MANUAL, true, pt.id, metricSubType = "LAeq", dayPeriod = DayPeriod.NIGHTTIME)
            StandardsOracle.assertMatchesOracle(evaluator.evaluate(mDay, pt, rules), mDay, pt)
            StandardsOracle.assertMatchesOracle(evaluator.evaluate(mNight, pt, rules), mNight, pt)
        }
    }

    @Test
    fun t1_f08_05_and_t2_f08_06_gbz2_2WbgtEvaluatesWith85PercentWarningBand() {
        val rules = loadAuthoritativeStandards()
        val point = testPoint()

        // GRADE_II_100 limit = 28.0 ℃ -> 85% = 23.8 ℃
        val cases = listOf(
            23.79 to EvaluationStatus.COMPLIANT,
            23.80 to EvaluationStatus.WARNING,
            24.9 to EvaluationStatus.WARNING,
            27.0 to EvaluationStatus.WARNING,
            28.0 to EvaluationStatus.WARNING,
            28.1 to EvaluationStatus.EXCEEDED,
            29.0 to EvaluationStatus.EXCEEDED
        )
        for ((idx, pair) in cases.withIndex()) {
            val (wbgt, expectedStatus) = pair
            val m = Measurement(
                id = "wbgt-$idx",
                type = PollutionType.THERMAL,
                value = wbgt,
                unit = "℃",
                timestamp = idx.toLong(),
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = point.id,
                metricSubType = "WBGT",
                season = "GRADE_II_100"
            )
            val res = evaluator.evaluate(m, point, rules)
            StandardsOracle.assertMatchesOracle(res, m, point)
            assertEquals("WBGT=$wbgt", expectedStatus, res.status)
            assertEquals("GBZ 2.2—2007", res.standardCode)
        }
    }

    @Test
    fun t1_f08_06_and_t2_f08_04_missingContextAndMismatchedUnitsReturnUnableToEvaluate() {
        val rules = loadAuthoritativeStandards()
        val validPoint = testPoint()

        val invalidInputs = listOf(
            Measurement("u1", PollutionType.NOISE, 48.0, "dB(A)", 1L, DataSource.MANUAL, true, validPoint.id, metricSubType = "LAeq", dayPeriod = DayPeriod.UNSPECIFIED) to validPoint,
            Measurement("u2", PollutionType.NOISE, 48.0, "dB(A)", 1L, DataSource.MANUAL, true, "bad-zone", metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME) to testPoint(noiseZone = "99类"),
            Measurement("u3", PollutionType.NOISE, 20.0, "lx", 1L, DataSource.MANUAL, true, validPoint.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME) to validPoint,
            Measurement("u4", PollutionType.NOISE, 50.0, "dB", 1L, DataSource.SENSOR, false, validPoint.id, metricSubType = "SPL_RAW", dayPeriod = DayPeriod.DAYTIME) to validPoint,
            Measurement("u5", PollutionType.NOISE, Double.NaN, "dB(A)", 1L, DataSource.MANUAL, true, validPoint.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME) to validPoint,
            Measurement("u6", PollutionType.NOISE, Double.POSITIVE_INFINITY, "dB(A)", 1L, DataSource.MANUAL, true, validPoint.id, metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME) to validPoint
        )

        for ((m, pt) in invalidInputs) {
            val res = evaluator.evaluate(m, pt, rules)
            StandardsOracle.assertMatchesOracle(res, m, pt)
            assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, res.status)
            assertEquals("暂无法评价", res.status.labelZh)
        }
    }

    @Test
    fun t2_f08_05_gb8702AllFormulaBandsAndBoundaryExceedances() {
        val rules = loadAuthoritativeStandards()
        val point = testPoint()

        val boundaryChecks = listOf(
            // (freqHz, metricSubType, unit, expectedLimit)
            Triple(50.0, "EMF_E", "V/m") to 4000.0,
            Triple(1_000_000.0, "EMF_E", "V/m") to 40.0,
            Triple(100_000_000.0, "EMF_E", "V/m") to 12.0,
            Triple(20_000_000_000.0, "EMF_E", "V/m") to 27.0,
            Triple(10.0, "EMF_B", "μT") to 500.0, // 5000 / 10
            Triple(10_000_000.0, "EMF_E", "V/m") to (67.0 / sqrt(10.0)),
            Triple(4_000_000_000.0, "EMF_S_EQ", "W/m²") to (4000.0 / 7500.0)
        )

        for ((idx, entry) in boundaryChecks.withIndex()) {
            val (triple, expectedLimit) = entry
            val (freqHz, subType, unit) = triple

            val atLimit = Measurement(
                id = "gb8702-at-$idx",
                type = PollutionType.ELECTROMAGNETIC,
                value = expectedLimit,
                unit = unit,
                timestamp = idx.toLong(),
                source = DataSource.MANUAL,
                calibrated = true,
                locationId = point.id,
                metricSubType = subType,
                frequencyBandHz = freqHz
            )
            val atRes = evaluator.evaluate(atLimit, point, rules)
            StandardsOracle.assertMatchesOracle(atRes, atLimit, point, tolerance = 1e-4)
            assertEquals(EvaluationStatus.WARNING, atRes.status)

            val overLimit = atLimit.copy(id = "gb8702-over-$idx", value = expectedLimit + 0.1)
            val overRes = evaluator.evaluate(overLimit, point, rules)
            StandardsOracle.assertMatchesOracle(overRes, overLimit, point, tolerance = 1e-4)
            assertEquals(EvaluationStatus.EXCEEDED, overRes.status)
        }
    }

    // --- F05 Light Standards & Anti-Misuse ---

    @Test
    fun f05_lightStandardsAndContextAntiMisuse() {
        val rules = loadAuthoritativeStandards()
        val pE2 = testPoint(lightZone = "E2")
        val pE3 = testPoint(lightZone = "E3")
        val pE4 = testPoint(lightZone = "E4")

        // T1-F05-03: E3 PRE_CURFEW 14.0 (> 10.0) & CURFEW 3.0 (> 2.0) -> EXCEEDED
        val e3PreOver = Measurement("l1", PollutionType.LIGHT, 14.0, "lx", 1L, DataSource.MANUAL, true, pE3.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = true)
        val e3CurfewOver = Measurement("l2", PollutionType.LIGHT, 3.0, "lx", 2L, DataSource.MANUAL, true, pE3.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.CURFEW, isVerticalWindowPlane = true)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(e3PreOver, pE3, rules), e3PreOver, pE3)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(e3CurfewOver, pE3, rules), e3CurfewOver, pE3)

        // T1-F05-04: E4 PRE_CURFEW 20.0 (COMPLIANT) vs E2 PRE_CURFEW 20.0 (EXCEEDED)
        val e4Ok = Measurement("l3", PollutionType.LIGHT, 20.0, "lx", 3L, DataSource.MANUAL, true, pE4.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = true)
        val e2Over = e4Ok.copy(id = "l4", locationId = pE2.id)
        val rE4 = evaluator.evaluate(e4Ok, pE4, rules)
        val rE2 = evaluator.evaluate(e2Over, pE2, rules)
        StandardsOracle.assertMatchesOracle(rE4, e4Ok, pE4)
        StandardsOracle.assertMatchesOracle(rE2, e2Over, pE2)
        assertEquals(EvaluationStatus.COMPLIANT, rE4.status)
        assertEquals(EvaluationStatus.EXCEEDED, rE2.status)

        // T2-F05-01: Horizontal / non-vertical window reading -> UNABLE_TO_EVALUATE
        val horiz = Measurement("l5", PollutionType.LIGHT, 25.0, "lx", 4L, DataSource.SENSOR, true, pE3.id, metricSubType = "ILLUMINANCE_H", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = false)
        val missingVertical = Measurement("l6", PollutionType.LIGHT, 5.0, "lx", 5L, DataSource.MANUAL, true, pE3.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = null)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(horiz, pE3, rules), horiz, pE3)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(missingVertical, pE3, rules), missingVertical, pE3)

        // T2-F05-03: E3 PRE_CURFEW exact boundaries 8.49 / 8.50 / 10.0 / 10.01
        for (v in listOf(8.49, 8.50, 10.0, 10.01)) {
            val m = Measurement("lb-$v", PollutionType.LIGHT, v, "lx", 6L, DataSource.MANUAL, true, pE3.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = true)
            StandardsOracle.assertMatchesOracle(evaluator.evaluate(m, pE3, rules), m, pE3)
        }

        // T2-F05-04: Negative / NaN / Infinity -> UNABLE_TO_EVALUATE
        for (bad in listOf(-5.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val m = Measurement("lbad-$bad", PollutionType.LIGHT, bad, "lx", 7L, DataSource.MANUAL, true, pE3.id, metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = true)
            val res = evaluator.evaluate(m, pE3, rules)
            StandardsOracle.assertMatchesOracle(res, m, pE3)
            assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, res.status)
        }
    }

    // --- F06 Vibration Standards & Anti-Misuse ---

    @Test
    fun f06_vibrationStandardsAndRawAccelAntiMisuse() {
        val rules = loadAuthoritativeStandards()
        val point = testPoint(vibZone = "RESIDENTIAL_EDU")

        // T2-F06-01: Raw smartphone linear accel m/s² -> UNABLE_TO_EVALUATE
        val rawAccel = Measurement("v-raw", PollutionType.VIBRATION, 0.02, "m/s²", 1L, DataSource.SENSOR, false, point.id, metricSubType = "ACCEL_RMS", dayPeriod = DayPeriod.DAYTIME)
        val rawRes = evaluator.evaluate(rawAccel, point, rules)
        StandardsOracle.assertMatchesOracle(rawRes, rawAccel, point)
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, rawRes.status)

        // T1-F06-04 & T2-F06-05: Manual VLz / VLz10 against GB 10070—88
        val dayCompliant = Measurement("v-day-ok", PollutionType.VIBRATION, 58.0, "dB", 2L, DataSource.MANUAL, true, point.id, metricSubType = "VLZ", dayPeriod = DayPeriod.DAYTIME)
        val dayWarn = Measurement("v-day-warn", PollutionType.VIBRATION, 65.0, "dB", 3L, DataSource.MANUAL, true, point.id, metricSubType = "VLZ10", dayPeriod = DayPeriod.DAYTIME)
        val nightAtLimit = Measurement("v-night-at", PollutionType.VIBRATION, 67.0, "dB", 4L, DataSource.MANUAL, true, point.id, metricSubType = "VLZ", dayPeriod = DayPeriod.NIGHTTIME)
        val nightOver = Measurement("v-night-over", PollutionType.VIBRATION, 67.1, "dB", 5L, DataSource.MANUAL, true, point.id, metricSubType = "VLZ", dayPeriod = DayPeriod.NIGHTTIME)
        val night73 = Measurement("v-night-73", PollutionType.VIBRATION, 73.0, "dB", 6L, DataSource.MANUAL, true, point.id, metricSubType = "VLZ", dayPeriod = DayPeriod.NIGHTTIME)

        for (m in listOf(dayCompliant, dayWarn, nightAtLimit, nightOver, night73)) {
            StandardsOracle.assertMatchesOracle(evaluator.evaluate(m, point, rules), m, point)
        }
    }

    // --- F07 Thermal & EMF Standards & Anti-Misuse ---

    @Test
    fun f07_thermalAndEmfStandardsAndAntiMisuse() {
        val rules = loadAuthoritativeStandards()
        val point = testPoint()

        // T1-F07-02: GB/T 18883—2022 Winter (16–24 ℃, 1 ℃ inner warning margin)
        val winterOk = Measurement("t-w1", PollutionType.THERMAL, 18.0, "℃", 1L, DataSource.MANUAL, true, point.id, metricSubType = "AMBIENT_TEMP_INDOOR", isIndoor = true, season = "WINTER")
        val winterCold = winterOk.copy(id = "t-w2", value = 14.0)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(winterOk, point, rules), winterOk, point)
        StandardsOracle.assertMatchesOracle(evaluator.evaluate(winterCold, point, rules), winterCold, point)

        // T2-F07-04: GB/T 18883—2022 Summer exact boundaries (inner 1.0 ℃ WARNING margin)
        val summerBoundaries = listOf(
            21.9 to EvaluationStatus.EXCEEDED,
            22.0 to EvaluationStatus.WARNING,
            22.99 to EvaluationStatus.WARNING,
            23.0 to EvaluationStatus.COMPLIANT,
            27.0 to EvaluationStatus.COMPLIANT,
            27.01 to EvaluationStatus.WARNING,
            28.0 to EvaluationStatus.WARNING,
            28.1 to EvaluationStatus.EXCEEDED
        )
        for ((temp, expectedStatus) in summerBoundaries) {
            val m = Measurement("t-s-$temp", PollutionType.THERMAL, temp, "℃", 2L, DataSource.MANUAL, true, point.id, metricSubType = "AMBIENT_TEMP_INDOOR", isIndoor = true, season = "SUMMER")
            val res = evaluator.evaluate(m, point, rules)
            StandardsOracle.assertMatchesOracle(res, m, point)
            assertEquals("Temp=$temp", expectedStatus, res.status)
        }

        // T2-F07-03: Outdoor / missing season / sensor WBGT -> UNABLE_TO_EVALUATE
        val outdoor = Measurement("t-out", PollutionType.THERMAL, 25.0, "℃", 3L, DataSource.MANUAL, true, point.id, metricSubType = "AMBIENT_TEMP", isIndoor = false, season = "SUMMER")
        val noSeason = Measurement("t-noseason", PollutionType.THERMAL, 25.0, "℃", 4L, DataSource.MANUAL, true, point.id, metricSubType = "AMBIENT_TEMP_INDOOR", isIndoor = true, season = null)
        val sensorWbgt = Measurement("t-sensor-wbgt", PollutionType.THERMAL, 29.0, "℃", 5L, DataSource.SENSOR, true, point.id, metricSubType = "WBGT", season = "GRADE_II_100")
        for (m in listOf(outdoor, noSeason, sensorWbgt)) {
            val res = evaluator.evaluate(m, point, rules)
            StandardsOracle.assertMatchesOracle(res, m, point)
            assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, res.status)
        }

        // T1-F07-04 & T1-F07-05: EMF 50 Hz & 1800 MHz
        val emf50E = Measurement("e-50-e", PollutionType.ELECTROMAGNETIC, 14.6, "V/m", 6L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_E", frequencyBandHz = 50.0)
        val emf50B = Measurement("e-50-b", PollutionType.ELECTROMAGNETIC, 15.0, "μT", 7L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_B", frequencyBandHz = 50.0)
        val emf1800Warn = Measurement("e-1800-w", PollutionType.ELECTROMAGNETIC, 0.36, "W/m²", 8L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_S_EQ", frequencyBandHz = 1_800_000_000.0)
        val emf1800Over = emf1800Warn.copy(id = "e-1800-o", value = 0.55)
        for (m in listOf(emf50E, emf50B, emf1800Warn, emf1800Over)) {
            StandardsOracle.assertMatchesOracle(evaluator.evaluate(m, point, rules), m, point)
        }

        // T2-F07-02 & T2-F07-05: Sensor magnetometer, missing band, S_eq < 100 kHz, unit mismatch -> UNABLE_TO_EVALUATE
        val sensorMag = Measurement("e-mag", PollutionType.ELECTROMAGNETIC, 48.0, "μT", 9L, DataSource.SENSOR, false, point.id, metricSubType = "EMF_B", frequencyBandHz = 50.0)
        val missingBand = Measurement("e-noband", PollutionType.ELECTROMAGNETIC, 10.0, "V/m", 10L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_E", frequencyBandHz = null)
        val seqLowFreq = Measurement("e-seq-low", PollutionType.ELECTROMAGNETIC, 0.2, "W/m²", 11L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_S_EQ", frequencyBandHz = 50_000.0)
        val unitMismatch = Measurement("e-unit", PollutionType.ELECTROMAGNETIC, 10.0, "μT", 12L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_E", frequencyBandHz = 50.0)
        for (m in listOf(sensorMag, missingBand, seqLowFreq, unitMismatch)) {
            val res = evaluator.evaluate(m, point, rules)
            StandardsOracle.assertMatchesOracle(res, m, point)
            assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, res.status)
        }

        // T2-F07-06: Dual-limit check at 50 Hz: E = 3000 V/m (WARNING) + B = 105 μT (EXCEEDED)
        val pairE = Measurement("e-pair-e", PollutionType.ELECTROMAGNETIC, 3000.0, "V/m", 13L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_E", frequencyBandHz = 50.0)
        val pairB = Measurement("e-pair-b", PollutionType.ELECTROMAGNETIC, 105.0, "μT", 14L, DataSource.MANUAL, true, point.id, metricSubType = "EMF_B", frequencyBandHz = 50.0)
        val resE = evaluator.evaluate(pairE, point, rules)
        val resB = evaluator.evaluate(pairB, point, rules)
        StandardsOracle.assertMatchesOracle(resE, pairE, point)
        StandardsOracle.assertMatchesOracle(resB, pairB, point)
        assertEquals(
            EvaluationStatus.EXCEEDED,
            StandardsOracle.combineSimultaneousStatus(resE.status, resB.status)
        )
    }
}
