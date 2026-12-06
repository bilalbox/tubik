package com.github.libretube.desktop.player

import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeProcessResult
import java.nio.ByteBuffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Telling a Music Removal that cannot start apart from one that falls behind. */
class AudioPipelineAvailabilityTest {
    @Test
    fun `a missing native library is unavailable`() {
        val p = mutedPipeline { throw UnsatisfiedLinkError("no tubik_dsp_jni") }
        assertTrue(p.musicRemovalUnavailable)
    }

    @Test
    fun `an engine whose model did not start is unavailable`() {
        val engine =
            object : MarkerEngine() {
                override val isAvailable = false

                // A native handle of 0 consumes nothing and reports a mute
                // (NativeMusicRemovalEngine).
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
                ) = NativeProcessResult(0, isMuted = true, startsFromSilence = false)
            }
        assertTrue(mutedPipeline { engine }.musicRemovalUnavailable)
    }

    @Test
    fun `a DSP that fails while running is not unavailable`() {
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
        assertFalse(mutedPipeline { engine }.musicRemovalUnavailable)
    }

    /** Plays a little audio with Music Removal on and checks it was muted. */
    private fun mutedPipeline(engine: () -> MusicRemovalProcessorEngine?): AudioPipeline {
        val p = AudioPipeline(RecordingSink(), engine, initialMusicRemoval = true)
        repeat(CHUNKS) { p.submit(PcmChunk(FloatArray(FRAMES * 2) { 0.5f }, FRAMES, false)) }
        p.endOfStream()
        val deadline = System.currentTimeMillis() + 10_000
        while (!p.isDone && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue(p.overloadMuted)
        p.close()
        return p
    }

    private companion object {
        const val CHUNKS = 25
        const val FRAMES = 960
    }
}
