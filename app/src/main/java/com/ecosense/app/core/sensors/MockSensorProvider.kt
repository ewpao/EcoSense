package com.ecosense.app.core.sensors

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class MockSensorProvider(
    override val pollutionType: PollutionType,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "mock_${pollutionType.name.lowercase()}"
    override val defaultSource: DataSource = DataSource.SIMULATION

    private val activeJob = AtomicReference<Job?>(null)
    private val stopRequested = AtomicBoolean(false)

    override fun checkCapability(): SensorCapability = SensorCapability.Available

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> = channelFlow {
        val currentJob = currentCoroutineContext()[Job]
        stopRequested.set(false)
        activeJob.set(currentJob)
        val intervalMs = config.emitIntervalMs.coerceIn(100L, 500L)
        var step = 0

        try {
            while (isActive && !stopRequested.get()) {
                val event = buildSimulatedReading(step++, config)
                send(event)
                delay(intervalMs)
            }
        } finally {
            activeJob.compareAndSet(currentJob, null)
        }
    }.flowOn(ioDispatcher)

    override suspend fun stop() {
        stopRequested.set(true)
        val job = activeJob.getAndSet(null)
        val callerJob = currentCoroutineContext()[Job]
        if (job != null && job !== callerJob) {
            job.cancelAndJoin()
        }
    }

    private fun buildSimulatedReading(step: Int, config: SamplingConfig): SensorReadingEvent {
        val phase = step * 0.45
        val wave = sin(phase)
        val now = clockMs()
        val durationSec = config.emitIntervalMs.coerceIn(100L, 500L) / 1000.0

        return when (pollutionType) {
            PollutionType.NOISE -> {
                val baseDb = 49.0 + 4.2 * wave + 1.5 * sin(phase * 2.1)
                val unit = if (config.aWeightingEnabled) "dB(A)" else "dB"
                val subType = if (config.aWeightingEnabled) "LAeq" else "SPL_RAW"
                val preview = List(48) { idx ->
                    (0.45 * sin(phase + idx * 0.28)).toFloat()
                }
                SensorReadingEvent(
                    pollutionType = PollutionType.NOISE,
                    value = baseDb,
                    unit = unit,
                    timestampMs = now,
                    source = DataSource.SIMULATION,
                    calibrated = false,
                    metricSubType = subType,
                    rawDbfs = baseDb - config.calibrationOffsetDb,
                    waveformPreview = preview,
                    samplingDurationSec = durationSec,
                    notes = "教学演示模拟数据（非真实麦克风实测）"
                )
            }
            PollutionType.LIGHT -> {
                val lx = 18.0 + 6.5 * wave
                SensorReadingEvent(
                    pollutionType = PollutionType.LIGHT,
                    value = lx,
                    unit = "lx",
                    timestampMs = now,
                    source = DataSource.SIMULATION,
                    calibrated = false,
                    metricSubType = "ILLUMINANCE_H",
                    samplingDurationSec = durationSec,
                    notes = "教学演示模拟照度（非真实光照传感器）"
                )
            }
            PollutionType.VIBRATION -> {
                val accel = 0.045 + 0.02 * abs(sin(phase * 1.3))
                SensorReadingEvent(
                    pollutionType = PollutionType.VIBRATION,
                    value = accel,
                    unit = "m/s²",
                    timestampMs = now,
                    source = DataSource.SIMULATION,
                    calibrated = false,
                    metricSubType = "RMS_ACCEL",
                    frequencyBandHz = 12.5,
                    samplingDurationSec = durationSec,
                    notes = "教学演示模拟振动加速度（仅供参考）"
                )
            }
            PollutionType.THERMAL -> {
                val temp = 24.2 + 1.1 * sin(phase * 0.5)
                SensorReadingEvent(
                    pollutionType = PollutionType.THERMAL,
                    value = temp,
                    unit = "℃",
                    timestampMs = now,
                    source = DataSource.SIMULATION,
                    calibrated = false,
                    metricSubType = "AMBIENT_TEMP",
                    samplingDurationSec = durationSec,
                    notes = "教学演示模拟环境温度"
                )
            }
            PollutionType.ELECTROMAGNETIC -> {
                val eField = 12.4 + 3.2 * sin(phase + PI / 4)
                SensorReadingEvent(
                    pollutionType = PollutionType.ELECTROMAGNETIC,
                    value = eField,
                    unit = "V/m",
                    timestampMs = now,
                    source = DataSource.SIMULATION,
                    calibrated = false,
                    metricSubType = "EMF_E",
                    frequencyBandHz = 50.0,
                    samplingDurationSec = durationSec,
                    notes = "教学演示模拟工频电场强度（非手机传感器实测）"
                )
            }
        }
    }
}
