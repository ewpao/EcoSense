package com.ecosense.app.core.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Ambient air temperature provider using ONLY [Sensor.TYPE_AMBIENT_TEMPERATURE].
 * Strictly prohibits using device battery or CPU thermal sensors as ambient air temperature.
 */
class TemperatureSensorProvider(
    private val context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "thermal_ambient_temperature"
    override val pollutionType: PollutionType = PollutionType.THERMAL
    override val defaultSource: DataSource = DataSource.SENSOR

    private val sensorManager: SensorManager?
        get() = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    override fun checkCapability(): SensorCapability {
        val manager = sensorManager
            ?: return SensorCapability.MissingHardware("系统传感器服务不可用")
        // STRICT: TYPE_AMBIENT_TEMPERATURE only — never TYPE_TEMPERATURE, battery, or CPU thermal zones.
        manager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)
            ?: return SensorCapability.MissingHardware(
                "当前设备无环境空气温度传感器 (TYPE_AMBIENT_TEMPERATURE)；禁止以电池或 CPU 温度替代"
            )
        return SensorCapability.Available
    }

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> {
        val manager = sensorManager ?: return emptyFlow()
        val sensor = manager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE) ?: return emptyFlow()

        return callbackFlow {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val tempC = event.values.firstOrNull()?.toDouble() ?: return
                    if (!tempC.isFinite()) return
                    trySend(
                        SensorReadingEvent(
                            pollutionType = PollutionType.THERMAL,
                            value = tempC,
                            unit = "℃",
                            timestampMs = clockMs(),
                            source = DataSource.SENSOR,
                            calibrated = false,
                            metricSubType = "AMBIENT_TEMP",
                            notes = "仅采集 TYPE_AMBIENT_TEMPERATURE 环境空气温度"
                        )
                    )
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            awaitClose {
                manager.unregisterListener(listener)
            }
        }
    }

    override suspend fun stop() = Unit
}
