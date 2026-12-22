package com.github.libretube.desktop.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SonicTimeStretcherTest {
    private val sampleRate = 48_000
    private val channels = 2
    private val chunkFrames = 960

    @Test
    fun `unity speed passes audio through bit-exact with zero latency`() {
        val stretcher = SonicTimeStretcher(sampleRate)
        val input = FloatArray(chunkFrames * channels) { (it % 17) * 0.05f - 0.4f }
        val output = FloatArray(chunkFrames * channels)

        val outFrames = stretcher.process(input, chunkFrames, channels, 1.0f, output)

        assertEquals(chunkFrames, outFrames)
        assertArrayEquals(input, output, 0f)
    }

    @Test
    fun `zero frames or channels returns zero`() {
        val stretcher = SonicTimeStretcher(sampleRate)
        val buf = FloatArray(64)
        assertEquals(0, stretcher.process(buf, 0, channels, 1.5f, buf))
        assertEquals(0, stretcher.process(buf, 8, 0, 1.5f, buf))
    }

    @Test
    fun `duration matches requested speed across fast and slow rates`() {
        val totalInFrames = sampleRate // 1 second
        for (speed in listOf(0.4f, 0.5f, 0.75f, 1.25f, 1.5f, 2.0f, 3.0f)) {
            val stretcher = SonicTimeStretcher(sampleRate)
            val totalOutFrames = runSine(stretcher, 440.0, totalInFrames, speed).size / channels
            val expected = totalInFrames / speed
            val relativeError = abs(totalOutFrames - expected) / expected
            assertTrue(
                "speed=$speed expected=$expected actual=$totalOutFrames err=$relativeError",
                relativeError < 0.06f,
            )
        }
    }

    @Test
    fun `pitch is preserved at 1_25x, 1_5x, and 0_75x`() {
        val targetHz = 440.0
        for (speed in listOf(0.75f, 1.25f, 1.5f)) {
            val stretcher = SonicTimeStretcher(sampleRate)
            val output = runSine(stretcher, targetHz, sampleRate, speed)
            val measuredHz = measureFrequencyHz(output, channel = 0)
            val relativeError = abs(measuredHz - targetHz) / targetHz
            assertTrue(
                "speed=$speed target=${targetHz}Hz measured=${measuredHz}Hz err=$relativeError",
                relativeError < 0.05,
            )
        }
    }

    @Test
    fun `stereo channels remain separated without crosstalk`() {
        val stretcher = SonicTimeStretcher(sampleRate)
        val totalFrames = sampleRate / 2
        val input = FloatArray(chunkFrames * channels)
        val output = FloatArray(chunkFrames * channels * 2)
        var maxRight = 0f
        var maxLeft = 0f
        var phase = 0.0
        val step = 2.0 * PI * 440.0 / sampleRate
        var offset = 0
        while (offset < totalFrames) {
            val n = minOf(chunkFrames, totalFrames - offset)
            for (f in 0 until n) {
                input[f * 2] = (0.7 * sin(phase)).toFloat()
                input[f * 2 + 1] = 0f
                phase += step
            }
            val written = stretcher.process(input, n, channels, 1.5f, output)
            for (f in 0 until written) {
                maxLeft = maxOf(maxLeft, abs(output[f * 2]))
                maxRight = maxOf(maxRight, abs(output[f * 2 + 1]))
            }
            offset += n
        }
        assertTrue("left channel should carry signal (max=$maxLeft)", maxLeft > 0.3f)
        assertEquals(0f, maxRight, 1e-6f)
    }

    @Test
    fun `reset drops buffered pre-reset audio`() {
        val stretcher = SonicTimeStretcher(sampleRate)
        val loud = FloatArray(chunkFrames * channels) { 0.8f }
        val quiet = FloatArray(chunkFrames * channels) { 0.1f }
        val out = FloatArray(chunkFrames * channels * 2)

        stretcher.process(loud, chunkFrames, channels, 1.5f, out)
        stretcher.reset()

        val frames = stretcher.process(quiet, chunkFrames, channels, 1.0f, out)
        assertEquals(chunkFrames, frames)
        for (i in 0 until frames * channels) {
            assertEquals(0.1f, out[i], 1e-6f)
        }
    }

    @Test
    fun `dynamic speed transitions and small output buffers do not overflow`() {
        val stretcher = SonicTimeStretcher(sampleRate)
        val input =
            FloatArray(chunkFrames * channels) { f ->
                sin(2.0 * PI * 300.0 * (f / channels) / sampleRate).toFloat()
            }
        val smallOut = FloatArray(256 * channels)
        val speeds = listOf(1.5f, 1.5f, 1.25f, 1.0f, 0.75f, 1.5f, 2.0f)
        for (spd in speeds) {
            val produced = stretcher.process(input, chunkFrames, channels, spd, smallOut)
            assertTrue("produced=$produced exceeds output capacity", produced <= 256)
        }
    }

    private fun runSine(
        stretcher: SonicTimeStretcher,
        freqHz: Double,
        totalFrames: Int,
        speed: Float,
    ): FloatArray {
        val input = FloatArray(chunkFrames * channels)
        val outChunk = FloatArray((chunkFrames * 4) * channels)
        val collected = ArrayList<Float>((totalFrames / speed * channels).toInt() + 4096)
        val step = 2.0 * PI * freqHz / sampleRate
        var phase = 0.0
        var produced = 0
        while (produced < totalFrames) {
            val n = minOf(chunkFrames, totalFrames - produced)
            for (f in 0 until n) {
                val sample = (0.7 * sin(phase)).toFloat()
                input[f * 2] = sample
                input[f * 2 + 1] = sample
                phase += step
            }
            val written = stretcher.process(input, n, channels, speed, outChunk)
            for (i in 0 until written * channels) {
                collected += outChunk[i]
            }
            produced += n
        }
        return collected.toFloatArray()
    }

    private fun measureFrequencyHz(interleaved: FloatArray, channel: Int): Double {
        val frames = interleaved.size / channels
        val start = frames / 10
        val end = frames - start
        var risingCrossings = 0
        for (f in (start + 1) until end) {
            val prev = interleaved[(f - 1) * channels + channel]
            val curr = interleaved[f * channels + channel]
            if (prev <= 0f && curr > 0f) risingCrossings++
        }
        val durationSec = (end - start).toDouble() / sampleRate
        return risingCrossings / durationSec
    }
}
