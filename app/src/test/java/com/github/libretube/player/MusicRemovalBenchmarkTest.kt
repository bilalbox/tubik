package com.github.libretube.player

import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicRemovalBenchmarkTest {

    private class InstantFakeEngine : MusicRemovalProcessorEngine {
        override val sampleRate: Int = 16_000
        override val hopSize: Int = 512
        override val latencySamples: Int = 512
        override val isMutedForOverload: Boolean = false
        override val isUsingFallbackModel: Boolean = false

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
        ): NativeProcessResult =
            NativeProcessResult(inFrames, isMuted = false, startsFromSilence = false)

        override fun drainBuffer(
            isFloatPcm: Boolean,
            outDirectBuf: ByteBuffer,
            outOffsetBytes: Int,
            outCapacityFrames: Int,
            enabled: Boolean,
            playbackSpeed: Float,
        ): NativeProcessResult = NativeProcessResult(0, isMuted = false, startsFromSilence = false)

        override fun processHop(
            hop: FloatArray,
            enabled: Boolean,
            playbackSpeed: Float,
        ): NativeProcessResult =
            NativeProcessResult(hop.size, isMuted = false, startsFromSilence = false)

        override fun reset() = Unit

        override fun close() = Unit
    }

    private fun loadAssetBytes(filename: String): ByteArray =
        sequenceOf(File("src/main/assets/$filename"), File("app/src/main/assets/$filename"))
            .first { it.exists() }
            .readBytes()

    @Test
    fun `runBenchmark reports ordered percentiles and safeMaxSpeed for 10s synthetic PCM`() {
        val pcm = MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm()
        assertEquals(10 * 16_000, pcm.size)

        val report =
            MusicRemovalBenchmark.runBenchmark(
                modelName = "instant-fake",
                engineFactory = { InstantFakeEngine() },
                audioSamples = pcm,
                playbackSpeed = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
            )

        assertEquals((10 * 16_000) / 512, report.hopCount)
        assertTrue(report.p50HopMs <= report.p95HopMs)
        assertTrue(report.p95HopMs <= report.p99HopMs)
        assertTrue(report.safeMaxSpeed <= NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL)
        assertFalse(report.triggeredOverloadMute)
    }

    @Test
    fun `runBenchmark measures native tubik-dsp FastEnhancer Small and Tiny on host JVM`() {
        val pcm = MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm(durationSeconds = 2)
        val smallBytes = loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME)
        val tinyBytes = loadAssetBytes(OrtSpeechRuntime.FALLBACK_ASSET_FILENAME)
        val vadBytes = loadAssetBytes(OrtSpeechRuntime.VAD_ASSET_FILENAME)

        val smallReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = "fastenhancer_s_16k",
                engineFactory = {
                    NativeMusicRemovalEngine(
                        modelBlobsProvider = { ModelBlobs(smallBytes, null, vadBytes) },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
            )

        val tinyReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = "fastenhancer_t_16k",
                engineFactory = {
                    NativeMusicRemovalEngine(
                        modelBlobsProvider = { ModelBlobs(tinyBytes, null, vadBytes) },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
            )

        println("MusicRemovalBench Native JVM: $smallReport")
        println("MusicRemovalBench Native JVM: $tinyReport")

        assertEquals((2 * 16_000) / 512, smallReport.hopCount)
        assertEquals((2 * 16_000) / 512, tinyReport.hopCount)
        assertTrue(smallReport.p50HopMs <= smallReport.p95HopMs)
        assertTrue(tinyReport.p50HopMs <= tinyReport.p95HopMs)
        assertTrue(smallReport.sustainedRealtimeMultiplier >= 1.5)
        assertTrue(tinyReport.sustainedRealtimeMultiplier >= 1.5)
        assertFalse(smallReport.triggeredOverloadMute)
        assertFalse(tinyReport.triggeredOverloadMute)
    }
}
