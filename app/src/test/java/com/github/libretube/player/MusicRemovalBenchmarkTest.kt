package com.github.libretube.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicRemovalBenchmarkTest {

    private class InstantSpeechModel(
        override val sampleRate: Int = 16_000,
        override val hopSize: Int = 512,
        override val isLoaded: Boolean = true,
        override val latencySamples: Int = 512,
    ) : SpeechModel {
        override fun processHop(hop: FloatArray): FloatArray = hop.copyOf()

        override fun reset() = Unit

        override fun close() = Unit
    }

    private class InstantSpeechGate : SpeechGate {
        override val isLoaded: Boolean = true

        override fun prepare(sampleRate: Int, hopSize: Int): Int = 1

        override fun processHop(
            hop: FloatArray,
            sampleRate: Int,
            frameRatio: Float,
        ): Pair<Float, Float> = 1f to 1f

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
                engineFactory = {
                    MusicRemovalEngine(
                        modelProvider = { InstantSpeechModel() },
                        gateProvider = { InstantSpeechGate() },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = 1.5f,
            )

        assertEquals((10 * 16_000) / 512, report.hopCount)
        assertTrue(report.p50HopMs <= report.p95HopMs)
        assertTrue(report.p95HopMs <= report.p99HopMs)
        assertTrue(report.safeMaxSpeed <= MusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL)
        assertFalse(report.triggeredOverloadMute)
    }

    @Test
    fun `runBenchmark measures real ONNX FastEnhancer Small and Tiny on host JVM`() {
        val pcm = MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm(durationSeconds = 2)
        val vadBytes = loadAssetBytes(OrtSpeechRuntime.VAD_ASSET_FILENAME)

        val smallReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = "fastenhancer_s_16k",
                engineFactory = {
                    MusicRemovalEngine(
                        modelProvider = {
                            FastEnhancerSpeechModel(
                                loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME),
                            )
                        },
                        gateProvider = { SileroVadGate(vadBytes) },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = 1.5f,
            )

        val tinyReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = "fastenhancer_t_16k",
                engineFactory = {
                    MusicRemovalEngine(
                        modelProvider = {
                            FastEnhancerSpeechModel(
                                loadAssetBytes(OrtSpeechRuntime.FALLBACK_ASSET_FILENAME),
                            )
                        },
                        gateProvider = { SileroVadGate(vadBytes) },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = 1.5f,
            )

        println("MusicRemovalBench JVM: $smallReport")
        println("MusicRemovalBench JVM: $tinyReport")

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
