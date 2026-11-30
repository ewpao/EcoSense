package com.ecosense.app

import com.ecosense.app.core.sensors.AudioCaptureFactory
import com.ecosense.app.core.sensors.AudioCaptureSession
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class FakeAudioCaptureSession(
    private val reads: ArrayDeque<ReadResult>,
    override val audioSourceName: String = "UNPROCESSED",
    override val isUnprocessed: Boolean = true,
    override val actualSampleRateHz: Int = 44100,
    private val onEmptyReadCode: Int = 0
) : AudioCaptureSession {

    sealed interface ReadResult {
        data class Samples(val data: ShortArray) : ReadResult
        data class ErrorCode(val code: Int) : ReadResult
    }

    val startCount = AtomicInteger(0)
    val stopCount = AtomicInteger(0)
    val releaseCount = AtomicInteger(0)

    override fun startRecording() {
        startCount.incrementAndGet()
    }

    override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
        val next = synchronized(reads) {
            if (reads.isEmpty()) {
                return onEmptyReadCode
            }
            reads.removeFirst()
        }
        return when (next) {
            is ReadResult.ErrorCode -> next.code
            is ReadResult.Samples -> {
                val count = min(size, next.data.size)
                System.arraycopy(next.data, 0, buffer, offset, count)
                if (count < next.data.size) {
                    val remaining = next.data.copyOfRange(count, next.data.size)
                    synchronized(reads) {
                        reads.addFirst(ReadResult.Samples(remaining))
                    }
                }
                count
            }
        }
    }

    override fun stop() {
        stopCount.incrementAndGet()
    }

    override fun release() {
        releaseCount.incrementAndGet()
    }
}

class FakeAudioCaptureFactory(
    var hasPermission: Boolean = true,
    var hasHardware: Boolean = true,
    var unprocessedSupported: Boolean = true,
    private val sessionProvider: (sampleRateHz: Int) -> FakeAudioCaptureSession = { rate ->
        FakeAudioCaptureSession(
            reads = ArrayDeque<FakeAudioCaptureSession.ReadResult>().apply {
                repeat(20) {
                    add(
                        FakeAudioCaptureSession.ReadResult.Samples(
                            generateSinePcm16(
                                freqHz = 1000.0,
                                amplitude = 0.05,
                                sampleRateHz = rate,
                                sampleCount = 4410
                            )
                        )
                    )
                }
            },
            audioSourceName = if (unprocessedSupported) "UNPROCESSED" else "MIC",
            isUnprocessed = unprocessedSupported,
            actualSampleRateHz = rate
        )
    }
) : AudioCaptureFactory {

    val createdSessions = mutableListOf<FakeAudioCaptureSession>()
    var onStopHook: (() -> Unit)? = null

    override fun hasRecordAudioPermission(): Boolean = hasPermission

    override fun hasMicrophoneHardware(): Boolean = hasHardware

    override fun isUnprocessedSupported(): Boolean = unprocessedSupported

    override fun createSession(sampleRateHz: Int, bufferSizeInShorts: Int): AudioCaptureSession {
        val delegate = sessionProvider(sampleRateHz)
        createdSessions.add(delegate)
        val hook = onStopHook ?: return delegate
        return object : AudioCaptureSession by delegate {
            override fun stop() {
                delegate.stop()
                hook()
            }
        }
    }

    companion object {
        fun generateSinePcm16(
            freqHz: Double,
            amplitude: Double,
            sampleRateHz: Int,
            sampleCount: Int
        ): ShortArray {
            val clampedAmp = amplitude.coerceIn(0.0, 1.0)
            return ShortArray(sampleCount) { idx ->
                val t = idx.toDouble() / sampleRateHz.toDouble()
                val raw = clampedAmp * sin(2.0 * PI * freqHz * t) * 32767.0
                raw.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }
}
