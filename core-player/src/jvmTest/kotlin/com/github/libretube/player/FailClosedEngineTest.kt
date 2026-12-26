package com.github.libretube.player

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FailClosedEngineTest {
    @Test
    fun `exceptions in process drain and hop fail closed without throwing`() {
        val wrapped = FailClosedEngine(ThrowingEngine())
        val buf = ByteBuffer.allocateDirect(64)

        val process = wrapped.processBuffer(buf, 0, 8, true, buf, 0, 8, true, 1f)
        assertTrue(process.failed)
        assertTrue(process.isMuted)
        assertEquals(0, process.framesWritten)

        val drain = wrapped.drainBuffer(true, buf, 0, 8, enabled = false, 1f)
        assertTrue(drain.failed)
        assertEquals(false, drain.isMuted)

        val hop = wrapped.processHop(FloatArray(8), enabled = true, 1f)
        assertTrue(hop.failed)
        assertTrue(hop.isMuted)
    }

    @Test
    fun `configure reset and close swallow engine exceptions`() {
        val wrapped = FailClosedEngine(ThrowingEngine())
        wrapped.configure(48_000, 2, 48_000, 2, true)
        wrapped.reset()
        wrapped.close()
    }
}

private class ThrowingEngine : MusicRemovalProcessorEngine {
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
    ) = error("configure boom")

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
    ): NativeProcessResult = error("process boom")

    override fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult = error("drain boom")

    override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
        error("hop boom")

    override fun reset() = error("reset boom")

    override fun close() = error("close boom")
}
