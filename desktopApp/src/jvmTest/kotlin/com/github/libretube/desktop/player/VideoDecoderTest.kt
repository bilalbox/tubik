package com.github.libretube.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDecoderTest {
    @Test
    fun `pickDue shows the newest due frame and drops earlier ones`() {
        val decoder = VideoDecoder(width = 8, height = 4, capacity = 4)
        val first = fill(decoder, ptsUs = 100)
        val second = fill(decoder, ptsUs = 200)
        fill(decoder, ptsUs = 400) // not due yet

        val due = decoder.pickDue(clockUs = 250)
        assertSame(second, due!!.slot)
        assertEquals(1, due.lateDropped)
        assertEquals(1, decoder.dropped)
        assertEquals(1, decoder.readyCount()) // pts 400 still waiting
        // Dropped first frame returned to the free pool.
        assertTrue(decoder.freeCount() >= 1)
        assertTrue(first in decoder.pooledSlots())
    }

    @Test
    fun `pickDue returns null when nothing is due yet`() {
        val decoder = VideoDecoder(width = 8, height = 4, capacity = 2)
        fill(decoder, ptsUs = 1_000)
        assertNull(decoder.pickDue(clockUs = 0))
        assertEquals(0, decoder.dropped)
        assertEquals(1, decoder.readyCount())
    }

    @Test
    fun `late frames are recycled and the chosen slot is from the pool`() {
        val decoder = VideoDecoder(width = 4, height = 4, capacity = 3)
        val pool = decoder.pooledSlots()
        fill(decoder, ptsUs = 10)
        fill(decoder, ptsUs = 20)
        val newest = fill(decoder, ptsUs = 30)

        val due = decoder.pickDue(clockUs = 30)
        assertSame(newest, due!!.slot)
        assertTrue(due.slot in pool)
        assertEquals(2, due.lateDropped)
        assertEquals(2, decoder.dropped)
        assertEquals(0, decoder.readyCount())
        // Capacity 3 all offered — free holds the two dropped late frames.
        assertEquals(2, decoder.freeCount())
        decoder.recycle(due.slot)
        assertEquals(3, decoder.freeCount())
    }

    @Test
    fun `picker never allocates a new slot`() {
        val decoder = VideoDecoder(width = 4, height = 4, capacity = 4)
        val pool = decoder.pooledSlots()
        assertEquals(4, pool.size)

        repeat(20) { i ->
            val slot = decoder.takeFree()
            assertTrue(slot in pool)
            slot.ptsUs = i * 10L
            decoder.offerReady(slot)
            if (i % 3 == 2) {
                val due = decoder.pickDue(clockUs = i * 10L)
                assertTrue(due!!.slot in pool)
                decoder.installPixels(due.slot)
                decoder.recycle(due.slot)
            }
        }
        assertEquals(pool, decoder.pooledSlots())
        assertEquals(4, decoder.pooledSlots().size)
    }

    @Test
    fun `installPixels increments shown without growing the pool`() {
        val decoder = VideoDecoder(width = 4, height = 4, capacity = 2)
        val before = decoder.pooledSlots()
        val slot = fill(decoder, ptsUs = 1)
        val due = decoder.pickDue(1)
        assertSame(slot, due!!.slot)
        decoder.installPixels(due.slot)
        assertEquals(1, decoder.shown)
        assertEquals(before, decoder.pooledSlots())
    }

    private fun fill(decoder: VideoDecoder, ptsUs: Long): VideoFrameSlot {
        val slot = decoder.takeFree()
        slot.ptsUs = ptsUs
        // Distinct byte pattern so tests can spot accidental realloc (same array identity).
        slot.bytes[0] = (ptsUs and BYTE_MASK).toByte()
        decoder.offerReady(slot)
        return slot
    }

    private companion object {
        const val BYTE_MASK = 0xffL
    }
}
