package com.github.libretube.desktop.player

import com.github.libretube.domain.PlaybackPolicy
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeProcessResult
import java.nio.ByteBuffer
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plays in real time and records every sample that would have been heard. */
class RecordingSink(override val rate: Int = 48_000, override val channels: Int = 2) : PcmSink {
    private val start = System.nanoTime()
    private var written = 0L
    private var flushedAt = 0L
    private var playedBase = 0L
    val heard = ArrayList<Float>()

    private fun consumedSinceFlush() =
        ((System.nanoTime() - start) / 1_000_000_000.0 * rate).toLong() - flushedAt

    @Synchronized
    override fun queuedFrames(): Int =
        (written - playedBase - consumedSinceFlush()).coerceAtLeast(0).toInt()

    @Synchronized
    override fun write(samples: FloatArray, frames: Int) {
        if (queuedFrames() == 0) {
            // An idle device restarts from now.
            playedBase = written
            flushedAt += consumedSinceFlush()
        }
        for (i in 0 until frames * channels) heard += samples[i]
        written += frames
    }

    @Synchronized
    override fun flush() {
        // What was queued is never heard.
        val q = queuedFrames()
        repeat(q * channels) { heard.removeAt(heard.size - 1) }
        written -= q
        playedBase = written
        flushedAt += consumedSinceFlush()
    }

    override fun playedFrames() = written - queuedFrames()
}

/** Outputs a constant [marker]; raw test audio uses another value, so leaks are visible. */
open class MarkerEngine(private val marker: Float = 0.25f) : MusicRemovalProcessorEngine {
    override val sampleRate = 16_000
    override val hopSize = 512
    override val latencySamples = 1024
    override val isMutedForOverload = false
    override val isUsingFallbackModel = false
    var resets = 0
    var lastPlaybackSpeed = Float.NaN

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
        lastPlaybackSpeed = playbackSpeed
        val out = outDirectBuf.asFloatBuffer()
        repeat(inFrames * 2) { out.put(it, marker) }
        return NativeProcessResult(inFrames, false, false)
    }

    override fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ) = NativeProcessResult(0, false, false)

    override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
        NativeProcessResult(0, false, false)

    override fun reset() {
        resets++
    }

    override fun close() = Unit
}

class AudioPipelineTest {
    private val raw = 0.5f
    private val chunkFrames = 960 // 20 ms

    private fun chunk(optOut: Boolean = false) =
        PcmChunk(FloatArray(chunkFrames * 2) { raw }, chunkFrames, optOut)

    private fun play(
        pipeline: AudioPipeline,
        chunks: Int,
        optOut: Boolean = false,
        during: (Int) -> Unit = {},
    ) {
        repeat(chunks) {
            during(it)
            pipeline.submit(chunk(optOut))
        }
        pipeline.endOfStream()
        val deadline = System.currentTimeMillis() + 10_000
        while (!pipeline.isDone && System.currentTimeMillis() < deadline) Thread.sleep(10)
        Thread.sleep(100)
        pipeline.close()
    }

