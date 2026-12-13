package com.github.libretube.desktop.player

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmSinkTest {
    @Test
    fun `createDesktopPcmSink opens and accepts a short write`() {
        createDesktopPcmSink().use { sink ->
            val frames = 480 // 10 ms at 48 kHz
            sink.write(FloatArray(frames * sink.channels), frames)
            // Device path or clock-only both must accept writes without throwing.
            assertTrue(sink.playedFrames() >= 0)
        }
    }

    /** Plays out its queue in real time, like a SourceDataLine, until [setPaused] stops it. */
    private class DrainingDevice(override val rate: Int = 48_000) : PcmSink {
        override val channels = 2
        private var written = 0L
        private var played = 0L
        private var lastNs = System.nanoTime()
        private var paused = false

        @Synchronized
        private fun advance() {
            val now = System.nanoTime()
            if (!paused) played = minOf(written, played + (now - lastNs) * rate / 1_000_000_000L)
            lastNs = now
        }

        override fun queuedFrames(): Int {
            advance()
            return (written - played).toInt()
        }

        @Synchronized
        override fun write(samples: FloatArray, frames: Int) {
            advance()
            written += frames
        }

        override fun flush() = Unit

        override fun playedFrames(): Long {
            advance()
            return played
        }

        @Synchronized
        override fun setPaused(paused: Boolean) {
            advance()
            this.paused = paused
        }
    }

    @Test
    fun `pausing stops the device so the clock resumes where it froze`() {
        val device = DrainingDevice()
        val sink = PauseableSink(VolumeGainSink(device))
        sink.write(FloatArray(48_000 * 2), 48_000) // 1 s queued
        Thread.sleep(100)
        sink.pause()
        val frozen = sink.playedFrames()
        Thread.sleep(300)
        sink.resume()
        val resumed = sink.playedFrames()
        // A device left running would have played ~300 ms (14 400 frames) during the pause.
        assertTrue("jumped ${resumed - frozen} frames", abs(resumed - frozen) < 48 * 20)
    }

    @Test
    fun `a paused clock-only sink holds its position`() {
        val sink = ClockOnlySink()
        sink.write(FloatArray(48_000 * 2), 48_000)
        Thread.sleep(50)
        sink.setPaused(true)
        val frozen = sink.playedFrames()
        Thread.sleep(200)
        assertEquals(frozen, sink.playedFrames())
        sink.setPaused(false)
        Thread.sleep(50)
        val after = sink.playedFrames()
        assertTrue("resumed at $after from $frozen", after - frozen in 1L..48L * 120)
    }

    @Test
    fun `VolumeGainSink scales and mutes accurately across varying frame counts`() {
        val writes = mutableListOf<FloatArray>()
        val inner =
            object : PcmSink {
                override val rate = 48_000
                override val channels = 2

                override fun queuedFrames() = 0

                override fun write(samples: FloatArray, frames: Int) {
                    writes += samples.copyOf(frames * channels)
                }

                override fun flush() = Unit

                override fun playedFrames() = 0L
            }
        val gainSink = VolumeGainSink(inner)

        gainSink.gain = 0.5f
        gainSink.write(FloatArray(10 * 2) { 0.8f }, 10)
        assertEquals(20, writes.last().size)
        assertTrue(writes.last().all { abs(it - 0.4f) < 1e-5f })

        // Larger frame count grows scratch and zeroes it while muted.
        gainSink.muted = true
        gainSink.write(FloatArray(20 * 2) { 0.8f }, 20)
        assertEquals(40, writes.last().size)
        assertTrue(writes.last().all { it == 0f })

        // Smaller frame count reuses grown scratch cleanly.
        gainSink.muted = false
        gainSink.gain = 0.25f
        gainSink.write(FloatArray(5 * 2) { 0.8f }, 5)
        assertEquals(10, writes.last().size)
        assertTrue(writes.last().all { abs(it - 0.2f) < 1e-5f })

        // Zero gain writes silence.
        gainSink.gain = 0f
        gainSink.write(FloatArray(15 * 2) { 0.8f }, 15)
        assertEquals(30, writes.last().size)
        assertTrue(writes.last().all { it == 0f })

        // Unity gain passes input through unchanged.
        gainSink.gain = 1f
        gainSink.write(FloatArray(8 * 2) { 0.6f }, 8)
        assertEquals(16, writes.last().size)
        assertTrue(writes.last().all { abs(it - 0.6f) < 1e-5f })
    }
}

private fun PcmSink.use(block: (PcmSink) -> Unit) {
    try {
        block(this)
    } finally {
        close()
    }
}
