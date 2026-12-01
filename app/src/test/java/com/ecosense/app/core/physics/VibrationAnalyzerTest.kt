package com.ecosense.app.core.physics

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VibrationAnalyzerTest {
    @Test
    fun calibratedTimeGridFindsSignedAxisToneWithinOneBin() {
        val frequency = 7.35
        val samples = List(256) { index ->
            val elapsed = index * 20_000_000L + if (index % 2 == 0) 0L else 700_000L
            val phase = 2 * PI * frequency * elapsed / 1e9
            AccelerationSample(2_000_000_000L + elapsed, 0.2 * sin(phase), 1.7 * sin(phase), 9.7)
        }
        val result = VibrationAnalyzer.analyze(samples)
        val spectrum = requireNotNull(result.spectrum)
        assertThat(result.unavailable).isNull()
        assertThat(spectrum.peakAxis).isEqualTo(1)
        assertThat(spectrum.peakHz!!).isWithin(spectrum.resolutionHz).of(frequency)
        assertThat(spectrum.sampleRateHz).isWithin(0.1).of(50.0)
        assertThat(spectrum.axes[1].max()).isGreaterThan(1.4)
        assertThat(spectrum.axes[2].max()).isLessThan(1e-9)
    }

    @Test
    fun rejectsShortDuplicateJitteredAndInterruptedTimeWindows() {
        fun samples(time: (Int) -> Long) = List(128) { index ->
            AccelerationSample(time(index), sin(index.toDouble()), 0.0, 0.0)
        }
        val stable = samples { it * 20_000_000L }
        assertThat(VibrationAnalyzer.analyze(stable.take(40)).unavailable).contains("不足")
        assertThat(VibrationAnalyzer.analyze(samples { if (it == 1) 0L else it * 20_000_000L }).unavailable).contains("时间戳")
        val jittered = samples { it * 20_000_000L + if (it % 2 == 0) 0 else 9_000_000L }
        assertThat(VibrationAnalyzer.analyze(jittered).unavailable).contains("波动")
        val interrupted = samples { it * 20_000_000L + if (it < 64) 0 else 160_000_000L }
        assertThat(VibrationAnalyzer.analyze(interrupted).unavailable).contains("断档")
        val constant = stable.map { it.copy(x = 1.0) }
        assertThat(VibrationAnalyzer.analyze(constant).spectrum?.peakHz).isNull()
    }
}
