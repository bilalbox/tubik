package com.github.libretube.player

import androidx.media3.common.audio.AudioProcessingPipeline
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The buffer loop of Media3 1.11.1 `DefaultAudioSink` (`processBuffers`, lines 1203–1217, and
 * `drainToEndOfStream`) over a real [AudioProcessingPipeline], writing into a bounded fake track.
 *
 * `DefaultAudioSink` itself needs an Android `AudioTrack`, so this copies the loop verbatim: it
 * only leaves when the track pushes back, the input is consumed or the pipeline ends. [admit]
 * stands in for [MusicRemovalAudioSink]'s check before it delegates.
 */
@androidx.media3.common.util.UnstableApi
internal class SinkLoopHarness(
    private val pipeline: AudioProcessingPipeline,
    private val trackCapacityBytes: Int,
    private val maxIterationsPerCall: Int = 10_000,
    private val admit: (ByteBuffer) -> Boolean = { true },
) {
    class SpinDetected(iterations: Int) :
        IllegalStateException("processBuffers looped $iterations times without yielding")

    private var outputBuffer: ByteBuffer? = null
    private var trackQueuedBytes = 0
    private var iterations = 0

    /** Every byte written to the track, in order. */
    val written = java.io.ByteArrayOutputStream()

    var maxIterationsSeen = 0
        private set

    /** Buffers [admit] turned away, for the renderer to retry. */
    var declined = 0
        private set

    var maxCallNanos = 0L
        private set

    /** Plays [bytes] out of the track, making room. */
    fun play(bytes: Int) {
        trackQueuedBytes = (trackQueuedBytes - bytes).coerceAtLeast(0)
    }

    /** `DefaultAudioSink.handleBuffer` without the timing bookkeeping. */
    fun handleBuffer(buffer: ByteBuffer): Boolean = timed {
        if (!admit(buffer)) {
            declined++
            return@timed false
        }
        processBuffers(buffer)
        !buffer.hasRemaining()
    }

    /** `DefaultAudioSink.playToEndOfStream` → `drainToEndOfStream`. */
    fun drainToEndOfStream(): Boolean = timed {
        pipeline.queueEndOfStream()
        processBuffers(null)
        pipeline.isEnded && (outputBuffer == null || !outputBuffer!!.hasRemaining())
    }

    private inline fun <T> timed(block: () -> T): T {
        val start = System.nanoTime()
        iterations = 0
        try {
            return block()
        } finally {
            maxCallNanos = maxOf(maxCallNanos, System.nanoTime() - start)
            maxIterationsSeen = maxOf(maxIterationsSeen, iterations)
        }
    }

    @Suppress("ReturnCount") // Verbatim copy of DefaultAudioSink.processBuffers' exits.
    private fun processBuffers(inputBuffer: ByteBuffer?) {
        drainOutputBuffer()
        if (outputBuffer != null) return
        while (!pipeline.isEnded) {
            if (++iterations > maxIterationsPerCall) throw SpinDetected(iterations)
            var bufferToWrite: ByteBuffer
            while (pipeline.output.also { bufferToWrite = it }.hasRemaining()) {
                outputBuffer = bufferToWrite
                drainOutputBuffer()
                if (outputBuffer != null) return
            }
            if (inputBuffer == null || !inputBuffer.hasRemaining()) return
            pipeline.queueInput(inputBuffer)
        }
    }

    private fun drainOutputBuffer() {
        val buffer = outputBuffer ?: return
        val n = minOf(buffer.remaining(), trackCapacityBytes - trackQueuedBytes)
        val chunk = ByteArray(n)
        buffer.get(chunk)
        written.write(chunk)
        trackQueuedBytes += n
        if (!buffer.hasRemaining()) outputBuffer = null
    }

    fun writtenShorts(): ShortArray {
        val bytes = ByteBuffer.wrap(written.toByteArray()).order(ByteOrder.nativeOrder())
        return ShortArray(bytes.remaining() / 2) { bytes.short }
    }
}
