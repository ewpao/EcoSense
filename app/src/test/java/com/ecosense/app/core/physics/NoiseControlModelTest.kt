package com.ecosense.app.core.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseControlModelTest {

    @Test
    fun ac1_distanceAttenuation_85dB_1mTo10m_returns65dB() {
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
        assertEquals(20.0, result.attenuationDb, 1e-6)
        assertTrue(result.curve.isNotEmpty())
    }

    @Test
    fun ac2_barrierControl_10dBInsertionLoss_returns55dB() {
        val result = NoiseControlModel.evaluate(
            l0Db = 85.0,
            r0Meters = 1.0,
            rMeters = 10.0,
            barrierOn = true,
            insertionLossDb = 10.0
        )

        assertEquals(65.0, result.lpBeforeDb, 1e-6)
        assertEquals(55.0, result.lpAfterDb, 1e-6)
        assertEquals(10.0, result.reductionDb, 1e-6)
        assertEquals(-10.0, result.deltaDb, 1e-6)
    }

    @Test
    fun barrierOff_ignoresNonZeroInsertionLoss() {
        val result = NoiseControlModel.evaluate(
            l0Db = 90.0,
            r0Meters = 1.0,
            rMeters = 10.0,
            barrierOn = false,
            insertionLossDb = 15.0
        )

        assertEquals(70.0, result.lpBeforeDb, 1e-6)
        assertEquals(70.0, result.lpAfterDb, 1e-6)
        assertEquals(0.0, result.reductionDb, 1e-6)
    }

    @Test
    fun ac9_invalidInputs_throwIllegalArgument() {
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(85.0, 1.0, 0.0, false, 0.0)
        }
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(85.0, 1.0, -5.0, false, 0.0)
        }
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(85.0, 0.0, 10.0, false, 0.0)
        }
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(85.0, 1.0, 10.0, true, -1.0)
        }
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(Double.NaN, 1.0, 10.0, false, 0.0)
        }
        assertThrowsIllegalArgument {
            NoiseControlModel.evaluate(Double.POSITIVE_INFINITY, 1.0, 10.0, false, 0.0)
        }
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
