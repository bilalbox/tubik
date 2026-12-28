package com.github.libretube.desktop.player

import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeProcessResult
import com.github.libretube.player.SyncTrace
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A device whose playhead only moves when the test says so. Records channel 0 of every frame
 * written; a flush forgets what was queued. [holdNextWrite] blocks one write inside the device
 * call, like a `SourceDataLine.write` caught mid-flight.
 */
internal class ControlledSink(override val rate: Int = 48_000, override val channels: Int = 2) :
    PcmSink {
    private var written = 0L
    private var played = 0L
    private val heard = ArrayList<Float>()

    @Volatile private var hold: CountDownLatch? = null
    @Volatile var writeEntered = CountDownLatch(1)

    fun holdNextWrite(): CountDownLatch =
        CountDownLatch(1).also {
            writeEntered = CountDownLatch(1)
            hold = it
        }

    @Synchronized
    fun advance(frames: Long) {
        played = minOf(played + frames, written)
    }

    @Synchronized fun heardCopy(): FloatArray = heard.toFloatArray()

    @Synchronized override fun queuedFrames(): Int = (written - played).toInt()

    override fun write(samples: FloatArray, frames: Int) {
        hold?.let {
            hold = null
            writeEntered.countDown()
            it.await(5, TimeUnit.SECONDS)
        }
        synchronized(this) {
            for (f in 0 until frames) heard += samples[f * channels]
            written += frames
        }
    }

    @Synchronized
    override fun flush() {
        val queued = (written - played).toInt()
        repeat(queued) { heard.removeAt(heard.size - 1) }
        written = played
    }

    @Synchronized override fun playedFrames(): Long = played
}

/** Negates its input with no delay, so a heard sample says which source frame it came from. */
internal class NegatingEngine(private val stallAtCall: Int = -1) : MusicRemovalProcessorEngine {
    override val sampleRate = 48_000
    override val hopSize = 480
    override val latencySamples = 0
    override val isMutedForOverload = false
    override val isUsingFallbackModel = false
    val stallEntered = CountDownLatch(1)
    val releaseStall = CountDownLatch(1)
    private var calls = 0

    /** When set, every call reports a known failure with [SENTINEL] output. */
    @Volatile var failing = false

    override fun configure(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    ) = Unit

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
        if (calls++ == stallAtCall) {
            stallEntered.countDown()
            releaseStall.await(10, TimeUnit.SECONDS)
        }
        val input = inDirectBuf.asFloatBuffer()
        val output = outDirectBuf.asFloatBuffer()
        if (failing) {
            repeat(inFrames * 2) { output.put(it, SENTINEL) }
            return NativeProcessResult(
                inFrames,
                isMuted = true,
                startsFromSilence = false,
                failed = true,
            )
        }
        repeat(inFrames * 2) { output.put(it, -input.get(it)) }
        return NativeProcessResult(inFrames, isMuted = false, startsFromSilence = false)
    }

    override fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ) = NativeProcessResult(0, isMuted = false, startsFromSilence = false)

    override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
        NativeProcessResult(hop.size, isMuted = false, startsFromSilence = false)

    override fun reset() = Unit

    override fun close() = Unit

    companion object {
        const val SENTINEL = 0.9f
    }
}

/**
 * Plan 048 step 4: desktop keeps every heard sample at its own media position. Each source frame
 * carries a unique value, so a heard sample says where it came from.
 */
class AudioPipelineSyncTest {
    private val chunkFrames = 960

    /** Positive, unique per frame within a run and below the raw/sentinel markers. */
    private fun valueOf(frame: Long): Float = ((frame % 99_991L) + 1L) / 400_000f

    private fun chunk(index: Int, frames: Int = chunkFrames): PcmChunk {
        val pcm = FloatArray(frames * 2)
        for (f in 0 until frames) {
            val v = valueOf(index.toLong() * chunkFrames + f)
            pcm[2 * f] = v
            pcm[2 * f + 1] = v
        }
        return PcmChunk(pcm, frames, false)
    }

    private fun feeder(
        pipeline: AudioPipeline,
        chunks: IntRange,
        endOfStream: Boolean = true,
        lastFrames: Int = chunkFrames,
    ) = Thread {
        for (i in chunks) {
            pipeline.submit(chunk(i, if (i == chunks.last) lastFrames else chunkFrames))
        }
        if (endOfStream) pipeline.endOfStream()
    }
        .apply {
            isDaemon = true
            start()
        }

