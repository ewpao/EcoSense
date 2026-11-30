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
import kotlin.math.sqrt

class VibrationSensorProvider(
    private val context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "vibration_accel_sensor"
    override val pollutionType: PollutionType = PollutionType.VIBRATION
    override val defaultSource: DataSource = DataSource.SENSOR

    private val sensorManager: SensorManager?
        get() = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private fun resolveSensor(manager: SensorManager): Sensor? {
        return manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    override fun checkCapability(): SensorCapability {
        val manager = sensorManager
            ?: return SensorCapability.MissingHardware("系统传感器服务不可用")
        resolveSensor(manager)
            ?: return SensorCapability.MissingHardware("当前设备无线性加速度或三轴加速度传感器")
        return SensorCapability.Available
    }

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> {
        val manager = sensorManager ?: return emptyFlow()
        val sensor = resolveSensor(manager) ?: return emptyFlow()
        val usesRawAccelerometer = sensor.type == Sensor.TYPE_ACCELEROMETER

        return callbackFlow {
            val gravity = DoubleArray(3)
            var initialized = false
            val alpha = 0.8

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.values.size < 3) return
                    val x = event.values[0].toDouble()
                    val y = event.values[1].toDouble()
                    val z = event.values[2].toDouble()
                    if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return

                    val resultant = if (usesRawAccelerometer) {
                        if (!initialized) {
                            gravity[0] = x
                            gravity[1] = y
                            gravity[2] = z
                            initialized = true
                        } else {
                            gravity[0] = alpha * gravity[0] + (1.0 - alpha) * x
                            gravity[1] = alpha * gravity[1] + (1.0 - alpha) * y
                            gravity[2] = alpha * gravity[2] + (1.0 - alpha) * z
                        }
                        val lx = x - gravity[0]
                        val ly = y - gravity[1]
                        val lz = z - gravity[2]
                        sqrt(lx * lx + ly * ly + lz * lz)
                    } else {
                        sqrt(x * x + y * y + z * z)
                    }

                    trySend(
                        SensorReadingEvent(
                            pollutionType = PollutionType.VIBRATION,
                            value = resultant,
                            unit = "m/s²",
                            timestampMs = clockMs(),
                            source = DataSource.SENSOR,
                            calibrated = false,
                            metricSubType = "ACCEL_RESULTANT",
                            notes = "手机加速度传感器数据仅为参考测量，不可直接按 GB 10070 铅垂 Z 振级评价"
                        )
                    )
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            awaitClose {
                manager.unregisterListener(listener)
            }
        }
    }

    override suspend fun stop() = Unit
}
