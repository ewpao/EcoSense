package com.ecosense.app.core.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.AcousticsEngine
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
import kotlin.math.max
import kotlin.math.min

interface AudioCaptureSession {
    val audioSourceName: String
    val isUnprocessed: Boolean
    val actualSampleRateHz: Int

    fun startRecording()
    fun read(buffer: ShortArray, offset: Int, size: Int): Int
    fun stop()
    fun release()
}

interface AudioCaptureFactory {
    fun hasRecordAudioPermission(): Boolean
    fun hasMicrophoneHardware(): Boolean
    fun isUnprocessedSupported(): Boolean
    fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession
}

class AndroidAudioCaptureFactory(
    private val context: Context
) : AudioCaptureFactory {

    override fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun hasMicrophoneHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
    }

    override fun isUnprocessedSupported(): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false
        return audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    }

    @SuppressLint("MissingPermission")
    override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBytes = AudioRecord.getMinBufferSize(sampleRateHz, channelConfig, encoding)
        if (minBytes == AudioRecord.ERROR || minBytes == AudioRecord.ERROR_BAD_VALUE) {
            throw IllegalStateException("AudioRecord.getMinBufferSize failed for ${sampleRateHz}Hz")
        }
        val bufferBytes = max(minBytes, bufferSizeInShorts * 2)

        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add(MediaRecorder.AudioSource.UNPROCESSED to "UNPROCESSED")
            }
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION")
            add(MediaRecorder.AudioSource.MIC to "MIC")
        }

        var lastFailure: Throwable? = null
        for ((sourceInt, sourceName) in candidates) {
            var record: AudioRecord? = null
            try {
                record = AudioRecord(sourceInt, sampleRateHz, channelConfig, encoding, bufferBytes)
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    val isUnprocessed = sourceInt == MediaRecorder.AudioSource.UNPROCESSED
                    return AndroidAudioCaptureSession(
                        audioRecord = record,
                        audioSourceName = sourceName,
                        isUnprocessed = isUnprocessed,
                        actualSampleRateHz = record.sampleRate.takeIf { it > 0 } ?: sampleRateHz
                    )
                }
                record.release()
            } catch (t: Throwable) {
                lastFailure = t
                try {
                    record?.release()
                } catch (_: Throwable) {
                }
            }
        }
        throw IllegalStateException("无法初始化任何麦克风音频源", lastFailure)
    }
}

private class AndroidAudioCaptureSession(
    private val audioRecord: AudioRecord,
    override val audioSourceName: String,
    override val isUnprocessed: Boolean,
    override val actualSampleRateHz: Int
) : AudioCaptureSession {
    override fun startRecording() {
        audioRecord.startRecording()
    }

    override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
        return audioRecord.read(buffer, offset, size)
    }

    override fun stop() {
        if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            audioRecord.stop()
        }
    }

    override fun release() {
        audioRecord.release()
    }
}

/**
 * Bounded in-memory ring buffer for short-term PCM16 analysis.
 * Strictly transient in RAM — raw PCM samples are NEVER written to disk.
 */
internal class PcmRingBuffer(capacitySamples: Int) {
    private val buffer = ShortArray(capacitySamples.coerceAtLeast(256))
    private var writeIndex = 0
    private var filledSize = 0

    val capacity: Int get() = buffer.size

    @Synchronized
    fun write(samples: ShortArray, offset: Int, length: Int) {
        if (length <= 0 || offset < 0 || offset >= samples.size) return
        val safeLength = min(length, samples.size - offset)
        val end = offset + safeLength
        for (i in offset until end) {
            buffer[writeIndex] = samples[i]
            writeIndex = (writeIndex + 1) % buffer.size
            if (filledSize < buffer.size) {
                filledSize++
            }
        }
    }

    @Synchronized
    fun readLatest(requestedCount: Int): ShortArray {
        val count = requestedCount.coerceIn(0, filledSize)
        if (count == 0) return ShortArray(0)
        val result = ShortArray(count)
        val startIndex = (writeIndex - count + buffer.size) % buffer.size
        for (i in 0 until count) {
            result[i] = buffer[(startIndex + i) % buffer.size]
        }
        return result
    }

    @Synchronized
    fun size(): Int = filledSize
}

