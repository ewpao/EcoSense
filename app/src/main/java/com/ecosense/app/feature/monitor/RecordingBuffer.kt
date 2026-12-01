package com.ecosense.app.feature.monitor

import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.AccelerationSample
import com.ecosense.app.core.physics.VibrationAnalyzer
import com.ecosense.app.core.physics.VibrationWindow
import com.ecosense.app.core.sensors.SensorReadingEvent
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

internal data class RecordingSample(val offsetMs: Long, val value: Double, val acousticSeconds: Double?)

internal data class RecordingSummary(
    val min: Double, val max: Double, val mean: Double, val rms: Double, val leq: Double?
)

/** Keeps full-session statistics and a bounded timeline of measured windows. */
internal class RecordingBuffer(private val maxWindows: Int = 4096) {
    private val all = Stats()
    private val recent = ArrayDeque<Double>(24)
    private val windows = ArrayList<Window>()
    private val axes = ArrayDeque<AccelerationSample>(VibrationAnalyzer.MAX_SAMPLES)
    private var samplesSinceVibrationUpdate = 0
    private var intervalMs = 1000L
    private var lastOffset = 0L

    init {
        require(maxWindows >= 2)
    }

    fun add(event: SensorReadingEvent, startMs: Long): RecordingSummary {
        val duration = if (event.pollutionType == PollutionType.NOISE) {
            event.samplingDurationSec.takeIf { it.isFinite() && it > 0 } ?: 0.15
        } else {
            null
        }
        all.add(event.value, duration)
        if (recent.size == 24) recent.removeFirst()
        recent.addLast(event.value)
        event.acceleration?.let {
            if (axes.size == VibrationAnalyzer.MAX_SAMPLES) axes.removeFirst()
            axes.addLast(it)
            samplesSinceVibrationUpdate++
        }

        lastOffset = maxOf(lastOffset, event.timestampMs - startMs)
        var windowStart = lastOffset / intervalMs * intervalMs
        if (windows.lastOrNull()?.offsetMs != windowStart && windows.size == maxWindows) {
            // Gaps can leave every original window in a different bucket after a single pass.
            while (windows.size == maxWindows) widenWindows()
            windowStart = lastOffset / intervalMs * intervalMs
        }
        val window = windows.lastOrNull()?.takeIf { it.offsetMs == windowStart }
            ?: Window(windowStart, Stats()).also(windows::add)
        window.stats.add(event.value, duration)
        return requireNotNull(all.summary())
    }

    fun recentValues(): List<Double> = recent.toList()

    fun summary(): RecordingSummary? = all.summary()

    fun vibrationWindow(force: Boolean = false): VibrationWindow? {
        if (axes.isEmpty() || (!force && axes.size > 1 && samplesSinceVibrationUpdate < 16)) return null
        samplesSinceVibrationUpdate = 0
        return VibrationAnalyzer.analyze(axes.toList())
    }

    fun samples(): List<RecordingSample> = windows.map {
        RecordingSample(it.offsetMs, it.stats.leq() ?: it.stats.mean, it.stats.acousticSeconds.takeIf { seconds -> seconds > 0 })
    }

    private fun widenWindows() {
        intervalMs *= 2
        val old = windows.toList()
        windows.clear()
        for (window in old) {
            val offset = window.offsetMs / intervalMs * intervalMs
            val bucket = windows.lastOrNull()?.takeIf { it.offsetMs == offset }
                ?: Window(offset, Stats()).also(windows::add)
            bucket.stats.merge(window.stats)
        }
    }

    private data class Window(val offsetMs: Long, val stats: Stats)

    private class Stats {
        private var count = 0L
        private var min = Double.POSITIVE_INFINITY
        private var max = Double.NEGATIVE_INFINITY
        private var meanSquare = 0.0
        var mean = 0.0
            private set

        private var peakDb = Double.NEGATIVE_INFINITY
        private var relativeEnergy = 0.0
        var acousticSeconds = 0.0
            private set

        fun add(value: Double, duration: Double?) {
            mergeValues(1, value, value, value, value * value)
            if (duration != null) mergeEnergy(value, duration, duration)
        }

        fun merge(other: Stats) {
            if (other.count == 0L) return
            mergeValues(other.count, other.min, other.max, other.mean, other.meanSquare)
            if (other.acousticSeconds > 0) mergeEnergy(other.peakDb, other.relativeEnergy, other.acousticSeconds)
        }

        private fun mergeValues(n: Long, low: Double, high: Double, average: Double, averageSquare: Double) {
            count += n
            min = minOf(min, low)
            max = maxOf(max, high)
            val fraction = n.toDouble() / count
            mean += (average - mean) * fraction
            meanSquare += (averageSquare - meanSquare) * fraction
        }

        private fun mergeEnergy(peak: Double, energy: Double, seconds: Double) {
            val nextPeak = maxOf(peak, peakDb)
            relativeEnergy = relativeEnergy * 10.0.pow((peakDb - nextPeak) / 10.0) +
                energy * 10.0.pow((peak - nextPeak) / 10.0)
            peakDb = nextPeak
            acousticSeconds += seconds
        }

        fun leq(): Double? = if (acousticSeconds > 0) peakDb + 10.0 * log10(relativeEnergy / acousticSeconds) else null

        fun summary(): RecordingSummary? =
            if (count == 0L) null else RecordingSummary(min, max, mean, sqrt(meanSquare), leq())
    }
}
