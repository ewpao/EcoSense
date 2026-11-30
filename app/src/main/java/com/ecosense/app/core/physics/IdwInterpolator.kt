package com.ecosense.app.core.physics

import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

object IdwInterpolator {

    const val COINCIDENT_EPSILON = 1e-9

    data class SpatialPoint(
        val x: Double,
        val y: Double,
        val value: Double,
        val id: String = ""
    )

    data class GridResult(
        val width: Int,
        val height: Int,
        val minX: Double,
        val maxX: Double,
        val minY: Double,
        val maxY: Double,
        val values: List<Double?>
    )

    fun interpolatePoint(
        queryX: Double,
        queryY: Double,
        points: List<SpatialPoint>,
        power: Double = 2.0,
        logEnergyMode: Boolean = false
    ): Double? {
        MathGuards.requireFinite(queryX, "queryX")
        MathGuards.requireFinite(queryY, "queryY")
        MathGuards.requirePositive(power, "power")

        val valid = points.filter {
            it.x.isFinite() && it.y.isFinite() && it.value.isFinite()
        }
        if (valid.isEmpty()) return null

        val distances = DoubleArray(valid.size) { i -> hypot(queryX - valid[i].x, queryY - valid[i].y) }
        val coincident = ArrayList<SpatialPoint>()
        for (i in valid.indices) {
            if (distances[i] <= COINCIDENT_EPSILON) {
                coincident.add(valid[i])
            }
        }
        if (coincident.isNotEmpty()) {
            if (coincident.size == 1) return coincident[0].value
            return if (logEnergyMode) {
                val maxV = coincident.maxOf { it.value }
                val meanRatio = coincident.sumOf { 10.0.pow((it.value - maxV) / 10.0) } / coincident.size
                MathGuards.requireFinite(maxV + 10.0 * log10(meanRatio), "coincidentEnergyMean")
            } else {
                MathGuards.requireFinite(coincident.sumOf { it.value } / coincident.size, "coincidentMean")
            }
        }

        val minD = distances.min()

        if (logEnergyMode) {
            val maxV = valid.maxOf { it.value }
            var weightSum = 0.0
            var weightedEnergyRatioSum = 0.0
            for (i in valid.indices) {
                val d = distances[i]
                val ratioD = if (minD.isInfinite() && d.isInfinite()) 1.0 else minD / d
                val w = ratioD.pow(power)
                weightSum += w
                weightedEnergyRatioSum += w * 10.0.pow((valid[i].value - maxV) / 10.0)
            }
            val ratio = MathGuards.safeDivide(weightedEnergyRatioSum, weightSum, "weightSum")
            return MathGuards.requireFinite(
                maxV + 10.0 * MathGuards.safeLog10(ratio, name = "energyRatio"),
                "idwEnergyValue"
            )
        } else {
            var weightSum = 0.0
            var weightedValueSum = 0.0
            for (i in valid.indices) {
                val d = distances[i]
                val ratioD = if (minD.isInfinite() && d.isInfinite()) 1.0 else minD / d
                val w = ratioD.pow(power)
                weightSum += w
                weightedValueSum += w * valid[i].value
            }
            return MathGuards.safeDivide(weightedValueSum, weightSum, "weightSum")
        }
    }

    fun interpolateGrid(
        minX: Double,
        maxX: Double,
        minY: Double,
        maxY: Double,
        cols: Int,
        rows: Int,
        points: List<SpatialPoint>,
        power: Double = 2.0,
        logEnergyMode: Boolean = false
    ): GridResult {
        MathGuards.requireFinite(minX, "minX")
        MathGuards.requireFinite(maxX, "maxX")
        MathGuards.requireFinite(minY, "minY")
        MathGuards.requireFinite(maxY, "maxY")
        if (minX >= maxX) {
            throw IllegalArgumentException("minX ($minX) must be < maxX ($maxX)")
        }
        if (minY >= maxY) {
            throw IllegalArgumentException("minY ($minY) must be < maxY ($maxY)")
        }
        if (cols < 1 || rows < 1) {
            throw IllegalArgumentException("Grid dimensions must be >= 1, got ${cols}x${rows}")
        }
        MathGuards.requirePositive(power, "power")

        val dx = (maxX - minX) / cols
        val dy = (maxY - minY) / rows
        val values = ArrayList<Double?>(cols * rows)

        for (r in 0 until rows) {
            val y = minY + (r + 0.5) * dy
            for (c in 0 until cols) {
                val x = minX + (c + 0.5) * dx
                values.add(
                    interpolatePoint(
                        queryX = x,
                        queryY = y,
                        points = points,
                        power = power,
                        logEnergyMode = logEnergyMode
                    )
                )
            }
        }

        return GridResult(
            width = cols,
            height = rows,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            values = values
        )
    }
}
