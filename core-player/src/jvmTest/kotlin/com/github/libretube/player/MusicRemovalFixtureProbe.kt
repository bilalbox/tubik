package com.github.libretube.player

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Plan 048 offline probe: runs a local A/V fixture's audio through the real Music Removal models.
 *
 * Skipped unless `build/av-sync/mr-probe/input.s16le` (48 kHz stereo PCM16, written by
 * `tools/av-sync/avsync_mr_offline.py`) exists, so CI never depends on generated media. Writes the
 * engine's 16 kHz mono output, with the drained tail, to `output.s16le` beside it. The engine adds
 * no compensation; what the scorer measures is the raw DSP delay and whether every marker survives
 * the voice gate.
 */
class MusicRemovalFixtureProbe {
    private fun probeDir(): File? =
        sequenceOf(File("build/av-sync/mr-probe"), File("../build/av-sync/mr-probe")).firstOrNull {
            File(it, INPUT).isFile
        }

    private fun asset(name: String): ByteArray =
        sequenceOf(File("app/src/main/assets/$name"), File("../app/src/main/assets/$name"))
            .first { it.exists() }
            .readBytes()

    @Test
    fun `fixture audio through the real models`() {
        val dir = probeDir()
        assumeTrue("no local fixture input", dir != null)
        val input = File(dir, INPUT).readBytes()
        val blobs =
            ModelBlobs(
                primary = asset("fastenhancer_s_16k.onnx"),
                fallback = asset("fastenhancer_t_16k.onnx"),
                vad = asset("silero_vad.onnx"),
            )
        val inBuf = ByteBuffer.allocateDirect(CHUNK_FRAMES * IN_FRAME_BYTES).order(NATIVE)
        val outBuf = ByteBuffer.allocateDirect(OUT_CAPACITY * OUT_FRAME_BYTES).order(NATIVE)
        val totalFrames = input.size / IN_FRAME_BYTES
        var expectedFrames = 0L
        File(dir, OUTPUT).outputStream().buffered().use { out ->
            fun emit(frames: Int) {
                val bytes = ByteArray(frames * OUT_FRAME_BYTES)
                outBuf.duplicate().apply { position(0) }.get(bytes)
                out.write(bytes)
            }
            NativeMusicRemovalEngine(modelBlobsProvider = { blobs }).use { engine ->
                engine.configure(IN_RATE, IN_CHANNELS, OUT_RATE, 1, initialEnabled = true)
                var frame = 0
                while (frame < totalFrames) {
                    val frames = minOf(CHUNK_FRAMES, totalFrames - frame)
                    inBuf.clear()
                    inBuf.put(input, frame * IN_FRAME_BYTES, frames * IN_FRAME_BYTES)
                    val res =
                        engine.processBuffer(
                            inBuf,
                            0,
                            frames,
                            false,
                            outBuf,
                            0,
                            OUT_CAPACITY,
                            true,
                            1.0f,
                        )
                    assertFalse("native failure at frame $frame", res.failed)
                    emit(res.framesWritten)
                    expectedFrames += res.framesWritten
                    frame += frames
                }
                val tail = engine.drainBuffer(false, outBuf, 0, OUT_CAPACITY, true, 1.0f)
                assertFalse(tail.failed)
                emit(tail.framesWritten)
                expectedFrames += tail.framesWritten
                val padded = totalFrames.toLong() * OUT_RATE / IN_RATE + engine.latencySamples
                File(dir, LATENCY).writeText("${engine.latencySamples}\n")
                assertEquals(padded.toDouble(), expectedFrames.toDouble(), 1.0)
            }
        }
    }

    private companion object {
        const val INPUT = "input.s16le"
        const val OUTPUT = "output.s16le"
        const val LATENCY = "latency_samples.txt"
        const val IN_RATE = 48_000
        const val IN_CHANNELS = 2
        const val IN_FRAME_BYTES = 4
        const val OUT_RATE = 16_000
        const val OUT_FRAME_BYTES = 2
        const val CHUNK_FRAMES = 4096
        const val OUT_CAPACITY = 8192
        val NATIVE: ByteOrder = ByteOrder.nativeOrder()
    }
}
