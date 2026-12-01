package com.ecosense.app.core.sensors

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.AccelerationSample
import kotlinx.coroutines.flow.Flow

sealed interface SensorCapability {
    data object Available : SensorCapability
    data class MissingHardware(val reason: String) : SensorCapability
    data class PermissionRequired(
        val permission: String,
        val rationale: String
    ) : SensorCapability
}

data class SamplingConfig(
    val sampleRateHz: Int = 44100,
    val emitIntervalMs: Long = 150L,
    val windowDurationMs: Long = 200L,
    val ringBufferCapacitySamples: Int = 44100,
    val calibrationOffsetDb: Double = 90.0,
    val isCalibrated: Boolean = false,
    val aWeightingEnabled: Boolean = true,
    val pointId: String? = null,
    val saveRawAudio: Boolean = false
)

data class SensorReadingEvent(
    val pollutionType: PollutionType,
    val value: Double,
    val unit: String,
    val timestampMs: Long,
    val source: DataSource,
    val calibrated: Boolean,
    val metricSubType: String = "",
    val rawDbfs: Double? = null,
    val rms: Double? = null,
    val waveformPreview: List<Float> = emptyList(),
    val clippingDetected: Boolean = false,
    val agcAnomalyDetected: Boolean = false,
    val anomalyMessage: String? = null,
    val audioSourceInfo: String? = null,
    val samplingDurationSec: Double = 0.0,
    val frequencyBandHz: Double? = null,
    val notes: String? = null,
    val acceleration: AccelerationSample? = null
)

interface SensorProvider {
    val providerId: String
    val pollutionType: PollutionType
    val defaultSource: DataSource

    fun checkCapability(): SensorCapability
    fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent>
    suspend fun stop()
}

class SensorProviderRegistry(
    private val noiseProvider: NoiseSensorProvider,
    private val lightProvider: LightSensorProvider,
    private val vibrationProvider: VibrationSensorProvider,
    private val temperatureProvider: TemperatureSensorProvider,
    private val mockProviders: Map<PollutionType, MockSensorProvider> = PollutionType.entries.associateWith {
        MockSensorProvider(it)
    },
    private val manualProviders: Map<PollutionType, ManualInputProvider> = PollutionType.entries.associateWith {
        ManualInputProvider(it)
    }
) {

    fun getHardwareProvider(type: PollutionType): SensorProvider? = when (type) {
        PollutionType.NOISE -> noiseProvider
        PollutionType.LIGHT -> lightProvider
        PollutionType.VIBRATION -> vibrationProvider
        PollutionType.THERMAL -> temperatureProvider
        // Strictly prohibited: phone magnetometers cannot measure RF/power-frequency EMF pollution.
        PollutionType.ELECTROMAGNETIC -> null
    }

    fun getMockProvider(type: PollutionType): MockSensorProvider =
        mockProviders.getValue(type)

    fun getManualProvider(type: PollutionType): ManualInputProvider =
        manualProviders.getValue(type)

    fun checkCapability(type: PollutionType): SensorCapability {
        if (type == PollutionType.ELECTROMAGNETIC) {
            return SensorCapability.MissingHardware(
                reason = EMF_HARDWARE_PROHIBITED_REASON
            )
        }
        return getHardwareProvider(type)?.checkCapability()
            ?: SensorCapability.MissingHardware("未注册 ${type.labelZh} 硬件传感器")
    }

    fun allProviders(): List<SensorProvider> = buildList {
        add(noiseProvider)
        add(lightProvider)
        add(vibrationProvider)
        add(temperatureProvider)
        addAll(mockProviders.values)
        addAll(manualProviders.values)
    }

    companion object {
        const val EMF_HARDWARE_PROHIBITED_REASON =
            "手机磁力计不可用于射频或工频电磁辐射测量，请手动录入外部专业仪器读数"
    }
}
