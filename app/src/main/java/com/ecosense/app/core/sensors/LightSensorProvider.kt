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

class LightSensorProvider(
    private val context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "light_sensor_type_light"
    override val pollutionType: PollutionType = PollutionType.LIGHT
    override val defaultSource: DataSource = DataSource.SENSOR

    private val sensorManager: SensorManager?
        get() = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    override fun checkCapability(): SensorCapability {
        val manager = sensorManager
            ?: return SensorCapability.MissingHardware("系统传感器服务不可用")
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
            ?: return SensorCapability.MissingHardware("当前设备无环境光传感器 (TYPE_LIGHT)")
        return SensorCapability.Available
    }

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> {
        val manager = sensorManager ?: return emptyFlow()
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return emptyFlow()

        return callbackFlow {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val lux = event.values.firstOrNull()?.toDouble() ?: return
                    if (!lux.isFinite() || lux < 0.0) return
                    trySend(
                        SensorReadingEvent(
                            pollutionType = PollutionType.LIGHT,
                            value = lux,
                            unit = "lx",
                            timestampMs = clockMs(),
                            source = DataSource.SENSOR,
                            calibrated = false,
                            metricSubType = "ILLUMINANCE_H",
                            notes = "手机水平环境照度仅供参考，判定光污染需结合照射方向与窗外垂直面 Ev"
                        )
                    )
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            awaitClose {
                manager.unregisterListener(listener)
            }
        }
    }

    override suspend fun stop() = Unit
}