    @Test
    fun `with Music Removal off the audio passes unchanged`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, false)
        play(p, 25)
        assertTrue(sink.heard.isNotEmpty())
        assertTrue(sink.heard.all { it == raw })
        assertFalse(p.overloadMuted)
    }

    @Test
    fun `with Music Removal on only processed audio is heard`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, true)
        play(p, 25)
        assertTrue(sink.heard.isNotEmpty())
        assertTrue(sink.heard.none { it == raw })
        assertFalse(p.overloadMuted)
    }

    @Test
    fun `engine initialization and hop warmup do not set overloadMuted`() {
        val sink = RecordingSink()
        val engine =
            object : HopBufferingEngine() {
                override fun configure(
                    inputSampleRate: Int,
                    inputChannels: Int,
                    outputSampleRate: Int,
                    outputChannels: Int,
                    initialEnabled: Boolean,
                ) {
                    super.configure(
                        inputSampleRate,
                        inputChannels,
                        outputSampleRate,
                        outputChannels,
                        initialEnabled,
                    )
                    Thread.sleep(60)
                }
            }
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 50)
        assertTrue(sink.heard.any { it == 0.25f }, "processed audio must be heard")
        assertFalse(p.overloadMuted)
    }

    @Test
    fun `a DSP that throws is heard as silence and mutes`() {
        val sink = RecordingSink()
        val engine =
            object : MarkerEngine() {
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
                ): NativeProcessResult = error("model crashed")
            }
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 25)
        assertTrue(sink.heard.isNotEmpty())
        assertTrue(sink.heard.all { it == 0f })
        assertTrue(p.overloadMuted)
    }

    @Test
    fun `a missing native library is heard as silence and mutes`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { throw UnsatisfiedLinkError("no tubik_dsp_jni") }, true)
        play(p, 25)
        assertTrue(sink.heard.isNotEmpty())
        assertTrue(sink.heard.all { it == 0f })
        assertTrue(p.overloadMuted)
    }

    /**
     * Simulates a Windows SourceDataLine that accepts writes but never advances
     * [PcmSink.playedFrames] (stalled longFramePosition).
     */
    private class StalledPlayheadSink(val recording: RecordingSink = RecordingSink()) :
        PcmSink by recording {
        override fun playedFrames(): Long = 0L
    }

    @Test
    fun `clock advances from writes when the device playhead stalls`() {
        val sink = StalledPlayheadSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, true)
        play(p, 25)
        assertTrue(
            p.clockFrames() > 0,
            "A/V clock must follow sink writes when playedFrames stays at 0 (was ${p.clockFrames()})",
        )
        assertTrue(sink.recording.heard.isNotEmpty())
    }

    @Test
    fun `a DSP that returns zero frames still advances the clock on silence`() {
        // Warmup / fail-closed native handles report framesWritten=0. Without silence fill-in
        // before the first non-zero push, started stays false and video freezes on frame 0.
        val sink = RecordingSink()
        val engine =
            object : MarkerEngine() {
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
                ): NativeProcessResult =
                    NativeProcessResult(0, isMuted = true, startsFromSilence = false)
            }
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 25)
        assertTrue(sink.playedFrames() > 0, "sink clock must advance for video pickDue")
        assertTrue(sink.heard.none { it == raw })
        assertTrue(p.overloadMuted)
    }

    /** Like the native DSP: emits nothing until a full hop (1536 frames at 48 kHz) has arrived. */
    private open class HopBufferingEngine : MarkerEngine() {
        private val hopFrames = hopSize * 48_000 / sampleRate
        private var pending = 0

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
            pending += inFrames
            val n = pending / hopFrames * hopFrames
            pending -= n
            val out = outDirectBuf.asFloatBuffer()
            repeat(n * 2) { out.put(it, 0.25f) }
            return NativeProcessResult(n, false, false)
        }

        override fun reset() {
            super.reset()
            pending = 0
        }
    }

    @Test
    fun `a DSP that buffers a hop larger than a chunk is not reset between chunks`() {
        val sink = RecordingSink()
        val engine = HopBufferingEngine()
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 50)
        assertTrue(engine.resets <= 1, "reset ${engine.resets} times mid-stream")
        assertTrue(sink.heard.any { it == 0.25f }, "processed audio must be heard")
        assertTrue(sink.heard.none { it == raw })
    }

    @Test
    fun `a DSP that returns zero frames still plays for the source duration`() {
        // The decoder runs far ahead of real time; the clock must still cover the whole source
        // instead of stopping once the input is drained.
        val sink = RecordingSink()
        val engine =
            object : MarkerEngine() {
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
                ): NativeProcessResult =
                    NativeProcessResult(0, isMuted = true, startsFromSilence = false)
            }
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 100)
        val heardFrames = sink.heard.size / 2
        val expected = 100 * chunkFrames
        assertTrue(heardFrames >= expected - 8 * chunkFrames, "$heardFrames of $expected")
        assertTrue(sink.heard.all { it == 0f })
    }

    @Test
    fun `a stalled DSP keeps the clock running on silence and never leaks raw audio`() {
        val sink = RecordingSink()
        val engine =
            object : MarkerEngine() {
                var calls = 0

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
                    if (++calls == 20) Thread.sleep(600)
                    return super.processBuffer(
                        inDirectBuf,
                        inOffsetBytes,
                        inFrames,
                        isFloatPcm,
                        outDirectBuf,
                        outOffsetBytes,
                        outCapacityFrames,
                        enabled,
                        playbackSpeed,
                    )
                }
            }
        val p = AudioPipeline(sink, { engine }, true)
        play(p, 80)
        assertTrue(p.silenceFramesWritten > 0, "the clock should run on silence during the stall")
        assertTrue(sink.heard.none { it == raw })
        // Owed frames are dropped, so the total stays aligned to the source (±1 period).
        val heardFrames = sink.heard.size / 2
        val expected = 80 * chunkFrames
        assertTrue(
            heardFrames in (expected - chunkFrames)..(expected + chunkFrames),
            "$heardFrames",
        )
    }

    @Test
    fun `turning Music Removal on drops queued raw audio and starts from silence`() {
        val sink = RecordingSink()
        val engine = MarkerEngine()
        val p = AudioPipeline(sink, { engine }, false)
        play(p, 60) {
            if (it < 30) Thread.sleep(20)
            if (it == 30) p.setMusicRemoval(true)
        }
        val firstProcessed = sink.heard.indexOfFirst { it == 0.25f }
        assertTrue(firstProcessed > 0, "some raw audio plays before the switch")
        assertTrue(sink.heard.drop(firstProcessed).none { it == raw }, "raw audio after enabling")
        assertTrue(p.skippedFrames > 0)
    }

    @Test
    fun `the Channel Opt-Out is the decoded item's, not the current one's`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, true)
        repeat(20) { p.submit(chunk(optOut = true)) }
        repeat(20) { p.submit(chunk(optOut = false)) }
        p.endOfStream()
        while (!p.isDone) Thread.sleep(10)
        Thread.sleep(100)
        p.close()
        val heard = sink.heard
        val lastRaw = heard.indexOfLast { it == raw }
        val firstProcessed = heard.indexOfFirst { it == 0.25f }
        assertTrue(lastRaw in 0 until firstProcessed)
        assertEquals(0, heard.drop(firstProcessed).count { it == raw })
    }

    @Test
    fun `turning Music Removal on skips at most the bounded buffer`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, false)
        // A real decoder delivers far faster than real time.
        val feeder = Thread {
            repeat(500) { p.submit(chunk()) }
            p.endOfStream()
        }
        feeder.start()
        Thread.sleep(1_000)
        p.setMusicRemoval(true)
        feeder.join()
        val limit = p.maxBufferedFrames + sink.rate / 10 + 2 * chunkFrames
        assertTrue(p.skippedFrames in 1..limit.toLong(), "skipped ${p.skippedFrames} > $limit")
        p.close()
    }

    @Test
    fun `the clock subtracts the DSP delay only while processed audio plays`() {
        val sink = RecordingSink()
        val p = AudioPipeline(sink, { MarkerEngine() }, true)
        val delay = 1024 * 48_000 / 16_000
        repeat(50) {
            p.submit(chunk())
            Thread.sleep(20)
        }
        val processedGap = sink.playedFrames() + p.skippedFrames - p.clockFrames()
        p.setMusicRemoval(false)
        repeat(60) {
            p.submit(chunk())
            Thread.sleep(20)
        }
        val rawGap = sink.playedFrames() + p.skippedFrames - p.clockFrames()
        p.close()
        // The sink keeps playing between the two reads; allow 1 ms.
        assertTrue(abs(processedGap - delay) <= 48, "processed gap $processedGap")
        assertTrue(abs(rawGap) <= 48, "raw gap $rawGap")
    }

    @Test
    fun `speed above 1_5x with Music Removal on is clamped for the DSP and stretcher`() {
        val sink = RecordingSink()
        val engine = MarkerEngine()
        val speeds = ArrayList<Float>()
        val sonic = SonicTimeStretcher(sink.rate)
        val stretcher = TimeStretcher { input, inFrames, channels, speed, output ->
            speeds += speed
            sonic.process(input, inFrames, channels, speed, output)
        }
        val p = AudioPipeline(sink, { engine }, true, stretcher = stretcher)
        p.setSpeed(2.0f)
        assertEquals(PlaybackPolicy.MAX_SPEED_WITH_MUSIC_REMOVAL, p.effectiveSpeed, 1e-4f)
        play(p, 10)
        assertTrue(speeds.isNotEmpty())
        assertTrue(speeds.all { abs(it - 1.5f) < 1e-4f }, "stretcher speeds $speeds")
        assertEquals(1.5f, engine.lastPlaybackSpeed, 1e-4f)
    }

    @Test
    fun `speed-aware clock accumulates source time at segment speed`() {
        val sink = RecordingSink()
        // Identity stretcher: sink frames == source frames, so clock ≈ played * speed - delay.
        val identity = TimeStretcher { input, inFrames, channels, _, output ->
            input.copyInto(output, 0, 0, inFrames * channels)
            inFrames
        }
        val p = AudioPipeline(sink, { MarkerEngine() }, false, stretcher = identity)
        p.setSpeed(1.5f)
        // Drain fully before measuring. Mid-flight samples race writeIndex-vs-playhead (the same
        // max() path that keeps A/V alive when SourceDataLine stalls), which flakes on busy CI.
        repeat(40) { p.submit(chunk()) }
        p.endOfStream()
        val deadline = System.currentTimeMillis() + 10_000
        while (!p.isDone && System.currentTimeMillis() < deadline) Thread.sleep(10)
        while (sink.queuedFrames() > 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        val played = sink.playedFrames()
        val clock = p.clockFrames()
        p.close()
        assertTrue(played > 0, "expected sink to advance")
        // At 1.5× with identity stretch, source ≈ played * 1.5 (no DSP delay while MR off).
        val expected = (played * 1.5).toLong()
        assertTrue(
            abs(clock - expected) <= chunkFrames,
            "clock $clock vs expected $expected (played $played)",
        )
    }
}

private fun assertTrue(condition: Boolean, message: String) {
    assertTrue(message, condition)
}
