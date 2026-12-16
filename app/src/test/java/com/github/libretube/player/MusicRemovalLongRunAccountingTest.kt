package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 048 step 6.3: a simulated hour through the real processor, worker and rings in seconds.
 *
 * Seeded decoder chunk sizes, consumer pauses (full output ring), short engine stalls and one known
 * failure. Every source frame carries a value derived from its position, and every output frame is
 * checked at its position as it arrives, so a dropped, repeated or reordered interval is caught
 * where it happens rather than hidden by equal totals.
 */
@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalLongRunAccountingTest {
    @Test
    fun `an hour of seeded chunks, stalls and a failure keeps every frame in place`() {
        val engine = PositionalFakeEngine(failAtCall = FAIL_AT_CALL, stallEveryCalls = STALL_EVERY)
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
                onOverloadMuteChanged = {},
                outputWaitTimeoutMs = 0L,
            )
        try {
            processor.configure(AudioProcessor.AudioFormat(RATE, 1, C.ENCODING_PCM_16BIT))
            processor.flush()
            val checked = pump(processor, engine)
            assertEquals(TOTAL_FRAMES, checked)
            assertTrue("the failure was not exercised", engine.failure != null)
            assertTrue("no stall was exercised", engine.stalls > 0)
        } finally {
            processor.reset()
        }
    }

    private fun pump(processor: MusicRemovalAudioProcessor, engine: PositionalFakeEngine): Long {
        val random = Random(SEED)
        val chunk = ByteBuffer.allocateDirect(MAX_CHUNK * 2).order(ByteOrder.nativeOrder())
        chunk.limit(0)
        var fed = 0L
        var checked = 0L
        var eosQueued = false
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (!(eosQueued && processor.isEnded)) {
            assertTrue("stuck at $checked of $TOTAL_FRAMES frames", System.nanoTime() < deadline)
            if (!chunk.hasRemaining() && fed < TOTAL_FRAMES) {
                val frames = minOf(random.nextInt(1, MAX_CHUNK + 1).toLong(), TOTAL_FRAMES - fed)
                chunk.clear()
                for (i in 0 until frames) chunk.putShort(sourceAt(fed + i))
                chunk.flip()
                fed += frames
            }
            if (chunk.hasRemaining()) processor.queueInput(chunk)
            if (!chunk.hasRemaining() && fed == TOTAL_FRAMES && !eosQueued) {
                processor.queueEndOfStream()
                eosQueued = true
            }
            // A paused consumer now and then lets the output ring fill and push back.
            if (random.nextInt(PAUSE_ONE_IN) != 0) checked = check(processor, engine, checked)
        }
        return checked
    }

    private fun check(processor: AudioProcessor, engine: PositionalFakeEngine, from: Long): Long {
        val out = processor.getOutput().order(ByteOrder.nativeOrder())
        var position = from
        while (out.remaining() >= 2) {
            val actual = out.short
            val failure = engine.failure
            val expected =
                if (failure != null && position in failure) 0 else (-sourceAt(position)).toShort()
            if (actual != expected) {
                var zeros = if (actual == 0.toShort()) 1 else 0
                while (zeros > 0 && out.remaining() >= 2 && out.short == 0.toShort()) zeros++
                throw AssertionError(
                    "frame $position: expected $expected, got $actual " +
                        "(failure $failure, silent run from here >= $zeros)",
                )
            }
            position++
        }
        return position
    }

    /**
     * Whole hops of negated input, like native `tubik-dsp` with zero latency. A failed call writes
     * a sentinel and records the media it could not represent (its own input plus the partial hop
     * the following reset drops); scheduled calls sleep briefly, well under the stall timeout.
     */
    private class PositionalFakeEngine(
        private val failAtCall: Int,
        private val stallEveryCalls: Int,
    ) : MusicRemovalProcessorEngine {
        override val sampleRate: Int = RATE
        override val hopSize: Int = HOP
        override val latencySamples: Int = 0
        @Volatile override var isMutedForOverload: Boolean = false
        override val isUsingFallbackModel: Boolean = false

        private val pending = ShortArray(HOP + ProcessorPcm.SLOT_FRAMES)
        private var pendingFrames = 0
        private var consumed = 0L
        private var call = 0
        @Volatile var failure: LongRange? = null
        @Volatile var stalls = 0

        override fun configure(
            inputSampleRate: Int,
            inputChannels: Int,
            outputSampleRate: Int,
            outputChannels: Int,
            initialEnabled: Boolean,
        ) = Unit

        @Suppress("LongParameterList") // Mirrors the native PCM processBuffer ABI.
        override fun processBuffer(
            inDirectBuf: ByteBuffer,
            inOffsetBytes: Int,
            inFrames: Int,
            isFloatPcm: Boolean,
            outDirectBuf: ByteBuffer,
            outOffsetBytes: Int,
            outCapacityFrames: Int,
            enabled: Boolean,
            playbackSpeed: Float,
        ): NativeProcessResult {
            val index = call++
            if (index > 0 && index % stallEveryCalls == 0) {
                stalls++
                Thread.sleep(STALL_MS)
            }
            // Like JNI, write against the slot's capacity: a reused slot keeps its last limit.
            val out = outDirectBuf.duplicate().order(ByteOrder.nativeOrder()).also { it.clear() }
            if (index == failAtCall) {
                failure = (consumed - pendingFrames) until (consumed + inFrames)
                consumed += inFrames
                for (i in 0 until minOf(inFrames, outCapacityFrames)) {
                    out.putShort(outOffsetBytes + i * 2, SENTINEL)
                }
                return NativeProcessResult(0, isMuted = true, startsFromSilence = false, true)
            }
            val input = inDirectBuf.duplicate().order(ByteOrder.nativeOrder())
            for (i in 0 until inFrames) {
                pending[pendingFrames++] = input.getShort(inOffsetBytes + i * 2)
            }
            consumed += inFrames
            return emit(out, outOffsetBytes, minOf(pendingFrames, outCapacityFrames) / HOP * HOP)
        }

        @Suppress("LongParameterList") // Mirrors the native PCM drainBuffer ABI.
        override fun drainBuffer(
            isFloatPcm: Boolean,
            outDirectBuf: ByteBuffer,
            outOffsetBytes: Int,
            outCapacityFrames: Int,
            enabled: Boolean,
            playbackSpeed: Float,
        ): NativeProcessResult {
            val out = outDirectBuf.duplicate().order(ByteOrder.nativeOrder()).also { it.clear() }
            return emit(out, outOffsetBytes, minOf(pendingFrames, outCapacityFrames))
        }

        private fun emit(out: ByteBuffer, offsetBytes: Int, frames: Int): NativeProcessResult {
            for (i in 0 until frames) out.putShort(offsetBytes + i * 2, (-pending[i]).toShort())
            pending.copyInto(pending, 0, frames, pendingFrames)
            pendingFrames -= frames
            return NativeProcessResult(frames, isMuted = false, startsFromSilence = false)
        }

        override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
            NativeProcessResult(hop.size, isMuted = false, startsFromSilence = false)

        override fun reset() {
            pendingFrames = 0
        }

        override fun close() = Unit
    }

    private companion object {
        const val RATE = 16_000
        const val TOTAL_FRAMES = 60L * 60L * RATE
        const val HOP = 512
        const val MAX_CHUNK = 12_000
        const val SEED = 48
        const val PAUSE_ONE_IN = 64
        const val FAIL_AT_CALL = 3_001
        const val STALL_EVERY = 997
        const val STALL_MS = 5L
        const val SENTINEL: Short = 0x7777
        const val TIMEOUT_NS = 120_000_000_000L

        /** A position-derived value: a misplaced interval fails within a few frames. */
        fun sourceAt(position: Long): Short = ((position * 2_654_435_761L) ushr 16).toShort()
    }
}
