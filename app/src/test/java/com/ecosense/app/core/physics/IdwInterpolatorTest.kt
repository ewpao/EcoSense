package com.ecosense.app.core.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdwInterpolatorTest {

    @Test
    fun ac8_coincidentPoint_returnsExactValueWithoutDivByZero() {
        val points = listOf(
            IdwInterpolator.SpatialPoint(0.35, 0.38, 48.2, "lab-3f"),
            IdwInterpolator.SpatialPoint(0.50, 0.90, 68.7, "south-gate")
        )

        val exact = IdwInterpolator.interpolatePoint(0.35, 0.38, points)
        assertEquals(48.2, exact!!, 1e-9)

        val withinEpsilon = IdwInterpolator.interpolatePoint(0.35 + 1e-10, 0.38, points)
        assertEquals(48.2, withinEpsilon!!, 1e-9)

        val duplicates = listOf(
            IdwInterpolator.SpatialPoint(0.5, 0.5, 50.0),
            IdwInterpolator.SpatialPoint(0.5, 0.5, 60.0)
        )
        assertEquals(55.0, IdwInterpolator.interpolatePoint(0.5, 0.5, duplicates)!!, 1e-9)
    }

    @Test
    fun idw_linearAndLogEnergyModes() {
        val points = listOf(
            IdwInterpolator.SpatialPoint(0.0, 0.0, 60.0),
            IdwInterpolator.SpatialPoint(1.0, 0.0, 70.0)
        )

        val linearMid = IdwInterpolator.interpolatePoint(0.5, 0.0, points, power = 2.0, logEnergyMode = false)
        assertEquals(65.0, linearMid!!, 1e-9)

        val energyMid = IdwInterpolator.interpolatePoint(0.5, 0.0, points, power = 2.0, logEnergyMode = true)
        assertEquals(67.40362689, energyMid!!, 1e-4)

        val grid = IdwInterpolator.interpolateGrid(0.0, 1.0, 0.0, 1.0, cols = 4, rows = 3, points = points)
        assertEquals(12, grid.values.size)
        assertTrue(grid.values.all { it != null && it.isFinite() })
    }

    @Test
    fun ac9_nanFiltered_emptyReturnsNull_invalidPowerThrows() {
        val onlyInvalid = listOf(
            IdwInterpolator.SpatialPoint(Double.NaN, 0.5, 50.0),
            IdwInterpolator.SpatialPoint(0.5, 0.5, Double.POSITIVE_INFINITY)
        )
        assertNull(IdwInterpolator.interpolatePoint(0.5, 0.5, onlyInvalid))
        assertNull(IdwInterpolator.interpolatePoint(0.5, 0.5, emptyList()))

        val mixed = listOf(
            IdwInterpolator.SpatialPoint(Double.NaN, 0.5, 100.0),
            IdwInterpolator.SpatialPoint(0.2, 0.2, 52.0)
        )
        assertEquals(52.0, IdwInterpolator.interpolatePoint(0.8, 0.8, mixed)!!, 1e-9)

        assertThrowsIllegalArgument {
            IdwInterpolator.interpolatePoint(0.5, 0.5, mixed, power = 0.0)
        }
        assertThrowsIllegalArgument {
            IdwInterpolator.interpolatePoint(Double.NaN, 0.5, mixed, power = 2.0)
        }
        assertThrowsIllegalArgument {
            IdwInterpolator.interpolateGrid(1.0, 0.0, 0.0, 1.0, 2, 2, mixed)
        }
    }

    @Test
    fun nearCoincidentWithHighPower_returnsNearestValueWithoutOverflow() {
        val points = listOf(
            IdwInterpolator.SpatialPoint(0.0, 0.0, 60.0),
            IdwInterpolator.SpatialPoint(1.0, 0.0, 70.0)
        )
        val result = IdwInterpolator.interpolatePoint(
            queryX = 2e-9,
            queryY = 0.0,
            points = points,
            power = 50.0,
            logEnergyMode = false
        )
        assertEquals(60.0, result!!, 1e-9)

        val energyResult = IdwInterpolator.interpolatePoint(
            queryX = 2e-9,
            queryY = 0.0,
            points = points,
            power = 50.0,
            logEnergyMode = true
        )
        assertEquals(60.0, energyResult!!, 1e-9)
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
