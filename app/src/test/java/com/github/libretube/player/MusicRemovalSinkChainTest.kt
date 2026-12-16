package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 048 step 2: the real processor in the pinned Media3 processing chain (Skip Silence and Sonic
 * speed after it, as `DefaultAudioSink` builds it), driven by a copy of the sink's loop.
 */
@androidx.media3.common.util.UnstableApi
class MusicRemovalSinkChainTest {
    private val format = AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT)

    private fun processor(engine: SequencedFakeEngine, stallTimeoutMs: Long = 5_000L) =
        MusicRemovalAudioProcessor(
            engine = engine,
            isMusicRemovalEnabled = { true },
            ringBufferCapacityHops = 4,
            outputWaitTimeoutMs = 0L,
            stallTimeoutMs = stallTimeoutMs,
        )

    private fun pipeline(
        processor: MusicRemovalAudioProcessor,
        speed: Float = 1f,
        skipSilence: Boolean = false,
    ): AudioProcessingPipeline {
        val silence = SilenceSkippingAudioProcessor().apply { setEnabled(skipSilence) }
        val sonic = SonicAudioProcessor().apply { setSpeed(speed) }
        return AudioProcessingPipeline(ImmutableList.of(processor, silence, sonic)).apply {
            configure(format)
            flush(AudioProcessor.StreamMetadata.DEFAULT)
        }
    }

    private fun gate(processor: MusicRemovalAudioProcessor): (ByteBuffer) -> Boolean = {
        !processor.shouldDeferInput(it.remaining() / 2)
    }

    /**
     * Feeds [buffers] like the audio renderer: one `handleBuffer` per tick, a declined buffer is
     * retried on the next tick, and the track plays [playBytesPerTick] between ticks.
     */
    private fun render(
        harness: SinkLoopHarness,
        buffers: List<ByteBuffer>,
        playBytesPerTick: Int,
        timeoutMs: Long = 10_000L,
        onTick: (Int) -> Unit = {},
    ): Int {
        val queue = ArrayDeque(buffers)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var ticks = 0
        var ended = false
        while (!ended) {
            assertTrue("rendering did not finish in ${timeoutMs}ms", System.nanoTime() < deadline)
            onTick(ticks++)
            harness.play(playBytesPerTick)
            val head = queue.firstOrNull()
            if (head == null) {
                ended = harness.drainToEndOfStream()
            } else if (harness.handleBuffer(head)) {
                queue.removeFirst()
            }
            Thread.sleep(1)
        }
        return ticks
    }

    @Test
    fun `the gate declines a saturated buffer at once instead of spinning`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = processor(engine)
        val harness =
            SinkLoopHarness(
                pipeline(processor),
                trackCapacityBytes = 64_000,
                admit = gate(processor),
            )
        try {
            assertTrue(harness.handleBuffer(ProcessorPcm.blocks(0..0)))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            for (id in 1..3) assertTrue(harness.handleBuffer(ProcessorPcm.blocks(id..id)))

            val declined = ProcessorPcm.blocks(4..4)
            repeat(50) { assertFalse(harness.handleBuffer(declined)) }
            assertEquals(0, declined.position())
            assertTrue(
                "calls took ${harness.maxCallNanos / 1_000}us",
                harness.maxCallNanos < MAX_CALL_NANOS,
            )
            assertTrue(harness.maxIterationsSeen <= 3)

            engine.hold = false
            engine.release.countDown()
            render(harness, listOf(declined), playBytesPerTick = 64_000)
            assertArrayEquals(ProcessorPcm.negated(0..4), harness.writtenShorts())
            assertTrue(harness.maxIterationsSeen <= 16)
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `end of stream keeps polling asynchronous output until the worker finishes`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = processor(engine)
        val harness =
            SinkLoopHarness(
                pipeline(processor),
                trackCapacityBytes = 64_000,
                admit = gate(processor),
            )
        try {
            assertTrue(harness.handleBuffer(ProcessorPcm.blocks(0..2)))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            repeat(10) { assertFalse(harness.drainToEndOfStream()) }

            engine.hold = false
            engine.release.countDown()
            render(harness, emptyList(), playBytesPerTick = 64_000)
            assertArrayEquals(ProcessorPcm.negated(0..2), harness.writtenShorts())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `a paced worker with Skip Silence and 1_5x speed keeps duration without busy loops`() {
        val permits = Semaphore(0)
        val engine = SequencedFakeEngine().apply { this.permits = permits }
        val processor = processor(engine)
        val harness =
            SinkLoopHarness(
                pipeline(processor, speed = 1.5f, skipSilence = true),
                trackCapacityBytes = 16_000, // 0.5 s at 16 kHz mono
                admit = gate(processor),
            )
        val ids = 2..21 // 10.24 s, every sample louder than the Skip Silence threshold
        try {
            // 20 ms ticks: the track plays 20 ms at 1.5× (480 source frames) while the worker
            // gets one slot (8192 frames) every 20 ticks, 410 frames a tick: slower than real
            // time, so the input ring saturates while the track underruns.
            val ticks =
                render(
                    harness,
                    ids.map { ProcessorPcm.blocks(it..it) },
                    playBytesPerTick = 640,
                    timeoutMs = 20_000L,
                ) {
                    if (it % 20 == 0) permits.release()
                }
            val outFrames = harness.writtenShorts().size
            val expected = ids.count() * ProcessorPcm.SLOT_FRAMES / 1.5
            assertTrue(
                "Sonic 1.5× output $outFrames frames, expected about $expected",
                abs(outFrames - expected) < 0.01 * expected,
            )
            assertTrue(
                "loop iterations ${harness.maxIterationsSeen}",
                harness.maxIterationsSeen <= 16,
            )
            assertTrue(
                "calls took ${harness.maxCallNanos / 1_000}us",
                harness.maxCallNanos < MAX_CALL_NANOS,
            )
            assertTrue("the worker was never the bottleneck", harness.declined > 0)
            assertTrue(ticks > ids.count())
        } finally {
            engine.permits = null
            permits.release(1_000)
            processor.reset()
        }
    }

    @Test
    fun `a persistent stall mutes in time instead of trapping the playback thread`() {
        val engine = SequencedFakeEngine(holdTimeoutMs = 10_000L).apply { hold = true }
        val events = java.util.Collections.synchronizedList(ArrayList<Boolean>())
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
                onOverloadMuteChanged = { events.add(it) },
                ringBufferCapacityHops = 4,
                outputWaitTimeoutMs = 0L,
                stallTimeoutMs = 200L,
            )
        // No gate: the worst case, a buffer already inside the sink loop when the worker hangs.
        val harness = SinkLoopHarness(pipeline(processor), trackCapacityBytes = 10_000_000)
        try {
            val input = ProcessorPcm.blocks(0..7)
            val start = System.nanoTime()
            assertTrue(harness.handleBuffer(input))
            val elapsedMs = (System.nanoTime() - start) / 1_000_000L
            assertTrue("trapped for ${elapsedMs}ms", elapsedMs < 1_000L)
            assertTrue("iterations ${harness.maxIterationsSeen}", harness.maxIterationsSeen < 2_000)
            assertTrue(processor.isMutedForOverload)
            assertTrue(events.contains(true))

            // Fail-closed in time: the whole duration is heard as silence, nothing processed.
            val heard = harness.writtenShorts()
            assertEquals(8 * ProcessorPcm.SLOT_FRAMES, heard.size)
            assertTrue(heard.all { it == 0.toShort() })

            // The worker comes back: speech resumes after the stale backlog is discarded.
            engine.hold = false
            engine.release.countDown()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (processor.isMutedForOverload) {
                assertTrue("never recovered", System.nanoTime() < deadline)
                harness.handleBuffer(ProcessorPcm.blocks(20..20))
                Thread.sleep(5)
            }
            render(harness, listOf(ProcessorPcm.blocks(30..31)), playBytesPerTick = 0)
            val tail = harness.writtenShorts().takeLast(2 * ProcessorPcm.SLOT_FRAMES)
            assertArrayEquals(ProcessorPcm.negated(30..31), tail.toShortArray())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    private companion object {
        /**
         * A call that blocks on the worker waits for the 2 s stall timeout: the worker only moves
         * when the render loop releases it. This bound catches that and tolerates scheduler pauses
         * on a loaded machine (a 102 ms pause failed a 50 ms bound in a parallel gate).
         */
        const val MAX_CALL_NANOS = 500_000_000L
    }
}
