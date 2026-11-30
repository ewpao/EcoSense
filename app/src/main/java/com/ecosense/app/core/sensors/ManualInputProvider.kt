package com.ecosense.app.core.sensors

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class ManualInputProvider(
    override val pollutionType: PollutionType,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "manual_${pollutionType.name.lowercase()}"
    override val defaultSource: DataSource = DataSource.MANUAL

    private val readingsFlow = MutableSharedFlow<SensorReadingEvent>(
        replay = 0,
        extraBufferCapacity = 16
    )

    override fun checkCapability(): SensorCapability = SensorCapability.Available

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> =
        readingsFlow.asSharedFlow()

    suspend fun submitReading(
        value: Double,
        unit: String = pollutionType.defaultUnit,
        metricSubType: String = defaultMetricSubType(pollutionType),
        calibrated: Boolean = true,
        frequencyBandHz: Double? = null,
        notes: String? = null
    ): SensorReadingEvent {
        require(value.isFinite()) { "手动录入数值必须为有限实数" }
        if (pollutionType != PollutionType.THERMAL) {
            require(value >= 0.0) { "${pollutionType.labelZh}物理量数值不能为负" }
        }
        if (frequencyBandHz != null) {
            require(frequencyBandHz.isFinite() && frequencyBandHz > 0.0) { "频率必须为有效正实数" }
        }
        val event = SensorReadingEvent(
            pollutionType = pollutionType,
            value = value,
            unit = unit,
            timestampMs = clockMs(),
            source = DataSource.MANUAL,
            calibrated = calibrated,
            metricSubType = metricSubType,
            frequencyBandHz = frequencyBandHz,
            samplingDurationSec = 1.0,
            notes = notes
        )
        readingsFlow.emit(event)
        return event
    }

    override suspend fun stop() {
        // Stateless event channel; no hardware resource held.
    }

    companion object {
        fun defaultMetricSubType(type: PollutionType): String = when (type) {
            PollutionType.NOISE -> "LAeq"
            PollutionType.LIGHT -> "ILLUMINANCE_V"
            PollutionType.VIBRATION -> "VLZ"
            PollutionType.THERMAL -> "AMBIENT_TEMP_INDOOR"
            PollutionType.ELECTROMAGNETIC -> "EMF_E"
        }
    }
}
