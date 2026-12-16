package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 048 step 3: a known engine failure is heard as silence of exactly the duration it could not
 * represent; buffering is never mistaken for failure, and nothing unprocessed escapes.
 */
@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalFailureTest {
    private val blockFrames = 5_000 // not a multiple of the 512-frame hop
    private val ids = 0..7
    private val events = Collections.synchronizedList(ArrayList<Boolean>())

    private fun run(
        engine: MusicRemovalProcessorEngine,
        inputs: List<ByteBuffer>,
        format: AudioProcessor.AudioFormat =
            AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT),
    ): ShortArray {
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
                onOverloadMuteChanged = { events.add(it) },
                outputWaitTimeoutMs = 0L,
            )
        try {
            val out = processor.configure(format)
            assertEquals(16_000, out.sampleRate)
            assertEquals(1, out.channelCount)
            processor.flush()
            val collected = ArrayList<Short>()
            ProcessorPcm.pumpToEnd(processor, inputs, collected)
            return collected.toShortArray()
        } finally {
            processor.reset()
        }
    }

    private fun blockInputs() = ids.map { ProcessorPcm.blocks(it..it, blockFrames) }

    private fun allInput(): ShortArray {
        val out = ShortArray(ids.count() * blockFrames)
        var k = 0
        for (id in ids) for (i in 0 until blockFrames) out[k++] = ProcessorPcm.sample(id, i)
        return out
    }

    private fun negate(samples: ShortArray, from: Int, to: Int) =
        ShortArray(to - from) { (-samples[from + it]).toShort() }

    private fun assertNoSentinel(out: ShortArray) =
        assertFalse(
            "unprocessed sentinel escaped",
            out.any { it == HopBufferingFakeEngine.SENTINEL },
        )

    @Test
    fun `a native error mid-stream is heard as silence of the same duration`() {
        val out = run(HopBufferingFakeEngine(failingProcessCalls = setOf(3)), blockInputs())
        val input = allInput()
        // Calls 0..2 emitted whole hops of 15 000 frames (14 848); the failed call 3 owes its own
        // 5 000 frames plus the 152-frame partial hop that the reset after it dropped.
        val emittedBefore = 15_000 / 512 * 512
        val expected =
            negate(input, 0, emittedBefore) +
                ShortArray(20_000 - emittedBefore) +
                negate(input, 20_000, input.size)
        assertEquals(input.size, out.size)
        assertArrayEquals(expected, out)
        assertNoSentinel(out)
        assertTrue("Overload Mute reported: $events", events.contains(true))
        assertEquals("fades back once processing recovers", false, events.last())
    }

    @Test
    fun `an engine that throws mid-stream is heard as silence without restarting the worker`() {
        val engine = HopBufferingFakeEngine(throwingProcessCalls = setOf(3))
        val out = run(engine, blockInputs())
        val input = allInput()
        val emittedBefore = 15_000 / 512 * 512
        val expected =
            negate(input, 0, emittedBefore) +
                ShortArray(20_000 - emittedBefore) +
                negate(input, 20_000, input.size)
        assertEquals("worker threads", 1, engine.processThreads.size)
        assertArrayEquals(expected, out)
        assertTrue("Overload Mute reported: $events", events.contains(true))
    }

    @Test
    fun `an engine that always throws keeps time with silence on one worker`() {
        val engine = HopBufferingFakeEngine(throwAll = true)
        val started = System.nanoTime()
        val out = run(engine, blockInputs())
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(ids.count() * blockFrames, out.size)
        assertTrue(out.all { it == 0.toShort() })
        assertEquals("worker threads", 1, engine.processThreads.size)
        // Answered at once, not after the 2 s stall timeout.
        assertTrue("took $elapsedMs ms", elapsedMs < 1_500)
        assertTrue(events.contains(true))
    }

    @Test
    fun `a missing model keeps time with silence and reports Overload Mute`() {
        val out = run(HopBufferingFakeEngine(failAll = true), blockInputs())
        assertEquals(ids.count() * blockFrames, out.size)
        assertTrue(out.all { it == 0.toShort() })
        assertTrue(events.contains(true))
    }

    @Test
    fun `warm-up zero output is buffering, not failure`() {
        val first = ProcessorPcm.blocks(0..0, 300) // less than a hop: the engine returns 0 frames
        val engine = HopBufferingFakeEngine()
        val out = run(engine, listOf(first) + blockInputs())
        val input = ShortArray(300) { ProcessorPcm.sample(0, it) } + allInput()
        assertArrayEquals(negate(input, 0, input.size), out)
        assertFalse(events.contains(true))
    }

    @Test
    fun `a failure during drain owes only the buffered partial hop`() {
        val out = run(HopBufferingFakeEngine(failDrain = true), blockInputs())
        val input = allInput()
        val emitted = input.size / 512 * 512
        assertEquals(input.size, out.size)
        assertArrayEquals(negate(input, 0, emitted) + ShortArray(input.size - emitted), out)
        assertNoSentinel(out)
    }

    @Test
    fun `failures at 48 kHz stereo PCM16 keep the cumulative 16 kHz duration`() {
        assertConvertedDuration(48_000, C.ENCODING_PCM_16BIT)
    }

    @Test
    fun `failures at 44_1 kHz stereo float keep the cumulative 16 kHz duration`() {
        assertConvertedDuration(44_100, C.ENCODING_PCM_FLOAT)
    }

    private fun assertConvertedDuration(rate: Int, encoding: Int) {
        val bytesPerFrame = if (encoding == C.ENCODING_PCM_FLOAT) 8 else 4
        val chunks = listOf(1_000, 3_333, 7, 4_096, 1, 12_345, 999, 2_048, 1_023, 5)
        val inputs = chunks.map {
            ByteBuffer.allocateDirect(it * bytesPerFrame).order(ByteOrder.nativeOrder())
        }
        val out =
            run(
                HopBufferingFakeEngine(failAll = true),
                inputs,
                AudioProcessor.AudioFormat(rate, 2, encoding),
            )
        val total = chunks.sum().toLong()
        assertEquals(FrameAccount.convertFrames(total, rate, 16_000).toInt(), out.size)
        assertNoSentinel(out)
    }
}
