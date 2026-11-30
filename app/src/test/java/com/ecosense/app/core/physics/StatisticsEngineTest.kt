package com.ecosense.app.core.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsEngineTest {

    @Test
    fun basicStatsAndSummary_computeExpectedValues() {
        val values = listOf(10.0, 20.0, 30.0, 40.0)
        val weights = listOf(1.0, 2.0, 2.0, 1.0)
        val timestamps = listOf(0L, 1000L, 2000L, 3000L)

        assertEquals(10.0, StatisticsEngine.min(values), 1e-9)
        assertEquals(40.0, StatisticsEngine.max(values), 1e-9)
        assertEquals(25.0, StatisticsEngine.arithmeticMean(values), 1e-9)
        assertEquals(25.0, StatisticsEngine.weightedMean(values, weights), 1e-9)
        assertEquals(11.180339887, StatisticsEngine.stdDev(values, population = true), 1e-6)
        assertEquals(12.909944487, StatisticsEngine.stdDev(values, population = false), 1e-6)
        assertEquals(27.386127875, StatisticsEngine.rms(values), 1e-6)
        assertEquals(10.0, StatisticsEngine.trendSlope(values, timestamps), 1e-9)
        assertEquals(-5.0, StatisticsEngine.deltaFromBaseline(55.0, 60.0), 1e-9)

        val summary = StatisticsEngine.computeSummary(
            values = values,
            timestampsMs = timestamps,
            weights = weights,
            baselineValue = 30.0,
            includeLeq = false
        )
        assertEquals(4, summary.count)
        assertEquals(25.0, summary.arithmeticMean, 1e-9)
        assertEquals(25.0, summary.weightedMean!!, 1e-9)
        assertEquals(10.0, summary.trendSlopePerSec!!, 1e-9)
        assertEquals(-5.0, summary.deltaFromBaseline!!, 1e-9)
        assertNull(summary.leq)
    }

    @Test
    fun leqInStatisticsEngine_matchesAcousticsEngine() {
        val leq = StatisticsEngine.leq(listOf(60.0, 70.0))
        assertEquals(67.40362689, leq, 1e-4)
    }

    @Test
    fun ac9_invalidInputs_throwIllegalArgument() {
        assertThrowsIllegalArgument { StatisticsEngine.min(emptyList()) }
        assertThrowsIllegalArgument { StatisticsEngine.arithmeticMean(listOf(Double.NaN)) }
        assertThrowsIllegalArgument { StatisticsEngine.weightedMean(listOf(1.0, 2.0), listOf(1.0)) }
        assertThrowsIllegalArgument { StatisticsEngine.weightedMean(listOf(1.0, 2.0), listOf(-1.0, 2.0)) }
        assertThrowsIllegalArgument { StatisticsEngine.weightedMean(listOf(1.0, 2.0), listOf(0.0, 0.0)) }
        assertThrowsIllegalArgument { StatisticsEngine.stdDev(listOf(1.0), population = false) }
        assertThrowsIllegalArgument { StatisticsEngine.trendSlope(listOf(1.0, 2.0), listOf(1000L, 1000L)) }
        assertThrowsIllegalArgument { StatisticsEngine.deltaFromBaseline(Double.POSITIVE_INFINITY, 10.0) }
    }

    @Test
    fun computeSummary_identicalTimestamps_returnsNullTrendSlopeWithoutThrowing() {
        val summary = StatisticsEngine.computeSummary(
            values = listOf(10.0, 20.0, 30.0),
            timestampsMs = listOf(1000L, 1000L, 1000L)
        )
        assertEquals(3, summary.count)
        assertEquals(20.0, summary.arithmeticMean, 1e-9)
        assertNull(summary.trendSlopePerSec)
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
