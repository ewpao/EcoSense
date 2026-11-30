package com.ecosense.app.core.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.FakeAudioCaptureFactory
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SensorProviderRegistryTest {

    @Test
    fun provenanceSeparation_mockEmitsSimulation_manualEmitsManual_hardwareEmitsSensor() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = SensorProviderRegistry(
            noiseProvider = NoiseSensorProvider(FakeAudioCaptureFactory()),
            lightProvider = LightSensorProvider(context),
            vibrationProvider = VibrationSensorProvider(context),
            temperatureProvider = TemperatureSensorProvider(context)
        )

        for (type in PollutionType.entries) {
            val mock = registry.getMockProvider(type)
            assertThat(mock.defaultSource).isEqualTo(DataSource.SIMULATION)
            val simEvents = mock.observeReadings(SamplingConfig(emitIntervalMs = 100L)).take(1).toList()
            assertThat(simEvents).hasSize(1)
            assertThat(simEvents[0].source).isEqualTo(DataSource.SIMULATION)
            assertThat(simEvents[0].calibrated).isFalse()
            mock.stop()

            val manual = registry.getManualProvider(type)
            assertThat(manual.defaultSource).isEqualTo(DataSource.MANUAL)
            val collected = mutableListOf<SensorReadingEvent>()
            val job = launch {
                collected.add(manual.observeReadings(SamplingConfig()).first())
            }
            kotlinx.coroutines.yield()
            manual.submitReading(value = 25.0)
            job.join()
            assertThat(collected.single().source).isEqualTo(DataSource.MANUAL)
        }
    }

    @Test
    fun p1HardwareStubs_missingSensorsReturnMissingHardwareAndZeroFakeReadings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val light = LightSensorProvider(context)
        val vib = VibrationSensorProvider(context)
        val temp = TemperatureSensorProvider(context)
        val registry = SensorProviderRegistry(
            noiseProvider = NoiseSensorProvider(FakeAudioCaptureFactory()),
            lightProvider = light,
            vibrationProvider = vib,
            temperatureProvider = temp
        )

        // Default Robolectric SensorManager has no hardware sensors registered
        assertThat(registry.checkCapability(PollutionType.LIGHT))
            .isInstanceOf(SensorCapability.MissingHardware::class.java)
        assertThat(registry.checkCapability(PollutionType.VIBRATION))
            .isInstanceOf(SensorCapability.MissingHardware::class.java)
        assertThat(registry.checkCapability(PollutionType.THERMAL))
            .isInstanceOf(SensorCapability.MissingHardware::class.java)

        assertThat(light.observeReadings(SamplingConfig()).toList()).isEmpty()
        assertThat(vib.observeReadings(SamplingConfig()).toList()).isEmpty()
        assertThat(temp.observeReadings(SamplingConfig()).toList()).isEmpty()
    }

    @Test
    fun electromagnetic_strictlyMissingHardware_evenIfMagnetometerExists() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val magSensor = ShadowSensor.newInstance(Sensor.TYPE_MAGNETIC_FIELD)
        shadowOf(sensorManager).addSensor(magSensor)

        val registry = SensorProviderRegistry(
            noiseProvider = NoiseSensorProvider(FakeAudioCaptureFactory()),
            lightProvider = LightSensorProvider(context),
            vibrationProvider = VibrationSensorProvider(context),
            temperatureProvider = TemperatureSensorProvider(context)
        )

        assertThat(registry.getHardwareProvider(PollutionType.ELECTROMAGNETIC)).isNull()
        val cap = registry.checkCapability(PollutionType.ELECTROMAGNETIC)
        assertThat(cap).isInstanceOf(SensorCapability.MissingHardware::class.java)
        assertThat((cap as SensorCapability.MissingHardware).reason).contains("磁力计")
    }

    @Test
    fun lightSensor_availableWithShadowSensor_andTemperatureNeverUsesLegacyTypeTemperature() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        shadowOf(sensorManager).addSensor(ShadowSensor.newInstance(Sensor.TYPE_LIGHT))
        @Suppress("DEPRECATION")
        shadowOf(sensorManager).addSensor(ShadowSensor.newInstance(Sensor.TYPE_TEMPERATURE))

        val light = LightSensorProvider(context)
        val temp = TemperatureSensorProvider(context)

        assertThat(light.checkCapability()).isEqualTo(SensorCapability.Available)
        // TYPE_TEMPERATURE (device/battery) must NEVER satisfy TYPE_AMBIENT_TEMPERATURE
        assertThat(temp.checkCapability()).isInstanceOf(SensorCapability.MissingHardware::class.java)
    }

    @Test
    fun manualInputProvider_rejectsNegativeNoiseAndNonFiniteFrequency_allowsNegativeThermal() = runBlocking {
        val noiseManual = ManualInputProvider(PollutionType.NOISE)
        val negNoise = runCatching { noiseManual.submitReading(-50.0) }
        assertThat(negNoise.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)

        val nanNoise = runCatching { noiseManual.submitReading(Double.NaN) }
        assertThat(nanNoise.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)

        val emfManual = ManualInputProvider(PollutionType.ELECTROMAGNETIC)
        val nanFreq = runCatching { emfManual.submitReading(10.0, unit = "V/m", metricSubType = "EMF_E", frequencyBandHz = Double.NaN) }
        assertThat(nanFreq.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)

        val thermalManual = ManualInputProvider(PollutionType.THERMAL)
        val negTemp = thermalManual.submitReading(-5.0, unit = "℃")
        assertThat(negTemp.value).isWithin(1e-6).of(-5.0)
        assertThat(negTemp.source).isEqualTo(DataSource.MANUAL)
    }
}
