package com.github.libretube.desktop.player

import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPipelineClockAndSeekTest {
    private val chunkFrames = 960 // 20 ms at 48 kHz

    private val identityStretcher = TimeStretcher { input, inFrames, channels, _, output ->
        input.copyInto(output, 0, 0, inFrames * channels)
        inFrames
    }

    private fun chunk(value: Float = 0.5f) =
        PcmChunk(FloatArray(chunkFrames * 2) { value }, chunkFrames, optOut = false)

    @Test
    fun `a new pipeline starts at zero on a sink that has played before`() {
        val sink = RecordingSink()
        sink.write(FloatArray(48_000 * 2) { 0.9f }, 48_000)
        waitUntil { sink.playedFrames() >= 9_600L }

        val p = AudioPipeline(sink, { null }, false, stretcher = identityStretcher)
        assertTrue("clock began at ${p.clockFrames()}", p.clockFrames() < 960L)
        val heardBefore = sink.heard.size
        assertTrue("the last item is still heard", heardBefore < 48_000)

        repeat(35) { p.submit(chunk()) }
        waitUntil { p.clockFrames() >= 9_600L }
        assertTrue("clock at ${p.clockFrames()}", p.clockFrames() in 9_600L..33_600L)
        p.close()
    }

    @Test
    fun `clock stays monotonic across 1_5x to 1_0x speed change`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, false, stretcher = identityStretcher)
        p.setSpeed(1.5f)
        repeat(35) { p.submit(chunk()) }
        waitUntil { sink.playedFrames() >= 15_000L }

        var prevClock = p.clockFrames()
        p.setSpeed(1.0f)
        repeat(35) { p.submit(chunk()) }
        p.endOfStream()

        val deadline = System.currentTimeMillis() + 10_000
        while ((!p.isDone || sink.queuedFrames() > 0) && System.currentTimeMillis() < deadline) {
            val now = p.clockFrames()
            assertTrue("clock jumped backward: $now < $prevClock", now >= prevClock - chunkFrames)
            if (now > prevClock) prevClock = now
            Thread.sleep(10)
        }
        val finalPlayed = sink.playedFrames()
        val finalClock = p.clockFrames()
        p.close()

        // 35 chunks at 1.5x should contribute ~16_800 extra source frames over 1.0x.
        assertTrue(
            "expected retired 1.5x frames preserved: clock=$finalClock played=$finalPlayed",
            finalClock > finalPlayed + 10_000L,
        )
    }

    @Test
    fun `clock stays monotonic across 0_5x to 1_0x speed change`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, false, stretcher = identityStretcher)
        p.setSpeed(0.5f)
        repeat(35) { p.submit(chunk()) }
        waitUntil { sink.playedFrames() >= 15_000L }

        var prevClock = p.clockFrames()
        p.setSpeed(1.0f)
        repeat(35) { p.submit(chunk()) }
        p.endOfStream()

        val deadline = System.currentTimeMillis() + 10_000
        while ((!p.isDone || sink.queuedFrames() > 0) && System.currentTimeMillis() < deadline) {
            val now = p.clockFrames()
            assertTrue("clock jumped backward: $now < $prevClock", now >= prevClock - chunkFrames)
            if (now > prevClock) prevClock = now
            Thread.sleep(10)
        }
        val finalPlayed = sink.playedFrames()
        val finalClock = p.clockFrames()
        p.close()

        // 35 chunks at 0.5x should leave total source frames well below 1.0x played frames.
        assertTrue(
            "expected retired 0.5x frames preserved: clock=$finalClock played=$finalPlayed",
            finalClock < finalPlayed - 10_000L,
        )
    }

    @Test
    fun `flushForSeek drops queued pre-seek chunks`() {
        val recording = RecordingSink()
        val sink = PauseableSink(recording)
        sink.pause()
        val p =
            AudioPipeline(
                sink = sink,
                engineFactory = { MarkerEngine() },
                initialMusicRemoval = false,
                maxBufferedFrames = chunkFrames * 2,
            )
        // Fill FIFO + input queue while paused so pre-seek chunks sit in AudioPipeline.input.
        val preSeek = 0.9f
        val postSeek = 0.2f
        val feeder = Thread { repeat(8) { p.submit(chunk(preSeek)) } }
        feeder.start()
        Thread.sleep(100)

        p.flushForSeek(48_000L)
        feeder.interrupt()
        feeder.join(1_000L)

        sink.resume()
        repeat(15) { p.submit(chunk(postSeek)) }
        p.endOfStream()
        waitUntil { p.isDone && recording.queuedFrames() == 0 }
        val clock = p.clockFrames()
        p.close()

        assertTrue("post-seek audio must be heard", recording.heard.any { it == postSeek })
        assertTrue("pre-seek audio must be dropped", recording.heard.none { it == preSeek })
        assertTrue("clock must reflect seek target (was $clock)", clock >= 48_000L)
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }
}
