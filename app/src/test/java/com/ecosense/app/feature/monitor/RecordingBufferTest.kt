package com.ecosense.app.feature.monitor

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.sensors.SensorReadingEvent
import com.google.common.truth.Truth.assertThat
import kotlin.math.log10
import kotlin.math.pow
import org.junit.Test

class RecordingBufferTest {
    @Test
    fun longCaptureRetainsFullStatsAndBoundsStoredWindows() {
        val buffer = RecordingBuffer(maxWindows = 8)
        repeat(1_000) { index ->
            buffer.add(
                SensorReadingEvent(
                    PollutionType.NOISE, if (index % 2 == 0) 60.0 else 70.0, "dB(A)",
                    index * 1000L + 100, DataSource.SENSOR, calibrated = false, samplingDurationSec = 1.0
                ),
                startMs = 100L
            )
        }
        val summary = requireNotNull(buffer.summary())
        val expected = 10 * log10((10.0.pow(6) + 10.0.pow(7)) / 2)
        assertThat(summary.leq).isWithin(1e-9).of(expected)
        assertThat(summary.mean).isWithin(1e-9).of(65.0)
        assertThat(summary.min).isEqualTo(60.0)
        assertThat(summary.max).isEqualTo(70.0)
        assertThat(buffer.recentValues()).hasSize(24)
        assertThat(buffer.samples().size).isAtMost(8)
        assertThat(buffer.samples().sumOf { it.acousticSeconds ?: 0.0 }).isEqualTo(1000.0)
    }
}
