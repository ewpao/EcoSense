package com.ecosense.app.e2e.phaseb1

import com.ecosense.app.core.physics.AcousticsEngine
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B-1 E2E Suite for F04 Acoustics DSP:
 * Covers T1-F04-01..03, T1-F04-06 (DSP), T2-F04-01..04, and AGC anomaly detection.
 */
class PhaseB1AcousticsDspE2eTest {

    private fun generateSine(freqHz: Double, sampleRateHz: Int, durationSec: Double = 1.0, amplitude: Double = 0.5): DoubleArray {
        val count = (sampleRateHz * durationSec).toInt()
        return DoubleArray(count) { n ->
            amplitude * sin(2.0 * PI * freqHz * n / sampleRateHz)
        }
    }

    private fun steadyStateDbAttenuation(freqHz: Double, sampleRateHz: Int): Double {
        val input = generateSine(freqHz = freqHz, sampleRateHz = sampleRateHz, durationSec = 1.0, amplitude = 0.5)
        val filtered = AcousticsEngine.applyAWeighting(input, sampleRateHz)
        val tailStart = input.size / 2
        val inputTail = input.copyOfRange(tailStart, input.size)
        val outputTail = filtered.copyOfRange(tailStart, filtered.size)
        val rmsIn = AcousticsEngine.computeRms(inputTail)
        val rmsOut = AcousticsEngine.computeRms(outputTail)
        return 20.0 * log10(rmsOut / rmsIn)
    }

    @Test
    fun t1_f04_01_pcmNormalizationRmsDbfsAndCalibratedSplPipeline() {
        val samples = ShortArray(1024) { 16384 }
        val normalized = AcousticsEngine.normalizePcm16(samples)
        assertEquals(1024, normalized.size)
        for (v in normalized) {
            assertEquals(0.5, v, 1e-9)
        }

        val rms = AcousticsEngine.computeRms(normalized)
        assertEquals(0.5, rms, 1e-9)

        val dbfs = AcousticsEngine.rmsToDbfs(rms)
        assertEquals(-6.0205999, dbfs, 1e-4)

        val spl = AcousticsEngine.estimateSpl(dbfs, calibrationOffsetDb = 100.0)
        assertEquals(93.9794, spl, 1e-4)
    }

    @Test
    fun t1_f04_02_aWeightingFilterMatchesIec61672_1CurveAt44100And48000Hz() {
        for (sampleRate in listOf(44100, 48000)) {
            val gain1k = steadyStateDbAttenuation(1000.0, sampleRate)
            assertEquals("1000 Hz @ $sampleRate Hz", 0.0, gain1k, 0.1)

            val gain100 = steadyStateDbAttenuation(100.0, sampleRate)
            assertEquals("100 Hz @ $sampleRate Hz", -19.14, gain100, 0.25)

            val gain20 = steadyStateDbAttenuation(20.0, sampleRate)
            assertEquals("20 Hz @ $sampleRate Hz", -50.39, gain20, 0.5)

            val gain4k = steadyStateDbAttenuation(4000.0, sampleRate)
            assertEquals("4000 Hz @ $sampleRate Hz", 0.92, gain4k, 0.25)
        }

        // Also verify dynamic bilinear transform calculation for non-44.1/48 kHz rate (e.g., 32000 Hz)
        val biquads32k = AcousticsEngine.computeAWeightingBiquads(32000)
        assertEquals(3, biquads32k.size)
        val gain1kAt32k = steadyStateDbAttenuation(1000.0, 32000)
        assertEquals("1000 Hz @ 32000 Hz", 0.0, gain1kAt32k, 0.15)
    }

    @Test
    fun t1_f04_03_ac3_computeLeqForEqualDuration60And70DbSegments() {
        val leq = AcousticsEngine.computeLeq(
            listOf(
                AcousticsEngine.LeqSegment(levelDb = 60.0, durationSec = 10.0),
                AcousticsEngine.LeqSegment(levelDb = 70.0, durationSec = 10.0)
            )
        )
        assertEquals(67.40362689, leq, 0.05)
        assertEquals(67.40362689, leq, 1e-6)
    }

    @Test
    fun t1_f04_06_normalUnclippedPcmBufferReportsNoClipping() {
        val nonClipped = ShortArray(1024) { 16000 }
        assertFalse(AcousticsEngine.detectClipping(nonClipped))
    }

