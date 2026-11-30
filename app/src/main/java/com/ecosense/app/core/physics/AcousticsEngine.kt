package com.ecosense.app.core.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

object AcousticsEngine {

    const val DEFAULT_EPSILON = 1e-6

    // IEC 61672-1 analog A-weighting corner frequencies (Hz) & 1 kHz normalization gain
    private const val F1_HZ = 20.598997
    private const val F2_HZ = 107.65265
    private const val F3_HZ = 737.86223
    private const val F4_HZ = 12194.217
    private val G0 = 10.0.pow(1.9997 / 20.0)

    data class BiquadCoefficients(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    data class LeqSegment(
        val levelDb: Double,
        val durationSec: Double
    )

    data class AgcAnomalyResult(
        val isAnomalous: Boolean,
        val reason: String? = null
    )

    // Pre-verified IEC 61672-1 bilinear transform SOS cascades for standard audio rates
    private val SOS_44100 = listOf(
        BiquadCoefficients(
            b0 = 0.9970715877,
            b1 = -1.9941431754,
            b2 = 0.9970715877,
            a1 = -1.9941388813,
            a2 = 0.9941474694
        ),
        BiquadCoefficients(
            b0 = 0.9428306723,
            b1 = -1.8856613446,
            b2 = 0.9428306723,
            a1 = -1.8849012174,
            a2 = 0.8864214718
        ),
        BiquadCoefficients(
            b0 = 0.2720448621,
            b1 = 0.5440897242,
            b2 = 0.2720448621,
            a1 = -0.1405360824,
            a2 = 0.0049375976
        )
    )

    private val SOS_48000 = listOf(
        BiquadCoefficients(
            b0 = 0.9973090408,
            b1 = -1.9946180815,
            b2 = 0.9973090408,
            a1 = -1.9946144560,
            a2 = 0.9946217070
        ),
        BiquadCoefficients(
            b0 = 0.9472575660,
            b1 = -1.8945151319,
            b2 = 0.9472575660,
            a1 = -1.8938704947,
            a2 = 0.8951597691
        ),
        BiquadCoefficients(
            b0 = 0.2480148996,
            b1 = 0.4960297992,
            b2 = 0.2480148996,
            a1 = -0.2245584581,
            a2 = 0.0126066253
        )
    )

    fun normalizePcm16(samples: ShortArray): DoubleArray {
        return DoubleArray(samples.size) { i -> samples[i].toDouble() / 32768.0 }
    }

    fun detectClipping(
        samples: ShortArray,
        threshold: Int = 32760,
        consecutiveMaxCount: Int = 3
    ): Boolean {
        if (samples.isEmpty()) return false
        var consecutivePeak = 0
        for (s in samples) {
            val absSample = abs(s.toInt())
            if (absSample >= threshold) {
                return true
            }
            if (absSample >= 32767) {
                consecutivePeak++
                if (consecutivePeak >= consecutiveMaxCount) return true
            } else {
                consecutivePeak = 0
            }
        }
        return false
    }

    fun detectAgcAnomaly(
        windowDbfsHistory: DoubleArray,
        jumpThresholdDb: Double = 12.0
    ): AgcAnomalyResult {
        MathGuards.requirePositive(jumpThresholdDb, "jumpThresholdDb")
        val finite = windowDbfsHistory.filter { it.isFinite() }
        if (finite.size < 3) {
            return AgcAnomalyResult(isAnomalous = false, reason = null)
        }

        for (i in 1 until finite.size - 1) {
            val jump = abs(finite[i] - finite[i - 1])
            val plateau = abs(finite[i + 1] - finite[i])
            if (jump >= jumpThresholdDb && plateau < 0.8) {
                return AgcAnomalyResult(
                    isAnomalous = true,
                    reason = "检测到疑似自动增益(AGC)跳变或限幅，读数可能失真"
                )
            }
        }

        if (finite.size >= 10) {
            val mean = finite.average()
            val variance = finite.sumOf { (it - mean) * (it - mean) } / finite.size
            val stdDev = sqrt(variance)
            if (stdDev < 0.05 && mean > -60.0) {
                return AgcAnomalyResult(
                    isAnomalous = true,
                    reason = "检测到疑似自动增益(AGC)跳变或限幅，读数可能失真"
                )
            }
        }

        return AgcAnomalyResult(isAnomalous = false, reason = null)
    }

    fun computeRms(normalized: DoubleArray): Double {
        if (normalized.isEmpty()) {
            throw IllegalArgumentException("Normalized samples must not be empty")
        }
        var sumSq = 0.0
        for (i in normalized.indices) {
            val x = MathGuards.requireFinite(normalized[i], "normalized[$i]")
            sumSq += x * x
        }
        val meanSq = sumSq / normalized.size
        return MathGuards.requireFinite(sqrt(meanSq), "rms")
    }

    fun rmsToDbfs(rms: Double, epsilon: Double = DEFAULT_EPSILON): Double {
        MathGuards.requireNonNegative(rms, "rms")
        MathGuards.requirePositive(epsilon, "epsilon")
        return 20.0 * MathGuards.safeLog10(rms, minClamp = epsilon, name = "rms")
    }

    fun estimateSpl(dbfs: Double, calibrationOffsetDb: Double): Double {
        MathGuards.requireFinite(dbfs, "dbfs")
        MathGuards.requireFinite(calibrationOffsetDb, "calibrationOffsetDb")
        return MathGuards.requireFinite(dbfs + calibrationOffsetDb, "spl")
    }

    fun computeAWeightingBiquads(sampleRateHz: Int): List<BiquadCoefficients> {
        if (sampleRateHz <= 0) {
            throw IllegalArgumentException("sampleRateHz must be positive, got $sampleRateHz")
        }
        if (sampleRateHz == 44100) return SOS_44100
        if (sampleRateHz == 48000) return SOS_48000

        val c = 2.0 * sampleRateHz.toDouble()
        val w1 = 2.0 * PI * F1_HZ
        val w2 = 2.0 * PI * F2_HZ
        val w3 = 2.0 * PI * F3_HZ
        val w4 = 2.0 * PI * F4_HZ
        val cSq = c * c

        // SOS1: s^2 / (s + w1)^2
        val a01 = (c + w1) * (c + w1)
        val sos1 = BiquadCoefficients(
            b0 = cSq / a01,
            b1 = -2.0 * cSq / a01,
            b2 = cSq / a01,
            a1 = 2.0 * (w1 - c) * (c + w1) / a01,
            a2 = (w1 - c) * (w1 - c) / a01
        )

        // SOS2: s^2 / ((s + w2)(s + w3))
        val a02 = (c + w2) * (c + w3)
        val sos2 = BiquadCoefficients(
            b0 = cSq / a02,
            b1 = -2.0 * cSq / a02,
            b2 = cSq / a02,
            a1 = ((w2 - c) * (c + w3) + (c + w2) * (w3 - c)) / a02,
            a2 = (w2 - c) * (w3 - c) / a02
        )

        // SOS3: G0 * w4^2 / (s + w4)^2
        val a03 = (c + w4) * (c + w4)
        val g = G0 * w4 * w4
        val sos3 = BiquadCoefficients(
            b0 = g / a03,
            b1 = 2.0 * g / a03,
            b2 = g / a03,
            a1 = 2.0 * (w4 - c) * (c + w4) / a03,
            a2 = (w4 - c) * (w4 - c) / a03
        )

        return listOf(sos1, sos2, sos3)
    }

    /**
     * Applies IEC 61672-1 A-weighting digital filter using a 3-biquad Direct Form II Transposed
     * bilinear transform cascade. Note: pure bilinear transform matches Class 1 analog curve
     * within <0.04 dB up to 4 kHz and rolls off steeper near Nyquist at 44.1/48 kHz.
     */
    fun applyAWeighting(samples: DoubleArray, sampleRateHz: Int): DoubleArray {
        val biquads = computeAWeightingBiquads(sampleRateHz)
        if (samples.isEmpty()) return DoubleArray(0)

        val buffer = DoubleArray(samples.size)
        for (i in samples.indices) {
            buffer[i] = MathGuards.requireFinite(samples[i], "samples[$i]")
        }

        for (biquad in biquads) {
            var z1 = 0.0
            var z2 = 0.0
            val b0 = biquad.b0
            val b1 = biquad.b1
            val b2 = biquad.b2
            val a1 = biquad.a1
            val a2 = biquad.a2

            for (i in buffer.indices) {
                val x = buffer[i]
                val y = b0 * x + z1
                z1 = b1 * x - a1 * y + z2
                z2 = b2 * x - a2 * y
                buffer[i] = y
            }
        }
        return buffer
    }

    fun computeLeq(segments: List<LeqSegment>): Double {
        if (segments.isEmpty()) {
            throw IllegalArgumentException("Leq segments must not be empty")
        }
        var totalDuration = 0.0
        var maxLevel = Double.NEGATIVE_INFINITY
        for (i in segments.indices) {
            val seg = segments[i]
            val level = MathGuards.requireFinite(seg.levelDb, "segments[$i].levelDb")
            val duration = MathGuards.requirePositive(seg.durationSec, "segments[$i].durationSec")
            totalDuration += duration
            if (level > maxLevel) maxLevel = level
        }
        MathGuards.requirePositive(totalDuration, "totalDuration")

        var weightedRatioSum = 0.0
        for (seg in segments) {
            weightedRatioSum += 10.0.pow((seg.levelDb - maxLevel) / 10.0) * seg.durationSec
        }
        val energyRatio = MathGuards.safeDivide(weightedRatioSum, totalDuration, "totalDuration")
        return MathGuards.requireFinite(
            maxLevel + 10.0 * MathGuards.safeLog10(energyRatio, name = "energyRatio"),
            "Leq"
        )
    }
}
