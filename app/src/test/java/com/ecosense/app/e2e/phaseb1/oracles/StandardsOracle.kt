package com.ecosense.app.e2e.phaseb1.oracles

import com.ecosense.app.core.data.repository.EvaluationResult
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/**
 * Independent requirement-driven oracle over all 6 authoritative Chinese standards:
 * - GB 3096—2008 (Acoustic environment quality)
 * - GB 10070—88 (Urban area environmental vibration)
 * - GB 8702—2014 (Controlling limits for electromagnetic environment)
 * - GB/T 35626—2017 (Specification for restriction of obtrusive light of outdoor lighting)
 * - GB/T 18883—2022 (Indoor air quality standard — thermal comfort)
 * - GBZ 2.2—2007 (Occupational exposure limits for physical agents — WBGT)
 *
 * Aligned with the Gate-PASSED M1 StandardsEvaluator contract.
 */
object StandardsOracle {

    data class ExpectedEvaluation(
        val status: EvaluationStatus,
        val standardCode: String? = null,
        val limitMin: Double? = null,
        val limitMax: Double? = null,
        val expectedLabelZh: String = status.labelZh,
        val requireUncalibratedCaveat: Boolean = false
    )

    private val noiseLimits: Map<Pair<String, DayPeriod>, Double> = mapOf(
        ("0" to DayPeriod.DAYTIME) to 50.0,
        ("0" to DayPeriod.NIGHTTIME) to 40.0,
        ("1" to DayPeriod.DAYTIME) to 55.0,
        ("1" to DayPeriod.NIGHTTIME) to 45.0,
        ("2" to DayPeriod.DAYTIME) to 60.0,
        ("2" to DayPeriod.NIGHTTIME) to 50.0,
        ("3" to DayPeriod.DAYTIME) to 65.0,
        ("3" to DayPeriod.NIGHTTIME) to 55.0,
        ("4a" to DayPeriod.DAYTIME) to 70.0,
        ("4a" to DayPeriod.NIGHTTIME) to 55.0,
        ("4b" to DayPeriod.DAYTIME) to 70.0,
        ("4b" to DayPeriod.NIGHTTIME) to 60.0
    )

    private val vibrationLimits: Map<Pair<String, DayPeriod>, Double> = mapOf(
        ("SPECIAL_RESIDENTIAL" to DayPeriod.DAYTIME) to 65.0,
        ("SPECIAL_RESIDENTIAL" to DayPeriod.NIGHTTIME) to 65.0,
        ("RESIDENTIAL_EDU" to DayPeriod.DAYTIME) to 70.0,
        ("RESIDENTIAL_EDU" to DayPeriod.NIGHTTIME) to 67.0,
        ("MIXED_COMMERCIAL" to DayPeriod.DAYTIME) to 75.0,
        ("MIXED_COMMERCIAL" to DayPeriod.NIGHTTIME) to 72.0,
        ("INDUSTRIAL" to DayPeriod.DAYTIME) to 75.0,
        ("INDUSTRIAL" to DayPeriod.NIGHTTIME) to 72.0,
        ("ARTERIAL_ROAD" to DayPeriod.DAYTIME) to 75.0,
        ("ARTERIAL_ROAD" to DayPeriod.NIGHTTIME) to 72.0,
        ("RAILWAY" to DayPeriod.DAYTIME) to 80.0,
        ("RAILWAY" to DayPeriod.NIGHTTIME) to 80.0
    )

    private val lightLimits: Map<Pair<String, DayPeriod>, Double> = mapOf(
        ("E1" to DayPeriod.PRE_CURFEW) to 2.0,
        ("E1" to DayPeriod.CURFEW) to 0.0,
        ("E2" to DayPeriod.PRE_CURFEW) to 5.0,
        ("E2" to DayPeriod.CURFEW) to 1.0,
        ("E3" to DayPeriod.PRE_CURFEW) to 10.0,
        ("E3" to DayPeriod.CURFEW) to 2.0,
        ("E4" to DayPeriod.PRE_CURFEW) to 25.0,
        ("E4" to DayPeriod.CURFEW) to 5.0
    )