class NoiseSensorProvider(
    private val audioCaptureFactory: AudioCaptureFactory,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : SensorProvider {

    override val providerId: String = "noise_audio_record"
    override val pollutionType: PollutionType = PollutionType.NOISE
    override val defaultSource: DataSource = DataSource.SENSOR

    private val activeJob = AtomicReference<Job?>(null)
    private val activeSession = AtomicReference<SessionGuard?>(null)

    @VisibleForTesting
    internal fun hasActiveJobForTests(): Boolean = activeJob.get() != null

    override fun checkCapability(): SensorCapability {
        if (!audioCaptureFactory.hasMicrophoneHardware()) {
            return SensorCapability.MissingHardware("当前设备缺少可用麦克风硬件")
        }
        if (!audioCaptureFactory.hasRecordAudioPermission()) {
            return SensorCapability.PermissionRequired(
                permission = Manifest.permission.RECORD_AUDIO,
                rationale = "用于实时采集环境声压级并计算 Leq；默认不保存原始录音，完全离线运行。"
            )
        }
        return SensorCapability.Available
    }

    override fun observeReadings(config: SamplingConfig): Flow<SensorReadingEvent> = channelFlow {
        // Strictly enforce zero raw PCM persistence regardless of incoming config.
        @Suppress("UNUSED_VARIABLE")
        val enforcedSaveRawAudio = false

        when (val capability = checkCapability()) {
            is SensorCapability.MissingHardware -> {
                throw IllegalStateException(capability.reason)
            }
            is SensorCapability.PermissionRequired -> {
                throw SecurityException(capability.rationale)
            }
            SensorCapability.Available -> Unit
        }

        val currentJob = currentCoroutineContext()[Job]
        val guard = SessionGuard()
        activeJob.set(currentJob)
        activeSession.set(guard)

        val ringCapacity = config.ringBufferCapacitySamples.coerceAtLeast(config.sampleRateHz.coerceAtLeast(1024))
        val ringBuffer = PcmRingBuffer(ringCapacity)
        val clampedEmitMs = config.emitIntervalMs.coerceIn(100L, 250L)
        val chunkShorts = ((config.sampleRateHz * 40L) / 1000L).toInt().coerceIn(256, 4096)

        val readBuffer = ShortArray(chunkShorts)
        val dbfsHistory = ArrayDeque<Double>(16)

        try {
            val rawSession = audioCaptureFactory.createSession(
                sampleRateHz = config.sampleRateHz,
                bufferSizeInShorts = max(chunkShorts * 4, ringCapacity / 4)
            )
            guard.attach(rawSession)
            if (!isActive || guard.isStopRequested()) return@channelFlow

            guard.startRecording()
            if (!isActive || guard.isStopRequested()) return@channelFlow

            val actualRate = rawSession.actualSampleRateHz.coerceAtLeast(8000)
            val windowSamples = ((actualRate * config.windowDurationMs) / 1000L)
                .toInt()
                .coerceIn(256, ringBuffer.capacity)
            val emitSamplesThreshold = ((actualRate * clampedEmitMs) / 1000L)
                .toInt()
                .coerceAtLeast(256)

            var samplesSinceEmit = 0
            var clippingInWindow = false
            var lastEmitWallMs = clockMs()
            var consecutiveZeroReads = 0

            val nonUnprocessedNote = if (!rawSession.isUnprocessed) {
                "当前音频源为 ${rawSession.audioSourceName}（设备未启用 UNPROCESSED 原始通道，可能受系统预处理影响）"
            } else {
                null
            }

            while (isActive && !guard.isStopRequested()) {
                val readCount = try {
                    rawSession.read(readBuffer, 0, readBuffer.size)
                } catch (_: SecurityException) {
                    break
                }

                if (readCount < 0) {
                    // AudioRecord error (e.g. ERROR_DEAD_OBJECT / ERROR_INVALID_OPERATION) -> graceful stop.
                    break
                }
                if (readCount == 0) {
                    consecutiveZeroReads++
                    delay(if (consecutiveZeroReads >= 10) 20L else 5L)
                    continue
                }
                consecutiveZeroReads = 0

                val slice = if (readCount == readBuffer.size) {
                    readBuffer
                } else {
                    readBuffer.copyOf(readCount)
                }
                if (AcousticsEngine.detectClipping(slice)) {
                    clippingInWindow = true
                }
                ringBuffer.write(slice, 0, slice.size)
                samplesSinceEmit += slice.size

                val nowMs = clockMs()
                val elapsedWallMs = nowMs - lastEmitWallMs
                if (samplesSinceEmit >= emitSamplesThreshold ||
                    (elapsedWallMs >= clampedEmitMs && ringBuffer.size() >= min(256, windowSamples))
                ) {
                    val analysisWindow = ringBuffer.readLatest(windowSamples)
                    if (analysisWindow.isNotEmpty()) {
                        val normalized = AcousticsEngine.normalizePcm16(analysisWindow)
                        val weighted = if (config.aWeightingEnabled) {
                            AcousticsEngine.applyAWeighting(normalized, actualRate)
                        } else {
                            normalized
                        }
                        val rms = AcousticsEngine.computeRms(weighted)
                        val dbfs = AcousticsEngine.rmsToDbfs(rms)
                        val spl = AcousticsEngine.estimateSpl(dbfs, config.calibrationOffsetDb)

                        if (dbfsHistory.size >= 16) {
                            dbfsHistory.removeFirst()
                        }
                        dbfsHistory.addLast(dbfs)
                        val agcResult = AcousticsEngine.detectAgcAnomaly(dbfsHistory.toDoubleArray())

                        val samplingSec = samplesSinceEmit.toDouble() / actualRate.toDouble()
                        // Keep a short signed PCM segment for the canvas. These samples are never saved.
                        val previewSize = minOf(normalized.size, (actualRate * 12 / 1000).coerceIn(1, 512))
                        val waveformPreview = List(previewSize) { index ->
                            normalized[normalized.size - previewSize + index].toFloat()
                        }
                        val unit = if (config.aWeightingEnabled) "dB(A)" else "dB"
                        val subType = if (config.aWeightingEnabled) "LAeq" else "SPL_RAW"

                        send(
                            SensorReadingEvent(
                                pollutionType = PollutionType.NOISE,
                                value = spl,
                                unit = unit,
                                timestampMs = nowMs,
                                source = DataSource.SENSOR,
                                calibrated = config.isCalibrated,
                                metricSubType = subType,
                                rawDbfs = dbfs,
                                rms = rms,
                                waveformPreview = waveformPreview,
                                clippingDetected = clippingInWindow,
                                agcAnomalyDetected = agcResult.isAnomalous,
                                anomalyMessage = agcResult.reason,
                                audioSourceInfo = rawSession.audioSourceName,
                                samplingDurationSec = samplingSec,
                                notes = nonUnprocessedNote
                            )
                        )
                    }
                    samplesSinceEmit = 0
                    clippingInWindow = false
                    lastEmitWallMs = nowMs
                }
            }
        } finally {
            guard.stopAndReleaseOnce()
            activeSession.compareAndSet(guard, null)
            activeJob.compareAndSet(currentJob, null)
        }
    }.flowOn(ioDispatcher)

    override suspend fun stop() {
        activeSession.getAndSet(null)?.requestStop()
        val job = activeJob.getAndSet(null)
        val callerJob = currentCoroutineContext()[Job]
        if (job != null && job !== callerJob) {
            job.cancelAndJoin()
        }
    }

    private class SessionGuard {
        private val stopRequested = AtomicBoolean(false)
        private val sessionRef = AtomicReference<AudioCaptureSession?>(null)
        private val started = AtomicBoolean(false)
        private val stopped = AtomicBoolean(false)
        private val released = AtomicBoolean(false)

        fun attach(session: AudioCaptureSession) {
            sessionRef.set(session)
            if (stopRequested.get()) {
                stopAndReleaseOnce()
            }
        }

        fun isStopRequested(): Boolean = stopRequested.get()

        fun startRecording() {
            val session = sessionRef.get() ?: return
            if (stopRequested.get()) return
            session.startRecording()
            started.set(true)
            if (stopRequested.get()) {
                stopAndReleaseOnce()
            }
        }

        fun requestStop() {
            stopRequested.set(true)
            stopAndReleaseOnce()
        }

        fun stopAndReleaseOnce() {
            val session = sessionRef.get() ?: return
            if (started.get() && stopped.compareAndSet(false, true)) {
                try {
                    session.stop()
                } catch (_: Throwable) {
                }
            }
            if (released.compareAndSet(false, true)) {
                try {
                    session.release()
                } catch (_: Throwable) {
                }
            }
        }
    }
}