    /** Plays the device in 10 ms steps until [until] holds, failing after [timeoutMs]. */
    private fun playUntil(sink: ControlledSink, timeoutMs: Long = 10_000L, until: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out", System.nanoTime() < deadline)
            sink.advance(480)
            Thread.sleep(2)
        }
    }

    /** Every non-silent heard sample at device index p must be source frame p + [offset]. */
    private fun assertAligned(heard: FloatArray, offset: Long = 0L, sign: Float = -1f): Int {
        var checked = 0
        for (p in heard.indices) {
            val v = heard[p]
            if (v != 0f) {
                val expected = sign * valueOf(p + offset)
                assertTrue(
                    "heard[$p]=$v but source frame ${p + offset} is $expected",
                    abs(v - expected) < 1e-7f,
                )
                checked++
            }
        }
        return checked
    }

    @Test
    fun `a DSP stall mid-speech is covered by silence that is retired once`() {
        val sink = ControlledSink()
        val engine = NegatingEngine(stallAtCall = 20)
        val p = AudioPipeline(sink, { engine }, true)
        val chunks = 0 until 100
        try {
            feeder(p, chunks)
            assertTrue(engine.stallEntered.await(5, TimeUnit.SECONDS))
            // Play out the processed audio already queued (up to 500 ms), then 200 ms more of
            // stall: the clock must run on silence meanwhile.
            val before = p.silenceFramesWritten
            playUntil(sink) { p.silenceFramesWritten > before }
            repeat(20) {
                sink.advance(480)
                Thread.sleep(2)
            }
            assertTrue(p.silenceFramesWritten - before >= 10 * 480)
            engine.releaseStall.countDown()
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }

            val heard = sink.heardCopy()
            val checked = assertAligned(heard)
            assertTrue("processed speech must follow the stall", checked > 60 * chunkFrames)
            val total = chunks.count() * chunkFrames
            assertTrue("heard ${heard.size} of $total", abs(heard.size - total) <= chunkFrames)
            // The video clock and the next heard marker agree.
            assertTrue(abs(p.clockFrames() - heard.size) <= chunkFrames)
        } finally {
            engine.releaseStall.countDown()
            p.close()
        }
    }

    @Test
    fun `decoder starvation pauses the clock instead of writing silence`() {
        val sink = ControlledSink()
        val p = AudioPipeline(sink, { NegatingEngine() }, true)
        try {
            feeder(p, 0 until 20, endOfStream = false).join(5_000)
            playUntil(sink) { p.clockFrames() >= 19L * chunkFrames - 2 * 480 }
            val silence = p.silenceFramesWritten
            repeat(60) {
                sink.advance(480)
                Thread.sleep(2)
            }
            assertEquals("no silence while the decoder starves", silence, p.silenceFramesWritten)
            assertTrue(
                "clock ${p.clockFrames()} ran past the decoded media",
                p.clockFrames() <= 20L * chunkFrames,
            )
            feeder(p, 20 until 40)
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }
            assertAligned(sink.heardCopy())
        } finally {
            p.close()
        }
    }

    @Test
    fun `a seek during an in-flight write leaves no stale audio and starts the clock at the target`() {
        val sink = ControlledSink()
        val p = AudioPipeline(sink, { NegatingEngine() }, true)
        try {
            feeder(p, 0 until 30, endOfStream = false).join(5_000)
            playUntil(sink) { p.clockFrames() > 10L * chunkFrames }
            val release = sink.holdNextWrite()
            playUntil(sink) { sink.writeEntered.count == 0L }

            val target = 1_000L * chunkFrames
            p.flushForSeek(target)
            release.countDown()
            Thread.sleep(20)
            val heardAtSeek = sink.heardCopy().size
            assertEquals("stale audio queued after the seek", 0, sink.queuedFrames())

            feeder(p, 1_000 until 1_030)
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }
            val after = sink.heardCopy().copyOfRange(heardAtSeek, sink.heardCopy().size)
            assertAligned(after, offset = target)
            assertTrue(abs(p.clockFrames() - (target + after.size)) <= chunkFrames)
        } finally {
            p.close()
        }
    }

    @Test
    fun `enabling Music Removal during an in-flight raw write never lets raw audio through`() {
        val sink = ControlledSink()
        val p = AudioPipeline(sink, { NegatingEngine() }, false)
        try {
            feeder(p, 0 until 30, endOfStream = false).join(5_000)
            playUntil(sink) { p.clockFrames() > 5L * chunkFrames }
            val release = sink.holdNextWrite()
            playUntil(sink) { sink.writeEntered.count == 0L }

            p.setMusicRemoval(true)
            val heardAtSwitch = sink.heardCopy().size
            release.countDown()
            feeder(p, 30 until 60)
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }

            val after = sink.heardCopy().copyOfRange(heardAtSwitch, sink.heardCopy().size)
            assertFalse("raw audio heard after the switch", after.any { it > 0f })
            assertTrue("processed speech follows", after.any { it < 0f })
        } finally {
            p.close()
        }
    }

    @Test
    fun `turning Music Removal on accounts for the dropped audio at its speed`() {
        val sink = ControlledSink()
        val identity = TimeStretcher { input, inFrames, channels, _, output ->
            input.copyInto(output, 0, 0, inFrames * channels)
            inFrames
        }
        val p = AudioPipeline(sink, { NegatingEngine() }, false, stretcher = identity)
        p.setSpeed(2f)
        val feeder = Thread { runCatching { repeat(100) { p.submit(chunk(it)) } } }
        feeder.start()
        // The device never advances, so the sink and then the pipeline's buffer fill up.
        val deadline = System.currentTimeMillis() + 10_000
        while (feeder.state != Thread.State.WAITING && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        Thread.sleep(200)
        val queuedInSink = sink.queuedFrames()
        assertTrue("nothing queued", queuedInSink > 0)

        p.setMusicRemoval(true)
        val skipped = p.skippedFrames
        feeder.interrupt()
        feeder.join()
        p.close()

        // Every dropped frame was stretched to 2x, so it stands for two source frames.
        val dropped = p.maxBufferedFrames + queuedInSink
        assertEquals(2.0 * dropped, skipped.toDouble(), 2.0 * 2 * chunkFrames)
    }

    @Test
    fun `end of stream plays the final partial period exactly`() {
        val sink = ControlledSink()
        val p = AudioPipeline(sink, { NegatingEngine() }, false)
        try {
            feeder(p, 0 until 10, lastFrames = 500) // the last period is partial
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }
            val heard = sink.heardCopy()
            assertEquals(9 * chunkFrames + 500, heard.size)
            assertEquals(9 * chunkFrames + 500, assertAligned(heard, sign = 1f))
        } finally {
            p.close()
        }
    }

    @Test
    fun `a known DSP failure is heard as silence once for exactly the source duration`() {
        val sink = ControlledSink()
        val engine = NegatingEngine().apply { failing = true }
        val p = AudioPipeline(sink, { engine }, true)
        try {
            feeder(p, 0 until 50)
            playUntil(sink) { p.isDone && sink.queuedFrames() == 0 }
            val heard = sink.heardCopy()
            assertTrue("sentinel escaped", heard.none { it == NegatingEngine.SENTINEL })
            assertTrue(heard.all { it == 0f })
            assertEquals(50 * chunkFrames, heard.size)
            assertTrue(p.overloadMuted)
        } finally {
            p.close()
        }
    }

    @Test
    fun `stale debt never carries into the next item`() {
        val sink = ControlledSink()
        val engine = NegatingEngine(stallAtCall = 5)
        val first = AudioPipeline(sink, { engine }, true, ownsEngine = false)
        try {
            feeder(first, 0 until 40, endOfStream = false)
            assertTrue(engine.stallEntered.await(5, TimeUnit.SECONDS))
            repeat(30) {
                sink.advance(480)
                Thread.sleep(2)
            }
            assertTrue(first.silenceFramesWritten > 0)
        } finally {
            engine.releaseStall.countDown()
            first.close()
        }
        // Next item: same device and engine, fresh pipeline at its own start.
        sink.flush()
        val start = sink.playedFrames()
        val heardBefore = sink.heardCopy().size
        val next = AudioPipeline(sink, { engine }, true, ownsEngine = false)
        try {
            next.flushForSeek(0L)
            feeder(next, 0 until 20)
            playUntil(sink) { next.isDone && sink.queuedFrames() == 0 }
            val heard = sink.heardCopy()
            val after = heard.copyOfRange(heardBefore, heard.size)
            assertAligned(after)
            assertTrue(abs(next.clockFrames() - (sink.playedFrames() - start)) <= chunkFrames)
        } finally {
            next.close()
        }
    }

    @Test
    fun `the debug trace samples the device and records a seek at its target`() {
        val sink = ControlledSink()
        var published = ""
        val trace = SyncTrace(intervalNs = 0L, sink = { published = it })
        val p = AudioPipeline(sink, { NegatingEngine() }, true, syncTrace = trace)
        val target = 1_000L * chunkFrames
        try {
            feeder(p, 0 until 30, endOfStream = false).join(5_000)
            playUntil(sink) { p.clockFrames() > 10L * chunkFrames }
            p.flushForSeek(target)
        } finally {
            p.close() // joins the writer, so the trace is read without a racing writer
        }
        val events = (0 until trace.size).map(trace::eventAt)
        val seek = events.indexOf(SyncTrace.Event.FLUSH)
        assertTrue(events.toString(), seek > 0)
        assertEquals(target, trace.valueAt(seek, SyncTrace.Field.CLOCK_FRAMES))
        assertEquals(0L, trace.valueAt(seek, SyncTrace.Field.QUEUED_OUTPUT_FRAMES))
        val sample = events.indexOf(SyncTrace.Event.SAMPLE)
        assertTrue(trace.valueAt(sample, SyncTrace.Field.PLAYED_FRAMES) >= 0L)
        assertEquals(48_000L, trace.valueAt(sample, SyncTrace.Field.OUTPUT_RATE))
        assertEquals(1_000L, trace.valueAt(sample, SyncTrace.Field.SPEED_PERMILLE))
        assertEquals(
            SyncTrace.FLAG_ENABLED,
            trace.valueAt(sample, SyncTrace.Field.FLAGS) and SyncTrace.FLAG_ENABLED,
        )
        val lastSample = events.lastIndexOf(SyncTrace.Event.SAMPLE).takeIf { it < seek } ?: sample
        assertTrue(trace.valueAt(lastSample, SyncTrace.Field.PLAYED_FRAMES) > 0L)
        assertTrue(
            trace.valueAt(seek, SyncTrace.Field.RTF_P95_PERMILLE) != SyncTrace.UNKNOWN,
        )
        assertTrue(published.contains("flush"))
    }
}
