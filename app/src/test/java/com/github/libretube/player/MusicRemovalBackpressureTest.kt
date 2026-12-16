package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 048 step 1: under saturation the processor never loses, reorders or replays media. Every
 * wait is bounded and every held worker is released in `finally`.
 */
@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalBackpressureTest {
    private val format = AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT)

    private fun processor(
        engine: SequencedFakeEngine,
        onOverload: (Boolean) -> Unit = {},
    ) =
        MusicRemovalAudioProcessor(
            engine = engine,
            isMusicRemovalEnabled = { true },
            onOverloadMuteChanged = onOverload,
            ringBufferCapacityHops = 4,
            outputWaitTimeoutMs = 0L,
        )

    @Test
    fun `three seconds of rejected attempts against a paced worker lose no media`() {
        val permits = Semaphore(0)
        val engine = SequencedFakeEngine().apply { this.permits = permits }
        val processor = processor(engine)
        val ids = 0..23 // 24 slots of 0.512 s each
        try {
            processor.configure(format)
            processor.flush()
            val input = ProcessorPcm.blocks(ids)
            val out = ArrayList<Short>()
            var rejectedFrames = 0L
            var attempts = 0
            val deadline = System.nanoTime() + 10_000_000_000L
            while (input.hasRemaining()) {
                assertTrue("input never drained", System.nanoTime() < deadline)
                val before = input.position()
                processor.queueInput(input)
                attempts++
                if (input.position() == before) {
                    rejectedFrames += input.remaining() / 2
                    // The worker gets one hop at a time, slower than the producer retries.
                    if (attempts % 3 == 0) permits.release()
                }
                ProcessorPcm.collect(processor, out)
            }
            assertTrue(
                "expected at least 3 s of rejected attempts, got ${rejectedFrames / 16} ms",
                rejectedFrames >= 3 * 16_000L,
            )
            permits.release(ids.count())
            engine.permits = null
            ProcessorPcm.pumpToEnd(processor, emptyList(), out)
            assertArrayEquals(ProcessorPcm.negated(ids), out.toShortArray())
        } finally {
            engine.permits = null
            permits.release(ids.count())
            processor.reset()
        }
    }

    @Test
    fun `a slow consumer fills the output ring and every block still arrives once in order`() {
        val engine = SequencedFakeEngine()
        val processor = processor(engine)
        val ids = 0..15
        try {
            processor.configure(format)
            processor.flush()
            val pending = (ids).map { ProcessorPcm.blocks(it..it) }
            val out = ArrayList<Short>()
            var rejected = 0
            val deadline = System.nanoTime() + 10_000_000_000L
            val queue = ArrayDeque(pending)
            while (queue.isNotEmpty()) {
                assertTrue("input never drained", System.nanoTime() < deadline)
                val head = queue.first()
                processor.queueInput(head)
                if (head.hasRemaining()) {
                    rejected++
                    // Consume output only after the rings have had time to fill.
                    Thread.sleep(5)
                    if (rejected % 4 == 0) ProcessorPcm.collect(processor, out)
                } else {
                    queue.removeFirst()
                }
            }
            assertTrue("the rings never saturated", rejected > 0)
            ProcessorPcm.pumpToEnd(processor, emptyList(), out)
            assertArrayEquals(ProcessorPcm.negated(ids), out.toShortArray())
        } finally {
            processor.reset()
        }
    }

    @Test
    fun `end of stream waiting for a slot does not end early`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = processor(engine)
        try {
            processor.configure(format)
            processor.flush()
            processor.queueInput(ProcessorPcm.blocks(0..0))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            for (id in 1..3) processor.queueInput(ProcessorPcm.blocks(id..id))

            processor.queueEndOfStream()
            val out = ArrayList<Short>()
            repeat(20) {
                assertFalse("ended with the worker held", processor.isEnded())
                ProcessorPcm.collect(processor, out)
                Thread.sleep(1)
            }
            assertTrue(out.isEmpty())

            engine.hold = false
            engine.release.countDown()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!processor.isEnded()) {
                assertTrue("never ended", System.nanoTime() < deadline)
                if (ProcessorPcm.collect(processor, out) == 0) Thread.sleep(1)
            }
            assertArrayEquals(ProcessorPcm.negated(0..3), out.toShortArray())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `flush while the worker is blocked drops stale bytes and stale Overload Mute`() {
        val engine =
            SequencedFakeEngine().apply {
                hold = true
                muteWhileHeld = true
            }
        val events = Collections.synchronizedList(ArrayList<Boolean>())
        val processor = processor(engine) { events.add(it) }
        try {
            processor.configure(format)
            processor.flush()
            processor.queueInput(ProcessorPcm.blocks(0..0))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            for (id in 1..3) processor.queueInput(ProcessorPcm.blocks(id..id))
            val rejected = ProcessorPcm.blocks(4..4)
            processor.queueInput(rejected)
            assertEquals(0, rejected.position())

            processor.flush() // seek: the held block and the queued ones are stale
            engine.hold = false
            engine.release.countDown()

            val out = ArrayList<Short>()
            ProcessorPcm.pumpToEnd(processor, listOf(ProcessorPcm.blocks(50..52)), out)
            assertArrayEquals(ProcessorPcm.negated(50..52), out.toShortArray())
            assertFalse("stale Overload Mute reported: $events", events.contains(true))
            assertFalse(processor.isMutedForOverload)
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `progress resumes after a finite stall`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = processor(engine)
        try {
            processor.configure(format)
            processor.flush()
            val input: ByteBuffer = ProcessorPcm.blocks(0..7)
            processor.queueInput(input)
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            assertEquals(4 * ProcessorPcm.SLOT_BYTES, input.position())
            Thread.sleep(50) // a finite stall
            processor.queueInput(input)
            assertEquals(4 * ProcessorPcm.SLOT_BYTES, input.position())

            engine.hold = false
            engine.release.countDown()
            val out = ArrayList<Short>()
            ProcessorPcm.pumpToEnd(processor, listOf(input), out)
            assertArrayEquals(ProcessorPcm.negated(0..7), out.toShortArray())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }
}
