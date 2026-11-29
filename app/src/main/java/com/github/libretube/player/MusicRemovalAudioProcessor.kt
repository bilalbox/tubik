package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * ExoPlayer [BaseAudioProcessor] adapter that bridges direct PCM buffers across a non-blocking SPSC
 * ring-buffer worker thread into native `tubik-dsp` via [MusicRemovalProcessorEngine].
 */
@OptIn(UnstableApi::class)
class MusicRemovalAudioProcessor(
    private val engine: MusicRemovalProcessorEngine,
    private val isMusicRemovalEnabled: () -> Boolean,
    private val playbackSpeedProvider: () -> Float = { 1.0f },
    private val onOverloadMuteChanged: (Boolean) -> Unit = {},
    ringBufferCapacityHops: Int = DEFAULT_RING_BUFFER_CAPACITY_HOPS,
    private val outputWaitTimeoutMs: Long = DEFAULT_OUTPUT_WAIT_TIMEOUT_MS,
) : BaseAudioProcessor() {

    private val effectiveRingCapacity = ringBufferCapacityHops.coerceAtLeast(2)
    private val inputRing = SpscPcmRingBuffer(effectiveRingCapacity, INPUT_SLOT_BYTES)
    private val outputRing =
        SpscPcmRingBuffer(effectiveRingCapacity, NativeWorkerCoordinator.OUTPUT_SLOT_BYTES)
    private val flushGeneration = AtomicLong(0L)
    private val overloadStateLock = Any()

    private val worker: NativeWorkerCoordinator =
        NativeWorkerCoordinator(
            engine = engine,
            inputRing = inputRing,
            outputRing = outputRing,
            flushGeneration = flushGeneration,
            playbackSpeedProvider = playbackSpeedProvider,
            onOverloadChanged = ::syncOverloadMuteForGeneration,
            formatProvider = { inputAudioFormat to outputAudioFormat },
            isActiveCheck = { gen, workerId ->
                worker.workerRunning.get() &&
                    worker.activeWorkerId.get() == workerId &&
                    flushGeneration.get() == gen
            },
        )

    @Volatile private var endOfStreamPending = false
    @Volatile private var lastEnabledState: Boolean? = null

    @Volatile
    var droppedInputHops: Long = 0L
        private set

    @Volatile
    var isMutedForOverload: Boolean = false
        private set

    val isUsingFallbackModel: Boolean
        get() = engine.isUsingFallbackModel

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        worker.engineConfigured = false
        return if (!isMusicRemovalEnabled()) {
            inputAudioFormat
        } else {
            AudioFormat(NativeMusicRemovalEngine.DEFAULT_SAMPLE_RATE, 1, C.ENCODING_PCM_16BIT)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val isEnabled = isMusicRemovalEnabled()
        val passthroughReady =
            !isEnabled &&
                lastEnabledState != true &&
                inputRing.isEmpty &&
                outputRing.isEmpty &&
                !worker.workerInFlight.get() &&
                inputAudioFormat == outputAudioFormat
        if (passthroughReady) {
            lastEnabledState = false
            clearOverloadMute()
            val outBuffer = replaceOutputBuffer(inputBuffer.remaining())
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        worker.ensureStarted()
        val bytesPerFrame = inputAudioFormat.bytesPerFrame.coerceAtLeast(1)
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val maxFramesPerSlot = INPUT_SLOT_BYTES / bytesPerFrame
        val gen = flushGeneration.get()
        var pushedAny = false

        while (inputBuffer.remaining() >= bytesPerFrame) {
            val frames = (inputBuffer.remaining() / bytesPerFrame).coerceAtMost(maxFramesPerSlot)
            val bytes = frames * bytesPerFrame
            lastEnabledState = isEnabled
            if (inputRing.offerBytes(inputBuffer, bytes, frames, isFloat, isEnabled, gen)) {
                pushedAny = true
            } else {
                inputBuffer.position(inputBuffer.position() + bytes)
                droppedInputHops++
            }
        }
        if (pushedAny) worker.unparkWorker()
    }

    override fun getOutput(): ByteBuffer {
        if (!hasPendingOutput()) {
            offerEndOfStreamMarker()
            worker.awaitOutput(outputWaitTimeoutMs)
            val readySlots = outputRing.size
            if (readySlots > 0) {
                drainOutputRingToBuffer(readySlots)
                worker.unparkWorker()
            }
        }
        return super.getOutput()
    }

    override fun onQueueEndOfStream() {
        endOfStreamPending = true
        offerEndOfStreamMarker()
        worker.unparkWorker()
    }

    override fun isEnded(): Boolean {
        offerEndOfStreamMarker()
        val hasPendingWork = !inputRing.isEmpty || worker.workerInFlight.get()
        return super.isEnded() && !endOfStreamPending && !hasPendingWork && outputRing.isEmpty
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onFlush() {
        var notifyClear = false
        synchronized(overloadStateLock) {
            flushGeneration.incrementAndGet()
            if (isMutedForOverload) {
                isMutedForOverload = false
                notifyClear = true
            }
        }
        if (notifyClear) onOverloadMuteChanged(false)
        endOfStreamPending = false
        lastEnabledState = null
        while (outputRing.discardOne()) {
            // Drain stale pre-seek output immediately on caller thread
        }
        worker.unparkWorker()
    }

    override fun onReset() {
        onFlush()
        val workerStopped = worker.stop()
        while (outputRing.discardOne()) {
            // Ensure outputRing is empty after worker exit
        }
        if (workerStopped && worker.workerExecutionLock.tryLock()) {
            try {
                while (inputRing.discardOne()) {
                    // Ensure inputRing is empty after worker exit
                }
            } finally {
                worker.workerExecutionLock.unlock()
            }
        }
        worker.engineConfigured = false
        clearOverloadMute()
    }

    private fun offerEndOfStreamMarker() {
        if (!endOfStreamPending) return
        worker.ensureStarted()
        val isEnabled = isMusicRemovalEnabled()
        if (inputRing.offerEos(isEnabled, flushGeneration.get())) {
            endOfStreamPending = false
            lastEnabledState = isEnabled
            worker.unparkWorker()
        }
    }

    private fun drainOutputRingToBuffer(readySlots: Int) {
        val currentGen = flushGeneration.get()
        var outBuffer: ByteBuffer? = null
        var slotCount = 0
        var stopReading = false
        while (slotCount < readySlots && !stopReading) {
            val slot = outputRing.peekReadSlot()
            if (slot == null) {
                stopReading = true
            } else if (slot.generation != currentGen) {
                outputRing.commitReadSlot()
                slotCount++
            } else {
                val buf =
                    outBuffer
                        ?: replaceOutputBuffer(
                                NativeWorkerCoordinator.OUTPUT_SLOT_BYTES.coerceAtLeast(
                                    slot.validBytes,
                                ),
                            )
                            .also { outBuffer = it }
                if (buf.remaining() < slot.validBytes) {
                    stopReading = true
                } else {
                    slot.buffer.position(0)
                    slot.buffer.limit(slot.validBytes)
                    buf.put(slot.buffer)
                    outputRing.commitReadSlot()
                    slotCount++
                }
            }
        }
        outBuffer?.flip()
    }

    private fun syncOverloadMuteForGeneration(muted: Boolean, expectedGen: Long, workerId: Long) {
        var changedTo: Boolean? = null
        synchronized(overloadStateLock) {
            val active =
                worker.workerRunning.get() &&
                    worker.activeWorkerId.get() == workerId &&
                    flushGeneration.get() == expectedGen
            if (active && isMutedForOverload != muted) {
                isMutedForOverload = muted
                changedTo = muted
            }
        }
        changedTo?.let(onOverloadMuteChanged)
    }

    private fun clearOverloadMute() {
        var notifyClear = false
        synchronized(overloadStateLock) {
            if (isMutedForOverload) {
                isMutedForOverload = false
                notifyClear = true
            }
        }
        if (notifyClear) onOverloadMuteChanged(false)
    }

    companion object {
        const val DEFAULT_RING_BUFFER_CAPACITY_HOPS = 64
        const val DEFAULT_OUTPUT_WAIT_TIMEOUT_MS = 100L

        private const val INPUT_SLOT_BYTES = 16_384
    }
}
