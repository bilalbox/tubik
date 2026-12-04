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
}

private fun PcmSink.use(block: (PcmSink) -> Unit) {
    try {
        block(this)
    } finally {
        close()
    }
}
