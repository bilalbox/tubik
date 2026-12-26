package com.github.libretube.desktop.player

import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeProcessResult
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPipelineFailClosedTest {
    @Test
    fun `dsp exception triggers reset sets Overload Mute and outputs silence`() {
        val resets = AtomicInteger(0)
        val sink = RecordingSink()
        val failing =
            object : MusicRemovalProcessorEngine {
                override val isAvailable: Boolean = true
                override val isUsingFallbackModel: Boolean = false
                override val isMutedForOverload: Boolean = false
                override val sampleRate: Int = 16_000
                override val hopSize: Int = 512
                override val latencySamples: Int = 1_024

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
                ): NativeProcessResult = error("simulated DSP failure")

                override fun drainBuffer(
                    isFloatPcm: Boolean,
                    outDirectBuf: ByteBuffer,
                    outOffsetBytes: Int,
                    outCapacityFrames: Int,
                    enabled: Boolean,
                    playbackSpeed: Float,
                ): NativeProcessResult = NativeProcessResult(0, true, false, failed = false)

                override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
                    error("unused")

                override fun reset() {
                    resets.incrementAndGet()
                }

                override fun close() = Unit
            }

        val pipeline = AudioPipeline(sink, { failing }, initialMusicRemoval = true)
        val frames = 1_024
        val pcm = FloatArray(frames * sink.channels) { 0.75f }
        repeat(4) { pipeline.submit(PcmChunk(pcm, frames, optOut = false)) }
        pipeline.endOfStream()
        val deadline = System.currentTimeMillis() + 5_000
        while (!pipeline.isDone && System.currentTimeMillis() < deadline) Thread.sleep(10)
        val muted = pipeline.overloadMuted
        pipeline.close()

        assertTrue("expected DSP reset() on failure", resets.get() > 0)
        assertTrue("expected Overload Mute", muted)
        assertEquals(0, sink.heard.count { abs(it) > 1e-6f })
    }
}
