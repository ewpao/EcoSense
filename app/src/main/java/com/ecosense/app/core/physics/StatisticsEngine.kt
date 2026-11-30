package com.ecosense.app.core.physics

import kotlin.math.sqrt

object StatisticsEngine {

    data class StatsSummary(
        val count: Int,
        val min: Double,
        val max: Double,
        val arithmeticMean: Double,
        val weightedMean: Double?,
        val stdDev: Double,
        val rms: Double,
        val leq: Double?,
        val trendSlopePerSec: Double?,
        val deltaFromBaseline: Double?
    )

    private fun validateValues(values: List<Double>, name: String = "values"): List<Double> {
        if (values.isEmpty()) {
            throw IllegalArgumentException("$name must not be empty")
        }
        for (i in values.indices) {
            MathGuards.requireFinite(values[i], "$name[$i]")
        }
        return values
    }

    fun min(values: List<Double>): Double {
        validateValues(values)
        var current = values[0]
        for (i in 1 until values.size) {
            if (values[i] < current) current = values[i]
        }
        return current
    }

    fun max(values: List<Double>): Double {
        validateValues(values)
        var current = values[0]
        for (i in 1 until values.size) {
            if (values[i] > current) current = values[i]
        }
        return current
    }

    fun arithmeticMean(values: List<Double>): Double {
        validateValues(values)
        var sum = 0.0
        for (v in values) sum += v
        return MathGuards.requireFinite(sum / values.size, "arithmeticMean")
    }

    fun weightedMean(values: List<Double>, weights: List<Double>): Double {
        validateValues(values)
        if (weights.size != values.size) {
            throw IllegalArgumentException(
                "weights size (${weights.size}) must match values size (${values.size})"
            )
        }
        var weightSum = 0.0
        var weightedSum = 0.0
        for (i in values.indices) {
            val w = MathGuards.requireNonNegative(weights[i], "weights[$i]")
            weightSum += w
            weightedSum += values[i] * w
        }
        MathGuards.requirePositive(weightSum, "weightSum")
        return MathGuards.safeDivide(weightedSum, weightSum, "weightSum")
    }

    fun stdDev(values: List<Double>, population: Boolean = true): Double {
        validateValues(values)
        if (!population && values.size < 2) {
            throw IllegalArgumentException("Sample stdDev requires at least 2 values")
        }
        if (values.size == 1) return 0.0
        val mean = arithmeticMean(values)
        var sqDiffSum = 0.0
        for (v in values) {
            val diff = v - mean
            sqDiffSum += diff * diff
        }
        val denom = if (population) values.size.toDouble() else (values.size - 1).toDouble()
        return MathGuards.requireFinite(sqrt(sqDiffSum / denom), "stdDev")
    }

    fun rms(values: List<Double>): Double {
        validateValues(values)
        var sumSq = 0.0
        for (v in values) sumSq += v * v
        return MathGuards.requireFinite(sqrt(sumSq / values.size), "rms")
    }

    fun leq(valuesDb: List<Double>, durationsSec: List<Double>? = null): Double {
        validateValues(valuesDb, "valuesDb")
        val segments = if (durationsSec == null) {
            valuesDb.map { AcousticsEngine.LeqSegment(levelDb = it, durationSec = 1.0) }
        } else {
            if (durationsSec.size != valuesDb.size) {
                throw IllegalArgumentException(
                    "durationsSec size (${durationsSec.size}) must match valuesDb size (${valuesDb.size})"
                )
            }
            valuesDb.indices.map { i ->
                AcousticsEngine.LeqSegment(
                    levelDb = valuesDb[i],
                    durationSec = durationsSec[i]
                )
            }
        }
        return AcousticsEngine.computeLeq(segments)
    }

    fun trendSlope(values: List<Double>, timestampsMs: List<Long>): Double {
        validateValues(values)
        if (values.size < 2) {
            throw IllegalArgumentException("trendSlope requires at least 2 values")
        }
        if (timestampsMs.size != values.size) {
            throw IllegalArgumentException(
                "timestampsMs size (${timestampsMs.size}) must match values size (${values.size})"
            )
        }
        val t0 = timestampsMs[0]
        val tSec = DoubleArray(timestampsMs.size) { i -> (timestampsMs[i] - t0) / 1000.0 }
        val meanT = tSec.average()
        val meanY = arithmeticMean(values)

        var covTY = 0.0
        var varT = 0.0
        for (i in values.indices) {
            val dt = tSec[i] - meanT
            covTY += dt * (values[i] - meanY)
            varT += dt * dt
        }
        MathGuards.requirePositive(varT, "timestamp variance")
        return MathGuards.safeDivide(covTY, varT, "timestamp variance")
    }

    fun deltaFromBaseline(afterValue: Double, baselineValue: Double): Double {
        MathGuards.requireFinite(afterValue, "afterValue")
        MathGuards.requireFinite(baselineValue, "baselineValue")
        return MathGuards.requireFinite(afterValue - baselineValue, "deltaFromBaseline")
    }

    fun computeSummary(
        values: List<Double>,
        timestampsMs: List<Long>? = null,
        weights: List<Double>? = null,
        baselineValue: Double? = null,
        includeLeq: Boolean = false
    ): StatsSummary {
        validateValues(values)
        val minVal = min(values)
        val maxVal = max(values)
        val meanVal = arithmeticMean(values)
        val wMeanVal = weights?.let { weightedMean(values, it) }
        val stdVal = stdDev(values, population = true)
        val rmsVal = rms(values)
        val leqVal = if (includeLeq) leq(values) else null
        val slopeVal = if (
            timestampsMs != null &&
            timestampsMs.size == values.size &&
            timestampsMs.size >= 2 &&
            timestampsMs.max() > timestampsMs.min()
        ) {
            trendSlope(values, timestampsMs)
        } else {
            null
        }
        val deltaVal = baselineValue?.let { deltaFromBaseline(meanVal, it) }

        return StatsSummary(
            count = values.size,
            min = minVal,
            max = maxVal,
            arithmeticMean = meanVal,
            weightedMean = wMeanVal,
            stdDev = stdVal,
            rms = rmsVal,
            leq = leqVal,
            trendSlopePerSec = slopeVal,
            deltaFromBaseline = deltaVal
        )
    }
}
