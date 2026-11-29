package com.github.libretube.player

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OrtSpeechRuntimeTest {

    private fun loadAssetBytes(filename: String): ByteArray =
        sequenceOf(File("src/main/assets/$filename"), File("app/src/main/assets/$filename"))
            .first { it.exists() }
            .readBytes()

    @Test
    fun `loadModelBlobs caches asset bytes per filename and resets on clearSharedInstancesForTests`() {
        assertEquals("fastenhancer_s_16k.onnx", OrtSpeechRuntime.ASSET_FILENAME)
        assertEquals("fastenhancer_t_16k.onnx", OrtSpeechRuntime.FALLBACK_ASSET_FILENAME)
        assertEquals("silero_vad.onnx", OrtSpeechRuntime.VAD_ASSET_FILENAME)

        OrtSpeechRuntime.clearSharedInstancesForTests()
        try {
            val ctx = RuntimeEnvironment.getApplication()
            var reads = 0
            val first =
                OrtSpeechRuntime.loadModelBlobs(ctx) { _, name ->
                    reads++
                    loadAssetBytes(name)
                }
            val second =
                OrtSpeechRuntime.loadModelBlobs(ctx) { _, name ->
                    reads++
                    loadAssetBytes(name)
                }
            assertEquals(3, reads)
            assertNotNull(first.primary)
            assertNotNull(first.fallback)
            assertNotNull(first.vad)
            assertArrayEquals(first.primary, second.primary)

            OrtSpeechRuntime.clearSharedInstancesForTests()
            val failed =
                OrtSpeechRuntime.loadModelBlobs(ctx) { _, _ ->
                    error("Simulated unreadable asset")
                }
            assertNull(failed.primary)
            assertNull(failed.fallback)
            assertNull(failed.vad)
        } finally {
            OrtSpeechRuntime.clearSharedInstancesForTests()
        }
    }
}
