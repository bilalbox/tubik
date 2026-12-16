package com.github.libretube.player

import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue

/** PCM16 mono fixtures and bounded pumping helpers for the Music Removal processor tests. */
internal object ProcessorPcm {
    /** One input ring slot of 16 kHz mono PCM16 (16 384 bytes). */
    const val SLOT_FRAMES = 8_192
    const val SLOT_BYTES = SLOT_FRAMES * 2
    private const val BLOCK_STRIDE = 1_000

    /** Block [id], sample i is `id * 1000 + i % 1000`: order and offset are both checkable. */
    fun sample(id: Int, i: Int): Short = (id * BLOCK_STRIDE + i % BLOCK_STRIDE).toShort()

    fun blocks(ids: IntRange, frames: Int = SLOT_FRAMES): ByteBuffer {
        val count = ids.count()
        val buffer = ByteBuffer.allocateDirect(count * frames * 2).order(ByteOrder.nativeOrder())
        for (id in ids) for (i in 0 until frames) buffer.putShort(sample(id, i))
        buffer.flip()
        return buffer
    }

    /** What [SequencedFakeEngine] makes of [blocks]: every sample negated, in order. */
    fun negated(ids: IntRange, frames: Int = SLOT_FRAMES): ShortArray {
        val out = ShortArray(ids.count() * frames)
        var k = 0
        for (id in ids) for (i in 0 until frames) out[k++] = (-sample(id, i)).toShort()
        return out
    }

    fun collect(processor: AudioProcessor, into: MutableList<Short>): Int {
        val out = processor.getOutput().order(ByteOrder.nativeOrder())
        val shorts = out.remaining() / 2
        repeat(shorts) { into.add(out.short) }
        return shorts
    }

    /**
     * Alternates retrying [pending] and draining output, queues end of stream once all input is
     * consumed, and drains until the processor ends. Fails if [timeoutMs] passes first.
     */
    fun pumpToEnd(
        processor: AudioProcessor,
        pending: List<ByteBuffer>,
        into: MutableList<Short>,
        timeoutMs: Long = 5_000L,
    ) {
        val queue = ArrayDeque(pending)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var eosQueued = false
        while (!(eosQueued && processor.isEnded())) {
            assertTrue(
                "processor did not end in ${timeoutMs}ms: ${queue.size} buffers pending",
                System.nanoTime() < deadline,
            )
            queue.firstOrNull()?.let {
                processor.queueInput(it)
                if (!it.hasRemaining()) queue.removeFirst()
            }
            val got = collect(processor, into)
            if (queue.isEmpty() && !eosQueued) {
                processor.queueEndOfStream()
                eosQueued = true
            }
            if (got == 0) Thread.sleep(1)
        }
    }
}
