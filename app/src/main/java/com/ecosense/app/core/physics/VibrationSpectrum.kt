package com.ecosense.app.core.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class AccelerationSample(val timeNanos: Long, val x: Double, val y: Double, val z: Double) {
    fun axis(index: Int): Double = when (index) {
        0 -> x
        1 -> y
        else -> z
    }
}

data class VibrationSpectrum(
    val sampleRateHz: Double,
    val resolutionHz: Double,
    val axes: List<List<Double>>,
    val peakAxis: Int?,
    val peakHz: Double?
)

data class VibrationWindow(
    val samples: List<AccelerationSample>,
    val spectrum: VibrationSpectrum? = null,
    val unavailable: String? = null
)

internal object VibrationAnalyzer {
    const val MIN_SAMPLES = 128
    const val MAX_SAMPLES = 256

    fun analyze(samples: List<AccelerationSample>): VibrationWindow {
        val count = if (samples.size >= MAX_SAMPLES) MAX_SAMPLES else MIN_SAMPLES
        val window = samples.takeLast(count)
        fun unavailable(reason: String) = VibrationWindow(window, unavailable = reason)
        if (window.size < count) return unavailable("有效采样不足，需要至少 $MIN_SAMPLES 个连续点。")
        val spacing = window.zipWithNext { a, b -> (b.timeNanos - a.timeNanos).toDouble() }
        if (spacing.any { it <= 0.0 }) return unavailable("采样时间戳不连续。")
        val dt = spacing.average()
        val jitter = sqrt(spacing.sumOf { (it / dt - 1.0) * (it / dt - 1.0) } / spacing.size)
        if (spacing.max() > dt * 2.0) return unavailable("采样窗口存在断档，请继续采集。")
        if (jitter > 0.20 || spacing.min() < dt * 0.50) return unavailable("采样间隔波动过大，频谱暂不可用。")
        val relativeTimes = window.map { (it.timeNanos - window.first().timeNanos).toDouble() }
        val rate = 1e9 / dt
        val resolution = rate / count
        val hann = DoubleArray(count) { 0.5 * (1 - cos(2 * PI * it / (count - 1))) }
        val gain = hann.sum()
        val spectra = (0..2).map { axis ->
            var right = 1
            val values = DoubleArray(count) { index ->
                val time = index * dt
                while (right < count - 1 && relativeTimes[right] < time) right++
                val a = window[right - 1].axis(axis)
                val b = window[right].axis(axis)
                val t = ((time - relativeTimes[right - 1]) / spacing[right - 1]).coerceIn(0.0, 1.0)
                a + (b - a) * t
            }
            val mean = values.average()
            val real = DoubleArray(count) { (values[it] - mean) * hann[it] }
            val imaginary = DoubleArray(count)
            fft(real, imaginary)
            List(count / 2 + 1) { index ->
                if (index == 0) 0.0 else hypot(real[index], imaginary[index]) *
                    (if (index == count / 2) 1.0 else 2.0) / gain
            }
        }
        val peakIndices = spectra.map { spectrum -> (1 until spectrum.lastIndex).maxBy { spectrum[it] } }
        val axis = spectra.indices.maxBy { spectra[it][peakIndices[it]] }
        val bin = peakIndices[axis]
        val dominant = spectra[axis][bin]
        val floor = spectra[axis].drop(1).sorted()[count / 4]
        val hasPeak = dominant > maxOf(1e-5, floor * 4) && dominant >= spectra[axis].last()
        val peak = if (hasPeak) {
            val left = spectra[axis][bin - 1]
            val right = spectra[axis][bin + 1]
            val denominator = left - 2 * dominant + right
            val adjusted = if (abs(denominator) > 1e-12) (0.5 * (left - right) / denominator).coerceIn(-0.5, 0.5) else 0.0
            (bin + adjusted) * resolution
        } else null
        return VibrationWindow(window, VibrationSpectrum(rate, resolution, spectra, axis.takeIf { hasPeak }, peak),
            if (hasPeak) null else "窗口内没有可辨认的主峰。")
    }

    private fun fft(real: DoubleArray, imaginary: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val temporary = real[i]
                real[i] = real[j]
                real[j] = temporary
            }
        }
        var span = 2
        while (span <= n) {
            for (offset in 0 until span / 2) {
                val angle = -2 * PI * offset / span
                val wr = cos(angle)
                val wi = sin(angle)
                for (low in offset until n step span) {
                    val high = low + span / 2
                    val r = wr * real[high] - wi * imaginary[high]
                    val im = wr * imaginary[high] + wi * real[high]
                    real[high] = real[low] - r
                    imaginary[high] = imaginary[low] - im
                    real[low] += r
                    imaginary[low] += im
                }
            }
            span *= 2
        }
    }
}
