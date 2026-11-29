package com.github.libretube.player

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicRemovalDeviceBenchmarkTest {

    @Test
    fun benchmarkPrimaryAndFallbackOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val blobs = OrtSpeechRuntime.loadModelBlobs(context)
        val pcm = MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm()

        val primaryReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = OrtSpeechRuntime.ASSET_FILENAME,
                engineFactory = {
                    NativeMusicRemovalEngine(
                        modelBlobsProvider = {
                            ModelBlobs(primary = blobs.primary, fallback = null, vad = blobs.vad)
                        },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
            )
        Log.i(TAG, "Primary: $primaryReport")

        val fallbackReport =
            MusicRemovalBenchmark.runBenchmark(
                modelName = OrtSpeechRuntime.FALLBACK_ASSET_FILENAME,
                engineFactory = {
                    NativeMusicRemovalEngine(
                        modelBlobsProvider = {
                            ModelBlobs(primary = blobs.fallback, fallback = null, vad = blobs.vad)
                        },
                    )
                },
                audioSamples = pcm,
                playbackSpeed = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
            )
        Log.i(TAG, "Fallback: $fallbackReport")

        assertEquals(pcm.size / 512, primaryReport.hopCount)
        assertEquals(pcm.size / 512, fallbackReport.hopCount)
        assertTrue(primaryReport.p50HopMs <= primaryReport.p95HopMs)
        assertTrue(fallbackReport.p50HopMs <= fallbackReport.p95HopMs)
    }

    companion object {
        private const val TAG = "MusicRemovalBench"
    }
}
