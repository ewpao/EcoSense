package com.ecosense.app.core.physics

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcousticsEngineTest {

    @Test
    fun ac3_leqEqualDuration_60And70_returnsApprox67_4dB() {
        val leq = AcousticsEngine.computeLeq(
            listOf(
                AcousticsEngine.LeqSegment(levelDb = 60.0, durationSec = 10.0),
                AcousticsEngine.LeqSegment(levelDb = 70.0, durationSec = 10.0)
            )
        )
        assertEquals(67.40362689, leq, 1e-4)
    }

    @Test
    fun aWeighting_44100And48000_1kHzNearZeroDb_100HzNearMinus19_1dB() {
        for (sampleRate in listOf(44100, 48000)) {
            val gain1k = measureSteadyStateGainDb(freqHz = 1000.0, sampleRateHz = sampleRate)
            val gain100 = measureSteadyStateGainDb(freqHz = 100.0, sampleRateHz = sampleRate)

            assertTrue(
                "Expected 1 kHz gain near 0 dB at $sampleRate Hz, got $gain1k",
                gain1k in -0.1..0.1
            )
            assertTrue(
                "Expected 100 Hz gain near -19.1 dB at $sampleRate Hz, got $gain100",
                gain100 in -19.3..-18.9
            )
        }
    }

    @Test
    fun aWeighting_dynamicSampleRate_32000Hz_matches1kHzZeroDbAnd100Hz() {
        val gain1k = measureSteadyStateGainDb(freqHz = 1000.0, sampleRateHz = 32000)
        val gain100 = measureSteadyStateGainDb(freqHz = 100.0, sampleRateHz = 32000)

        assertTrue("Expected 1 kHz gain near 0 dB at 32000 Hz, got $gain1k", gain1k in -0.1..0.1)
        assertTrue("Expected 100 Hz gain near -19.1 dB at 32000 Hz, got $gain100", gain100 in -19.3..-18.9)
    }

    @Test
    fun pcmNormalization_clipping_silenceFloor_agc() {
        val normalized = AcousticsEngine.normalizePcm16(shortArrayOf(Short.MIN_VALUE, 0, 16384))
        assertEquals(-1.0, normalized[0], 1e-9)
        assertEquals(0.0, normalized[1], 1e-9)
        assertEquals(0.5, normalized[2], 1e-9)

        assertTrue(AcousticsEngine.detectClipping(shortArrayOf(0, 32767, 100)))
        assertFalse(AcousticsEngine.detectClipping(shortArrayOf(0, 1000, -1000)))

        val silenceDbfs = AcousticsEngine.rmsToDbfs(0.0)
        assertEquals(-120.0, silenceDbfs, 1e-9)
        assertEquals(-20.0, AcousticsEngine.estimateSpl(silenceDbfs, 100.0), 1e-9)

        val agcJump = AcousticsEngine.detectAgcAnomaly(doubleArrayOf(-40.0, -24.0, -24.1, -24.0))
        assertTrue(agcJump.isAnomalous)

        val normalSignal = AcousticsEngine.detectAgcAnomaly(doubleArrayOf(-40.0, -37.0, -39.5, -35.0))
        assertFalse(normalSignal.isAnomalous)
    }

    @Test
    fun ac9_emptyOrInvalidInputs_throwIllegalArgument() {
        assertThrowsIllegalArgument { AcousticsEngine.computeRms(doubleArrayOf()) }
        assertThrowsIllegalArgument { AcousticsEngine.computeRms(doubleArrayOf(Double.NaN)) }
        assertThrowsIllegalArgument { AcousticsEngine.rmsToDbfs(-0.1) }
        assertThrowsIllegalArgument { AcousticsEngine.estimateSpl(Double.POSITIVE_INFINITY, 90.0) }
        assertThrowsIllegalArgument { AcousticsEngine.computeAWeightingBiquads(0) }
        assertThrowsIllegalArgument { AcousticsEngine.computeLeq(emptyList()) }
        assertThrowsIllegalArgument {
            AcousticsEngine.computeLeq(listOf(AcousticsEngine.LeqSegment(60.0, 0.0)))
        }
    }

    private fun measureSteadyStateGainDb(freqHz: Double, sampleRateHz: Int): Double {
        val n = sampleRateHz // 1.0 second
        val input = DoubleArray(n) { i ->
            sin(2.0 * PI * freqHz * i / sampleRateHz)
        }
        val output = AcousticsEngine.applyAWeighting(input, sampleRateHz)
        val half = n / 2
        val inSteady = input.copyOfRange(half, n)
        val outSteady = output.copyOfRange(half, n)
        val rmsIn = AcousticsEngine.computeRms(inSteady)
        val rmsOut = AcousticsEngine.computeRms(outSteady)
        return 20.0 * log10(rmsOut / rmsIn)
    }

    private inline fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }
}