    @Test
    fun t2_f04_01_digitalSilenceClampsDbfsByEpsilonWithoutMinusInfinityOrNaN() {
        val silence = ShortArray(1024) { 0 }
        val normalized = AcousticsEngine.normalizePcm16(silence)
        val rms = AcousticsEngine.computeRms(normalized)
        assertEquals(0.0, rms, 1e-12)

        val dbfs = AcousticsEngine.rmsToDbfs(rms, epsilon = 1e-6)
        assertTrue(dbfs.isFinite())
        assertEquals(-120.0, dbfs, 1e-9)
    }

    @Test
    fun t2_f04_02_clippingDetectionBoundaries() {
        val positivePeak = ShortArray(64) { if (it == 10) 32767 else 100 }
        assertTrue(AcousticsEngine.detectClipping(positivePeak))

        val negativePeak = ShortArray(64) { if (it == 10) (-32768).toShort() else 100 }
        assertTrue(AcousticsEngine.detectClipping(negativePeak))

        val atThreshold = ShortArray(64) { if (it == 5) 32760 else 0 }
        assertTrue(AcousticsEngine.detectClipping(atThreshold))

        val threeConsecutiveMax = ShortArray(64) { if (it in 20..22) 32767 else 0 }
        assertTrue(AcousticsEngine.detectClipping(threeConsecutiveMax))

        val justBelowThreshold = ShortArray(64) { 32759 }
        assertFalse(AcousticsEngine.detectClipping(justBelowThreshold))

        assertFalse(AcousticsEngine.detectClipping(ShortArray(0)))
    }

    @Test
    fun t2_f04_03_ac9_computeLeqRejectsEmptyZeroNegativeAndNaNInputs() {
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeLeq(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeLeq(listOf(AcousticsEngine.LeqSegment(60.0, 0.0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeLeq(listOf(AcousticsEngine.LeqSegment(60.0, -1.0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeLeq(listOf(AcousticsEngine.LeqSegment(Double.NaN, 10.0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeLeq(listOf(AcousticsEngine.LeqSegment(Double.POSITIVE_INFINITY, 10.0)))
        }
    }

    @Test
    fun t2_f04_04_emptyAndInvalidRateDspGuardsAlignWithM1Contract() {
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeRms(DoubleArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.computeRms(doubleArrayOf(0.5, Double.NaN))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.applyAWeighting(doubleArrayOf(0.1, 0.2), 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.applyAWeighting(doubleArrayOf(0.1, 0.2), -44100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.applyAWeighting(doubleArrayOf(0.1, Double.POSITIVE_INFINITY), 44100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.rmsToDbfs(-0.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.rmsToDbfs(0.5, epsilon = 0.0)
        }

        // Exact M1 contract: empty sample array with valid positive sampleRateHz returns empty DoubleArray
        val emptyOut = AcousticsEngine.applyAWeighting(DoubleArray(0), 44100)
        assertArrayEquals(DoubleArray(0), emptyOut, 0.0)
        assertArrayEquals(DoubleArray(0), AcousticsEngine.normalizePcm16(ShortArray(0)), 0.0)
    }

    @Test
    fun detectAgcAnomaly_flagsSuddenGainJumpAndFlatSaturationPlateau() {
        val agcJumpHistory = doubleArrayOf(-42.0, -28.0, -27.8, -27.9)
        val jumpResult = AcousticsEngine.detectAgcAnomaly(agcJumpHistory)
        assertTrue(jumpResult.isAnomalous)
        assertNotNull(jumpResult.reason)
        assertTrue(jumpResult.reason!!.contains("AGC"))

        val flatCompressionHistory = DoubleArray(12) { -18.0 }
        val flatResult = AcousticsEngine.detectAgcAnomaly(flatCompressionHistory)
        assertTrue(flatResult.isAnomalous)
        assertNotNull(flatResult.reason)

        val naturalVariation = doubleArrayOf(-45.0, -42.5, -44.0, -39.5, -43.2, -41.0, -46.1)
        val normalResult = AcousticsEngine.detectAgcAnomaly(naturalVariation)
        assertFalse(normalResult.isAnomalous)
        assertNull(normalResult.reason)

        val tooShort = AcousticsEngine.detectAgcAnomaly(doubleArrayOf(-40.0, -20.0))
        assertFalse(tooShort.isAnomalous)

        assertThrows(IllegalArgumentException::class.java) {
            AcousticsEngine.detectAgcAnomaly(naturalVariation, jumpThresholdDb = 0.0)
        }
    }
}
