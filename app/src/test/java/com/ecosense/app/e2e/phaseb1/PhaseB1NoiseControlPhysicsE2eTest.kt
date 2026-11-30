package com.ecosense.app.e2e.phaseb1

import com.ecosense.app.core.physics.NoiseControlModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B-1 E2E Suite for F11 Noise Control Lab Physics:
 * Covers T1-F11-01/02 (AC-1, AC-2) and T2-F11-01..04 (AC-9).
 */
class PhaseB1NoiseControlPhysicsE2eTest {

    @Test
    fun t1_f11_01_ac1_freeFieldPointSourceDistanceAttenuationFrom1mTo10m() {
        val result = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = 10.0,
            barrierOn = false,
            insertionLossDb = 0.0
        )
        assertEquals(65.0, result.lpBeforeDb, 1e-6)
        assertEquals(65.0, result.lpAfterDb, 1e-6)
        assertEquals(0.0, result.reductionDb, 1e-6)
        assertEquals(0.0, result.deltaDb, 1e-6)
        assertEquals(20.0, result.attenuationDb, 1e-6)
    }

    @Test
    fun t1_f11_02_ac2_barrierInsertionLoss10DbReducesSplTo55Db() {
        val result = NoiseControlModel.evaluate(
            NoiseControlModel.NoiseControlParams(
                l0Db = 85.0,
                r0Meters = 1.0,
                rMeters = 10.0,
                barrierOn = true,
                insertionLossDb = 10.0
            )
        )
        assertEquals(65.0, result.lpBeforeDb, 1e-6)
        assertEquals(55.0, result.lpAfterDb, 1e-6)
        assertEquals(10.0, result.reductionDb, 1e-6)
        assertEquals(-10.0, result.deltaDb, 1e-6)
        assertTrue(result.assumptionsNote.contains("自由声场"))
        assertTrue(result.assumptionsNote.contains("绕射"))
    }

    @Test
    fun t2_f11_01_ac9_invalidDomainsThrowIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, 1.0, 0.0, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, 1.0, -5.0, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, 0.0, 10.0, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, -1.0, 10.0, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, 1.0, 10.0, true, -1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(Double.NaN, 1.0, 10.0, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(85.0, 1.0, Double.POSITIVE_INFINITY, false, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseControlModel.evaluate(
                l0Db = 85.0,
                r0Meters = 1.0,
                rMeters = 10.0,
                barrierOn = false,
                insertionLossDb = 0.0,
                curveDistancesM = listOf(2.0, 0.0, 10.0)
            )
        }
    }

    @Test
    fun t2_f11_02_disabledBarrierIgnoresNonZeroInsertionLoss() {
        val result = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = 10.0,
            barrierOn = false,
            insertionLossDb = 15.0
        )
        assertEquals(65.0, result.lpBeforeDb, 1e-6)
        assertEquals(65.0, result.lpAfterDb, 1e-6)
        assertEquals(0.0, result.reductionDb, 1e-9)
        assertEquals(0.0, result.deltaDb, 1e-9)
    }

    @Test
    fun t2_f11_03_sliderMinAndMaxBoundsAndDistanceCurveMonotonicity() {
        val minBound = NoiseControlModel.evaluate(
            l0Db = NoiseControlModel.MIN_L0_DB,
            r0Meters = NoiseControlModel.DEFAULT_R0_M,
            rMeters = NoiseControlModel.MAX_R_M,
            barrierOn = true,
            insertionLossDb = NoiseControlModel.MAX_IL_DB
        )
        // 60 - 20*log10(50) = 26.0205999 -> -20 = 6.0205999
        assertEquals(26.0206, minBound.lpBeforeDb, 1e-4)
        assertEquals(6.0206, minBound.lpAfterDb, 1e-4)
        assertEquals(20.0, minBound.reductionDb, 1e-6)

        val maxBound = NoiseControlModel.evaluate(
            l0Db = NoiseControlModel.MAX_L0_DB,
            r0Meters = NoiseControlModel.DEFAULT_R0_M,
            rMeters = NoiseControlModel.MIN_R_M,
            barrierOn = false,
            insertionLossDb = NoiseControlModel.MIN_IL_DB
        )
        // 110 - 20*log10(2) = 103.9794001
        assertEquals(103.9794, maxBound.lpBeforeDb, 1e-4)
        assertEquals(103.9794, maxBound.lpAfterDb, 1e-4)

        assertEquals(25, maxBound.curve.size)
        for (i in 1 until maxBound.curve.size) {
            assertTrue(maxBound.curve[i].distanceM > maxBound.curve[i - 1].distanceM)
            assertTrue(maxBound.curve[i].lpBeforeDb < maxBound.curve[i - 1].lpBeforeDb)
        }
    }

    @Test
    fun t2_f11_04_referenceDistanceCoincidenceProducesZeroAttenuation() {
        val result = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = 1.0,
            barrierOn = false,
            insertionLossDb = 0.0
        )
        assertEquals(0.0, result.attenuationDb, 1e-9)
        assertEquals(85.0, result.lpBeforeDb, 1e-9)
        assertEquals(85.0, result.lpAfterDb, 1e-9)
    }
}