    private val wbgtLimits: Map<String, Double> = mapOf(
        "GRADE_I_100" to 30.0,
        "GRADE_II_100" to 28.0,
        "GRADE_III_100" to 26.0,
        "GRADE_IV_100" to 25.0,
        "GRADE_I_75" to 31.0,
        "GRADE_II_75" to 29.0,
        "GRADE_III_75" to 28.0,
        "GRADE_IV_75" to 26.0,
        "GRADE_I_50" to 32.0,
        "GRADE_II_50" to 30.0,
        "GRADE_III_50" to 29.0,
        "GRADE_IV_50" to 28.0,
        "GRADE_I_25" to 33.0,
        "GRADE_II_25" to 32.0,
        "GRADE_III_25" to 30.0,
        "GRADE_IV_25" to 29.0
    )

    private val emfUnits: Map<String, String> = mapOf(
        "EMF_E" to "V/m",
        "EMF_H" to "A/m",
        "EMF_B" to "μT",
        "EMF_S_EQ" to "W/m²"
    )

    fun expectedEvaluation(
        measurement: Measurement,
        point: MonitoringPoint?
    ): ExpectedEvaluation {
        if (!measurement.value.isFinite()) {
            return ExpectedEvaluation(status = EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        return when (measurement.type) {
            PollutionType.NOISE -> expectNoise(measurement, point)
            PollutionType.VIBRATION -> expectVibration(measurement, point)
            PollutionType.ELECTROMAGNETIC -> expectEmf(measurement)
            PollutionType.LIGHT -> expectLight(measurement, point)
            PollutionType.THERMAL -> expectThermal(measurement)
        }
    }

    fun assertMatchesOracle(
        actual: EvaluationResult,
        measurement: Measurement,
        point: MonitoringPoint?,
        tolerance: Double = 1e-6
    ) {
        val expected = expectedEvaluation(measurement, point)
        assertEquals(
            "Status mismatch for measurement=${measurement.id} (${measurement.type}, val=${measurement.value})",
            expected.status,
            actual.status
        )
        assertEquals(expected.expectedLabelZh, actual.status.labelZh)
        assertEquals(expected.standardCode, actual.standardCode)

        if (expected.limitMin == null) {
            assertNull("Expected null limitMin", actual.limitMin)
        } else {
            assertNotNull("Expected non-null limitMin", actual.limitMin)
            assertEquals(expected.limitMin, actual.limitMin!!, tolerance)
        }

        if (expected.limitMax == null) {
            assertNull("Expected null limitMax", actual.limitMax)
        } else {
            assertNotNull("Expected non-null limitMax", actual.limitMax)
            assertEquals(expected.limitMax, actual.limitMax!!, tolerance)
        }

        if (expected.status == EvaluationStatus.UNABLE_TO_EVALUATE) {
            assertTrue(
                "UNABLE_TO_EVALUATE must provide a non-blank reason",
                actual.reason.isNotBlank()
            )
        }
        if (expected.requireUncalibratedCaveat) {
            assertNotNull("Uncalibrated reading must emit caveat", actual.caveat)
            assertTrue(
                "Uncalibrated caveat must mention 未校准: ${actual.caveat}",
                actual.caveat!!.contains("未校准")
            )
        }
    }

    /**
     * Combines two independent GB 8702—2014 below-100 kHz evaluations (e.g., E and B)
     * according to the simultaneous compliance rule.
     */
    fun combineSimultaneousStatus(
        first: EvaluationStatus,
        second: EvaluationStatus
    ): EvaluationStatus {
        if (first == EvaluationStatus.UNABLE_TO_EVALUATE ||
            second == EvaluationStatus.UNABLE_TO_EVALUATE
        ) {
            return EvaluationStatus.UNABLE_TO_EVALUATE
        }
        return when {
            first == EvaluationStatus.EXCEEDED || second == EvaluationStatus.EXCEEDED ->
                EvaluationStatus.EXCEEDED
            first == EvaluationStatus.WARNING || second == EvaluationStatus.WARNING ->
                EvaluationStatus.WARNING
            else -> EvaluationStatus.COMPLIANT
        }
    }

    private fun expectNoise(m: Measurement, point: MonitoringPoint?): ExpectedEvaluation {
        if (m.unit != "dB(A)" || m.metricSubType == "SPL_RAW") {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (m.metricSubType.isNotEmpty() &&
            m.metricSubType != "LAeq" &&
            m.metricSubType != "Lmax_NIGHT_PEAK"
        ) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (point == null || m.dayPeriod !in setOf(DayPeriod.DAYTIME, DayPeriod.NIGHTTIME)) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val baseLimit = noiseLimits[point.noiseZoneCode to m.dayPeriod]
            ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        val effectiveLimit = if (m.isSuddenPeak && m.dayPeriod == DayPeriod.NIGHTTIME) {
            baseLimit + 15.0
        } else {
            baseLimit
        }
        return ExpectedEvaluation(
            status = classifyUpperLimit(m.value, effectiveLimit),
            standardCode = "GB 3096—2008",
            limitMax = effectiveLimit,
            requireUncalibratedCaveat = !m.calibrated
        )
    }

    private fun expectVibration(m: Measurement, point: MonitoringPoint?): ExpectedEvaluation {
        if (m.source == DataSource.SENSOR ||
            m.unit != "dB" ||
            m.metricSubType !in setOf("VLZ", "VLZ10")
        ) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (point == null || m.dayPeriod !in setOf(DayPeriod.DAYTIME, DayPeriod.NIGHTTIME)) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val limit = vibrationLimits[point.vibZoneCode to m.dayPeriod]
            ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        return ExpectedEvaluation(
            status = classifyUpperLimit(m.value, limit),
            standardCode = "GB 10070—88",
            limitMax = limit
        )
    }

    private fun expectEmf(m: Measurement): ExpectedEvaluation {
        if (m.source == DataSource.SENSOR || m.value < 0.0) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val expectedUnit = emfUnits[m.metricSubType]
            ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        if (m.unit != expectedUnit) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val freqHz = m.frequencyBandHz
        if (freqHz == null || !freqHz.isFinite() || freqHz < 1.0 || freqHz > 300_000_000_000.0) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (m.metricSubType == "EMF_S_EQ" && freqHz < 100_000.0) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val limit = gb8702Limit(freqHz, m.metricSubType)
            ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        return ExpectedEvaluation(
            status = classifyUpperLimit(m.value, limit),
            standardCode = "GB 8702—2014",
            limitMax = limit
        )
    }

    private fun expectLight(m: Measurement, point: MonitoringPoint?): ExpectedEvaluation {
        if (m.metricSubType != "ILLUMINANCE_V" ||
            m.unit != "lx" ||
            m.isVerticalWindowPlane != true ||
            m.value < 0.0
        ) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (point == null || m.dayPeriod !in setOf(DayPeriod.PRE_CURFEW, DayPeriod.CURFEW)) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val limit = lightLimits[point.lightZoneCode to m.dayPeriod]
            ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        return ExpectedEvaluation(
            status = classifyUpperLimit(m.value, limit),
            standardCode = "GB/T 35626—2017",
            limitMax = limit
        )
    }

    private fun expectThermal(m: Measurement): ExpectedEvaluation {
        if (m.unit != "℃") {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (m.metricSubType == "WBGT") {
            if (m.source == DataSource.SENSOR) {
                return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
            }
            val limit = wbgtLimits[m.season]
                ?: return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
            return ExpectedEvaluation(
                status = classifyUpperLimit(m.value, limit),
                standardCode = "GBZ 2.2—2007",
                limitMax = limit
            )
        }
        if (m.isIndoor != true) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        if (m.metricSubType.isNotEmpty() &&
            m.metricSubType != "AMBIENT_TEMP_INDOOR" &&
            m.metricSubType != "AMBIENT_TEMP"
        ) {
            return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val (minLimit, maxLimit) = when (m.season?.uppercase()) {
            "SUMMER" -> 22.0 to 28.0
            "WINTER" -> 16.0 to 24.0
            else -> return ExpectedEvaluation(EvaluationStatus.UNABLE_TO_EVALUATE)
        }
        val status = when {
            m.value < minLimit || m.value > maxLimit -> EvaluationStatus.EXCEEDED
            m.value < minLimit + 1.0 || m.value > maxLimit - 1.0 -> EvaluationStatus.WARNING
            else -> EvaluationStatus.COMPLIANT
        }
        return ExpectedEvaluation(
            status = status,
            standardCode = "GB/T 18883—2022",
            limitMin = minLimit,
            limitMax = maxLimit
        )
    }

    private fun gb8702Limit(freqHz: Double, metricSubType: String): Double? {
        return when {
            freqHz < 8.0 -> when (metricSubType) {
                "EMF_E" -> 8000.0
                "EMF_H" -> 32000.0 / (freqHz * freqHz)
                "EMF_B" -> 40000.0 / (freqHz * freqHz)
                else -> null
            }
            freqHz < 25.0 -> when (metricSubType) {
                "EMF_E" -> 8000.0
                "EMF_H" -> 4000.0 / freqHz
                "EMF_B" -> 5000.0 / freqHz
                else -> null
            }
            freqHz < 1200.0 -> {
                val fKhz = freqHz / 1000.0
                when (metricSubType) {
                    "EMF_E" -> 200.0 / fKhz
                    "EMF_H" -> 4.0 / fKhz
                    "EMF_B" -> 5.0 / fKhz
                    else -> null
                }
            }
            freqHz < 2900.0 -> {
                val fKhz = freqHz / 1000.0
                when (metricSubType) {
                    "EMF_E" -> 200.0 / fKhz
                    "EMF_H" -> 3.3
                    "EMF_B" -> 4.1
                    else -> null
                }
            }
            freqHz < 57_000.0 -> {
                val fKhz = freqHz / 1000.0
                when (metricSubType) {
                    "EMF_E" -> 70.0
                    "EMF_H" -> 10.0 / fKhz
                    "EMF_B" -> 12.0 / fKhz
                    else -> null
                }
            }
            freqHz < 100_000.0 -> {
                val fKhz = freqHz / 1000.0
                when (metricSubType) {
                    "EMF_E" -> 4000.0 / fKhz
                    "EMF_H" -> 10.0 / fKhz
                    "EMF_B" -> 12.0 / fKhz
                    else -> null
                }
            }
            freqHz < 3_000_000.0 -> when (metricSubType) {
                "EMF_E" -> 40.0
                "EMF_H" -> 0.1
                "EMF_B" -> 0.12
                "EMF_S_EQ" -> 4.0
                else -> null
            }
            freqHz < 30_000_000.0 -> {
                val fMhz = freqHz / 1_000_000.0
                when (metricSubType) {
                    "EMF_E" -> 67.0 / sqrt(fMhz)
                    "EMF_H" -> 0.17 / sqrt(fMhz)
                    "EMF_B" -> 0.21 / sqrt(fMhz)
                    "EMF_S_EQ" -> 12.0 / fMhz
                    else -> null
                }
            }
            freqHz < 3_000_000_000.0 -> when (metricSubType) {
                "EMF_E" -> 12.0
                "EMF_H" -> 0.032
                "EMF_B" -> 0.04
                "EMF_S_EQ" -> 0.4
                else -> null
            }
            freqHz < 15_000_000_000.0 -> {
                val fMhz = freqHz / 1_000_000.0
                when (metricSubType) {
                    "EMF_E" -> 0.22 * sqrt(fMhz)
                    "EMF_H" -> 0.00059 * sqrt(fMhz)
                    "EMF_B" -> 0.00074 * sqrt(fMhz)
                    "EMF_S_EQ" -> fMhz / 7500.0
                    else -> null
                }
            }
            else -> when (metricSubType) {
                "EMF_E" -> 27.0
                "EMF_H" -> 0.073
                "EMF_B" -> 0.092
                "EMF_S_EQ" -> 2.0
                else -> null
            }
        }
    }

    private fun classifyUpperLimit(value: Double, limit: Double): EvaluationStatus {
        if (limit == 0.0) {
            return if (value > 0.0) EvaluationStatus.EXCEEDED else EvaluationStatus.COMPLIANT
        }
        return when {
            value > limit -> EvaluationStatus.EXCEEDED
            value >= 0.85 * limit -> EvaluationStatus.WARNING
            else -> EvaluationStatus.COMPLIANT
        }
    }
}
