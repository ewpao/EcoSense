package com.ecosense.app.e2e.phaseb1

import com.ecosense.app.core.physics.IdwInterpolator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B-1 E2E Suite for F10 IDW Spatial Interpolation:
 * Covers T1-F10-03/04 (AC-8) and T2-F10-01/02/03 (E11 / AC-9).
 */
class PhaseB1IdwInterpolatorE2eTest {

    @Test
    fun t1_f10_03_ac8_coincidentPointReturnsExactMeasuredValueWithoutDivisionByZero() {
        val points = listOf(
            IdwInterpolator.SpatialPoint(0.2, 0.3, 45.0, id = "p1"),
            IdwInterpolator.SpatialPoint(0.8, 0.7, 68.0, id = "p2")
        )
        val value = IdwInterpolator.interpolatePoint(0.2, 0.3, points, power = 2.0)
        assertEquals(45.0, value!!, 1e-9)
    }

    @Test
    fun t1_f10_04_linearAndNoiseLogEnergyInterpolationMatchMathematicalOracles() {
        // Linear mode: d1 = 1.0 (w1 = 1.0), d2 = 2.0 (w2 = 0.25) -> (40*1 + 80*0.25)/1.25 = 48.0
        val linearPoints = listOf(
            IdwInterpolator.SpatialPoint(0.0, 0.0, 40.0),
            IdwInterpolator.SpatialPoint(3.0, 0.0, 80.0)
        )
        val linearResult = IdwInterpolator.interpolatePoint(
            queryX = 1.0,
            queryY = 0.0,
            points = linearPoints,
            power = 2.0,
            logEnergyMode = false
        )
        assertEquals(48.0, linearResult!!, 1e-6)

        // Noise linear-energy mode: equidistant 60 dB & 70 dB -> 10*log10((10^6 + 10^7)/2) ≈ 67.40362689 dB
        val noisePoints = listOf(
            IdwInterpolator.SpatialPoint(0.0, 0.0, 60.0),
            IdwInterpolator.SpatialPoint(1.0, 0.0, 70.0)
        )
        val energyResult = IdwInterpolator.interpolatePoint(
            queryX = 0.5,
            queryY = 0.0,
            points = noisePoints,
            power = 2.0,
            logEnergyMode = true
        )
        assertEquals(67.40362689, energyResult!!, 0.01)
        assertEquals(67.40362689, energyResult, 1e-6)

        // Grid interpolation check
        val grid = IdwInterpolator.interpolateGrid(
            minX = 0.0,
            maxX = 1.0,
            minY = 0.0,
            maxY = 1.0,
            cols = 4,
            rows = 3,
            points = noisePoints,
            power = 2.0,
            logEnergyMode = true
        )
        assertEquals(4, grid.width)
        assertEquals(3, grid.height)
        assertEquals(12, grid.values.size)
        assertTrue(grid.values.all { it != null && it.isFinite() && it in 60.0..70.0 })
    }

    @Test
    fun t2_f10_01_e11_emptyOrAllNonFinitePointsReturnNullCleanly() {
        assertNull(IdwInterpolator.interpolatePoint(0.5, 0.5, emptyList()))

        val allInvalid = listOf(
            IdwInterpolator.SpatialPoint(0.1, 0.2, Double.NaN),
            IdwInterpolator.SpatialPoint(Double.POSITIVE_INFINITY, 0.5, 50.0),
            IdwInterpolator.SpatialPoint(0.3, Double.NEGATIVE_INFINITY, 60.0)
        )
        assertNull(IdwInterpolator.interpolatePoint(0.5, 0.5, allInvalid))

        val emptyGrid = IdwInterpolator.interpolateGrid(
            minX = 0.0,
            maxX = 1.0,
            minY = 0.0,
            maxY = 1.0,
            cols = 3,
            rows = 2,
            points = allInvalid
        )
        assertEquals(6, emptyGrid.values.size)
        assertTrue(emptyGrid.values.all { it == null })

        // Mixed list ignores non-finite point and uses finite ones
        val mixed = allInvalid + IdwInterpolator.SpatialPoint(0.5, 0.5, 52.0)
        assertEquals(52.0, IdwInterpolator.interpolatePoint(0.5, 0.5, mixed)!!, 1e-9)
    }

    @Test
    fun t2_f10_02_e11_duplicateAndNearCoincidentPointsHandleZeroDistanceSafely() {
        val duplicates = listOf(
            IdwInterpolator.SpatialPoint(0.5, 0.5, 50.0, id = "dup1"),
            IdwInterpolator.SpatialPoint(0.5, 0.5, 60.0, id = "dup2")
        )
        val linear = IdwInterpolator.interpolatePoint(
            queryX = 0.5 + 1e-10,
            queryY = 0.5,
            points = duplicates,
            power = 2.0,
            logEnergyMode = false
        )
        assertEquals(55.0, linear!!, 1e-6)

        val energy = IdwInterpolator.interpolatePoint(
            queryX = 0.5 + 1e-10,
            queryY = 0.5,
            points = duplicates,
            power = 2.0,
            logEnergyMode = true
        )
        // 10 * log10((10^5 + 10^6) / 2) = 57.40362689
        assertEquals(57.40362689, energy!!, 0.01)
        assertEquals(57.40362689, energy, 1e-6)
    }

    @Test
    fun t2_f10_03_ac9_invalidPowerQueryCoordinatesAndGridBoundsThrowIllegalArgumentException() {
        val valid = listOf(IdwInterpolator.SpatialPoint(0.5, 0.5, 55.0))

        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolatePoint(0.5, 0.5, valid, power = 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolatePoint(0.5, 0.5, valid, power = -2.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolatePoint(0.5, 0.5, valid, power = Double.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolatePoint(Double.NaN, 0.5, valid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolatePoint(0.5, Double.POSITIVE_INFINITY, valid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolateGrid(1.0, 1.0, 0.0, 1.0, 4, 4, valid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolateGrid(0.0, 1.0, 1.0, 0.5, 4, 4, valid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolateGrid(0.0, 1.0, 0.0, 1.0, 0, 4, valid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IdwInterpolator.interpolateGrid(0.0, 1.0, 0.0, 1.0, 4, -1, valid)
        }
    }
}
