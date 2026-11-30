package com.ecosense.app.core.sensors

import android.Manifest
import com.ecosense.app.FakeAudioCaptureFactory
import com.ecosense.app.FakeAudioCaptureSession
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class NoiseSensorProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun checkCapability_reportsPermissionMissingHardwareAndAvailable() {
        val factory = FakeAudioCaptureFactory(hasPermission = false, hasHardware = true)
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val permCap = provider.checkCapability()
        assertThat(permCap).isInstanceOf(SensorCapability.PermissionRequired::class.java)
        assertThat((permCap as SensorCapability.PermissionRequired).permission)
            .isEqualTo(Manifest.permission.RECORD_AUDIO)

        factory.hasHardware = false
        assertThat(provider.checkCapability()).isInstanceOf(SensorCapability.MissingHardware::class.java)

        factory.hasHardware = true
        factory.hasPermission = true
        assertThat(provider.checkCapability()).isEqualTo(SensorCapability.Available)
    }

    @Test
    fun observeReadings_1kHzSine_computesAWeightedLaeqAndCalibrationSpl_andNeverWritesPcmFiles() = runBlocking {
        // 1 kHz sine with amplitude 0.1 -> RMS ~ 0.07071 -> dBFS ~ -23.01 dBFS -> + 90 dB = ~66.99 dB(A)
        val sineChunk = FakeAudioCaptureFactory.generateSinePcm16(
            freqHz = 1000.0,
            amplitude = 0.1,
            sampleRateHz = 44100,
            sampleCount = 8820
        )
        val factory = FakeAudioCaptureFactory {
            FakeAudioCaptureSession(
                reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                    repeat(5) { add(FakeAudioCaptureSession.ReadResult.Samples(sineChunk)) }
                },
                actualSampleRateHz = 44100
            )
        }
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val events = provider.observeReadings(
            SamplingConfig(
                sampleRateHz = 44100,
                emitIntervalMs = 150L,
                windowDurationMs = 200L,
                calibrationOffsetDb = 90.0,
                isCalibrated = false,
                aWeightingEnabled = true,
                saveRawAudio = true // Provider must strictly enforce false
            )
        ).take(2).toList()

        assertThat(events).hasSize(2)
        val first = events[0]
        assertThat(first.pollutionType).isEqualTo(PollutionType.NOISE)
        assertThat(first.source).isEqualTo(DataSource.SENSOR)
        assertThat(first.unit).isEqualTo("dB(A)")
        assertThat(first.metricSubType).isEqualTo("LAeq")
        assertThat(first.calibrated).isFalse()
        assertThat(first.rawDbfs!!).isWithin(0.5).of(-23.01)
        assertThat(first.value).isWithin(0.5).of(66.99)
        assertThat(first.waveformPreview.size).isAtMost(512)
        assertThat(first.waveformPreview.min()).isLessThan(0f)
        assertThat(first.waveformPreview.max()).isGreaterThan(0f)
        assertThat(tempFolder.root.listFiles()).isEmpty()

        val session = factory.createdSessions.single()
        assertThat(session.stopCount.get()).isEqualTo(1)
        assertThat(session.releaseCount.get()).isEqualTo(1)
    }

    @Test
    fun observeReadings_unweightedMode_emitsDbAndSplRaw() = runBlocking {
        val sineChunk = FakeAudioCaptureFactory.generateSinePcm16(
            freqHz = 100.0, // A-weighting attenuates 100 Hz by ~19.1 dB; unweighted stays flat
            amplitude = 0.1,
            sampleRateHz = 44100,
            sampleCount = 8820
        )
        val factory = FakeAudioCaptureFactory {
            FakeAudioCaptureSession(
                reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                    repeat(3) { add(FakeAudioCaptureSession.ReadResult.Samples(sineChunk)) }
                },
                actualSampleRateHz = 44100
            )
        }
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val events = provider.observeReadings(
            SamplingConfig(
                sampleRateHz = 44100,
                aWeightingEnabled = false,
                calibrationOffsetDb = 90.0
            )
        ).take(1).toList()

        assertThat(events[0].unit).isEqualTo("dB")
        assertThat(events[0].metricSubType).isEqualTo("SPL_RAW")
        assertThat(abs(events[0].value - 66.99)).isLessThan(0.5)
    }

    @Test
    fun observeReadings_detectsClippingAndAgcJumpPlateau() = runBlocking {
        val clippedChunk = ShortArray(7056) { Short.MAX_VALUE }
        val quietChunk = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.01, 44100, 7056)
        val loudPlateauChunk = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.25, 44100, 7056)

        val factory = FakeAudioCaptureFactory {
            FakeAudioCaptureSession(
                reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                    add(FakeAudioCaptureSession.ReadResult.Samples(quietChunk))
                    add(FakeAudioCaptureSession.ReadResult.Samples(quietChunk))
                    add(FakeAudioCaptureSession.ReadResult.Samples(loudPlateauChunk))
                    add(FakeAudioCaptureSession.ReadResult.Samples(loudPlateauChunk))
                    add(FakeAudioCaptureSession.ReadResult.Samples(loudPlateauChunk))
                    add(FakeAudioCaptureSession.ReadResult.Samples(clippedChunk))
                }
            )
        }
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val events = provider.observeReadings(
            SamplingConfig(sampleRateHz = 44100, emitIntervalMs = 150L, windowDurationMs = 150L)
        ).take(6).toList()

        assertThat(events.any { it.agcAnomalyDetected }).isTrue()
        assertThat(events.last().clippingDetected).isTrue()
    }

    @Test
    fun lifecycleCleanup_stopsAndReleasesOnce_onStop_onCancel_andOnReadError() = runBlocking {
        // 1. provider.stop()
        val factoryStop = FakeAudioCaptureFactory()
        val providerStop = NoiseSensorProvider(factoryStop, ioDispatcher = Dispatchers.Default)
        val job1 = launch {
            providerStop.observeReadings(SamplingConfig()).collect {}
        }
        while (factoryStop.createdSessions.isEmpty() || factoryStop.createdSessions[0].startCount.get() == 0) {
            kotlinx.coroutines.delay(5)
        }
        providerStop.stop()
        providerStop.stop() // idempotent
        job1.join()
        assertThat(factoryStop.createdSessions.single().stopCount.get()).isEqualTo(1)
        assertThat(factoryStop.createdSessions.single().releaseCount.get()).isEqualTo(1)

        // 2. collector job cancellation
        val factoryCancel = FakeAudioCaptureFactory()
        val providerCancel = NoiseSensorProvider(factoryCancel, ioDispatcher = Dispatchers.Default)
        val job2 = launch {
            providerCancel.observeReadings(SamplingConfig()).collect {}
        }
        while (factoryCancel.createdSessions.isEmpty() || factoryCancel.createdSessions[0].startCount.get() == 0) {
            kotlinx.coroutines.delay(5)
        }
        job2.cancel()
        job2.join()
        assertThat(factoryCancel.createdSessions.single().stopCount.get()).isEqualTo(1)
        assertThat(factoryCancel.createdSessions.single().releaseCount.get()).isEqualTo(1)

        // 3. read() < 0 error
        val factoryErr = FakeAudioCaptureFactory {
            FakeAudioCaptureSession(
                reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                    add(FakeAudioCaptureSession.ReadResult.ErrorCode(-3))
                }
            )
        }
        val providerErr = NoiseSensorProvider(factoryErr, ioDispatcher = Dispatchers.Default)
        val emitted = providerErr.observeReadings(SamplingConfig()).toList()
        assertThat(emitted).isEmpty()
        assertThat(factoryErr.createdSessions.single().stopCount.get()).isEqualTo(1)
        assertThat(factoryErr.createdSessions.single().releaseCount.get()).isEqualTo(1)
    }

    @Test
    fun pcmRingBuffer_guardsNegativeOffsetAndIntOverflow() {
        val rb = PcmRingBuffer(256)
        rb.write(shortArrayOf(1, 2, 3), -1, 2)
        assertThat(rb.size()).isEqualTo(0)

        rb.write(shortArrayOf(11, 22, 33, 44), 1, Int.MAX_VALUE)
        assertThat(rb.size()).isEqualTo(3)
        assertThat(rb.readLatest(3).toList()).containsExactly(22.toShort(), 33.toShort(), 44.toShort()).inOrder()

        rb.write(shortArrayOf(55, 66), 5, 2)
        assertThat(rb.size()).isEqualTo(3)
    }

    @Test
    fun observeReadings_whenCreateSessionThrows_clearsActiveJobAndAllowsNextSession() = runBlocking {
        var shouldThrow = true
        val sineChunk = FakeAudioCaptureFactory.generateSinePcm16(1000.0, 0.1, 44100, 8820)
        val factory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
                if (shouldThrow) {
                    throw IllegalStateException("AudioRecord init failed")
                }
                return FakeAudioCaptureSession(
                    reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                        repeat(3) { add(FakeAudioCaptureSession.ReadResult.Samples(sineChunk)) }
                    },
                    actualSampleRateHz = sampleRateHz
                )
            }
        }
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val firstResult = runCatching {
            provider.observeReadings(SamplingConfig()).toList()
        }
        assertThat(firstResult.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        assertThat(provider.hasActiveJobForTests()).isFalse()

        shouldThrow = false
        val events = provider.observeReadings(SamplingConfig()).take(1).toList()
        assertThat(events).hasSize(1)
        assertThat(provider.hasActiveJobForTests()).isFalse()
    }

    @Test
    fun observeReadings_whenReadReturnsZero_backsOffWithoutBusySpin() = runBlocking {
        val readCalls = AtomicInteger(0)
        val stopCount = AtomicInteger(0)
        val releaseCount = AtomicInteger(0)
        val zeroReadSession = object : AudioCaptureSession {
            override val audioSourceName: String = "UNPROCESSED"
            override val isUnprocessed: Boolean = true
            override val actualSampleRateHz: Int = 44100
            override fun startRecording() = Unit
            override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
                readCalls.incrementAndGet()
                return 0
            }
            override fun stop() {
                stopCount.incrementAndGet()
            }
            override fun release() {
                releaseCount.incrementAndGet()
            }
        }
        val factory = object : AudioCaptureFactory {
            override fun hasRecordAudioPermission(): Boolean = true
            override fun hasMicrophoneHardware(): Boolean = true
            override fun isUnprocessedSupported(): Boolean = true
            override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession = zeroReadSession
        }
        val provider = NoiseSensorProvider(factory, ioDispatcher = Dispatchers.Default)

        val job = launch {
            provider.observeReadings(SamplingConfig()).collect {}
        }
        delay(60L)
        provider.stop()
        job.join()

        assertThat(readCalls.get()).isAtLeast(1)
        assertThat(readCalls.get()).isAtMost(30)
        assertThat(stopCount.get()).isEqualTo(1)
        assertThat(releaseCount.get()).isEqualTo(1)
    }
}
