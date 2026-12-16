package com.github.libretube.player

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMusicRemovalEngineTest {

    private fun loadAssetBytes(filename: String): ByteArray =
        sequenceOf(
                File("src/main/assets/$filename"),
                File("app/src/main/assets/$filename"),
                File("../app/src/main/assets/$filename"),
            )
            .first { it.exists() }
            .readBytes()

    private fun realBlobs(): ModelBlobs =
        ModelBlobs(
            primary = loadAssetBytes("fastenhancer_s_16k.onnx"),
            fallback = loadAssetBytes("fastenhancer_t_16k.onnx"),
            vad = loadAssetBytes("silero_vad.onnx"),
        )

    private fun directFloatBuf(samples: FloatArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder()).apply {
            asFloatBuffer().put(samples)
        }

    private fun directShortBuf(frames: Int, channels: Int): ByteBuffer =
        ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())

    private fun rms(samples: FloatArray): Float =
        if (samples.isEmpty()) 0f
        else sqrt(samples.sumOf { (it * it).toDouble() } / samples.size).toFloat()

    @Test
    fun `clampPlaybackSpeed caps at 1_5x only when Music Removal is enabled`() {
        assertEquals(1.0f, NativeMusicRemovalEngine.clampPlaybackSpeed(1.0f, true), 1e-4f)
        assertEquals(1.5f, NativeMusicRemovalEngine.clampPlaybackSpeed(1.5f, true), 1e-4f)
        assertEquals(1.5f, NativeMusicRemovalEngine.clampPlaybackSpeed(2.0f, true), 1e-4f)
        assertEquals(2.0f, NativeMusicRemovalEngine.clampPlaybackSpeed(2.0f, false), 1e-4f)
    }

    @Test
    fun `processHop auto-configures and reuses direct buffers then reset clears overload`() {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = ::realBlobs)
        engine.use {
            val hop =
                FloatArray(512) { i ->
                    (0.3 * sin(2.0 * PI * 440.0 * i / 16_000.0)).toFloat()
                }
            val first = engine.processHop(hop, enabled = true, playbackSpeed = 1.0f)
            assertEquals(512, first.framesWritten)
            assertEquals(16_000, engine.sampleRate)
            assertEquals(512, engine.hopSize)

            // Second hop reuses hopInBuf / hopOutBuf capacity.
            val second = engine.processHop(hop, enabled = true, playbackSpeed = 1.25f)
            assertEquals(512, second.framesWritten)

            engine.reset()
            assertFalse(engine.isMutedForOverload)
        }
    }

    @Test
    fun `real native FastEnhancer and Silero VAD expose 1024-sample latency and gate 440 Hz tone`() {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = ::realBlobs)
        engine.use {
            engine.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            assertEquals(16_000, engine.sampleRate)
            assertEquals(512, engine.hopSize)
            assertEquals(1024, engine.latencySamples)

            val outBuf = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder())
            val hop = FloatArray(512)
            for (h in 0 until 16) {
                for (i in 0 until 512) {
                    val t = (h * 512 + i).toDouble() / 16_000.0
                    hop[i] = (0.4 * sin(2.0 * PI * 440.0 * t)).toFloat()
                }
                val inBuf = directFloatBuf(hop)
                outBuf.clear()
                val res =
                    engine.processBuffer(
                        inDirectBuf = inBuf,
                        inOffsetBytes = 0,
                        inFrames = 512,
                        isFloatPcm = true,
                        outDirectBuf = outBuf,
                        outOffsetBytes = 0,
                        outCapacityFrames = 512,
                        enabled = true,
                        playbackSpeed = 1.0f,
                    )
                assertEquals(512, res.framesWritten)
                assertFalse(res.isMuted)
            }
            val tail = FloatArray(512)
            outBuf.rewind()
            outBuf.asFloatBuffer().get(tail)
            assertTrue("Expected 440 Hz gated to silence, rms=${rms(tail)}", rms(tail) < 0.01f)
        }
    }

    @Test
    fun `stereo 48 kHz s16 input resamples with anti-aliasing to 16 kHz mono`() {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = ::realBlobs)
        engine.use {
            engine.configure(48_000, 2, 16_000, 1, initialEnabled = true)
            val inFrames = 4800
            val inBuf = directShortBuf(inFrames, 2)
            val outBuf = directShortBuf(4096, 1)

            var tailRms = 1.0f
            for (block in 0 until 6) {
                inBuf.clear()
                for (f in 0 until inFrames) {
                    val t = (block * inFrames + f).toDouble() / 48_000.0
                    val s = (0.5 * sin(2.0 * PI * 14_000.0 * t) * 32767.0).toInt().toShort()
                    inBuf.putShort(s)
                    inBuf.putShort(s)
                }
                outBuf.clear()
                val res =
                    engine.processBuffer(
                        inDirectBuf = inBuf,
                        inOffsetBytes = 0,
                        inFrames = inFrames,
                        isFloatPcm = false,
                        outDirectBuf = outBuf,
                        outOffsetBytes = 0,
                        outCapacityFrames = 4096,
                        enabled = true,
                        playbackSpeed = 1.0f,
                    )
                assertTrue(res.framesWritten > 0)
                if (block == 5) {
                    val samples = FloatArray(res.framesWritten)
                    outBuf.rewind()
                    for (i in 0 until res.framesWritten) {
                        samples[i] = outBuf.short.toFloat() / 32768f
                    }
                    tailRms = rms(samples)
                }
            }
            assertTrue("Expected 14 kHz suppressed < 0.01 RMS, got $tailRms", tailRms < 0.01f)
        }
    }

    @Test
    fun `toggle off-to-on fades from silence and drainBuffer emits latency tail`() {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = ::realBlobs)
        engine.use {
            engine.configure(16_000, 1, 16_000, 1, initialEnabled = false)
            val hop = FloatArray(512) { 0.3f }
            val inBuf = directFloatBuf(hop)
            val outBuf = ByteBuffer.allocateDirect(4096 * 4).order(ByteOrder.nativeOrder())

            val offRes = engine.processBuffer(inBuf, 0, 512, true, outBuf, 0, 4096, false, 1.0f)
            assertEquals(512, offRes.framesWritten)
            assertFalse(offRes.startsFromSilence)

            val onRes = engine.processBuffer(inBuf, 0, 512, true, outBuf, 0, 4096, true, 1.0f)
            assertEquals(512, onRes.framesWritten)
            assertTrue(onRes.startsFromSilence)
            assertEquals(0f, outBuf.getFloat(0), 1e-6f)

            // Partial 100-frame tail + drain must emit 100 + 1024 = 1124 frames
            val partial = FloatArray(100) { 0.2f }
            val pBuf = directFloatBuf(partial)
            val pRes = engine.processBuffer(pBuf, 0, 100, true, outBuf, 0, 4096, true, 1.0f)
            val dRes = engine.drainBuffer(true, outBuf, 0, 4096, true, 1.0f)
            assertEquals(100 + 1024, pRes.framesWritten + dRes.framesWritten)
        }
    }

    @Test
    fun `corrupt primary fails closed and valid fallback downshifts cleanly`() {
        val failClosed =
            NativeMusicRemovalEngine(
                modelBlobsProvider = {
                    ModelBlobs(ByteArray(8) { 1 }, null, null)
                },
            )
        failClosed.use {
            failClosed.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            val inBuf = directFloatBuf(FloatArray(512) { 0.5f })
            val outBuf = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder())
            val res = failClosed.processBuffer(inBuf, 0, 512, true, outBuf, 0, 512, true, 1.0f)
            assertTrue(res.isMuted)
            assertTrue(failClosed.isMutedForOverload)
            for (i in 0 until res.framesWritten) {
                assertEquals(0f, outBuf.getFloat(i * 4), 0f)
            }
        }

        val fallbackOnly =
            NativeMusicRemovalEngine(
                modelBlobsProvider = {
                    ModelBlobs(
                        primary = ByteArray(8) { 2 },
                        fallback = loadAssetBytes("fastenhancer_t_16k.onnx"),
                        vad = loadAssetBytes("silero_vad.onnx"),
                    )
                },
            )
        fallbackOnly.use {
            fallbackOnly.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            assertTrue(fallbackOnly.isUsingFallbackModel)
            assertFalse(fallbackOnly.isMutedForOverload)
            // Re-configuring with identical geometry reuses handle cleanly
            fallbackOnly.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            assertTrue(fallbackOnly.isUsingFallbackModel)
        }
    }

    @Test
    fun `concurrent close during processBuffer and reset fails closed without crash`() {
        val blobs = realBlobs()
        val hop = FloatArray(512) { i -> (0.3 * sin(2.0 * PI * 440.0 * i / 16_000.0)).toFloat() }
        val inBuf = directFloatBuf(hop)
        val outBuf = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder())

        repeat(4) { round ->
            runConcurrentCloseRound(blobs, inBuf, outBuf, delayMs = (round + 1).toLong())
        }
    }

    private fun runConcurrentCloseRound(
        blobs: ModelBlobs,
        inBuf: ByteBuffer,
        outBuf: ByteBuffer,
        delayMs: Long,
    ) {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = { blobs })
        engine.configure(16_000, 1, 16_000, 1, initialEnabled = true)
        val started = CountDownLatch(1)
        val stopWorker = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)

        val worker = Thread {
            runCatching {
                var iter = 0
                while (!stopWorker.get()) {
                    outBuf.clear()
                    engine.processBuffer(inBuf, 0, 512, true, outBuf, 0, 512, true, 1.0f)
                    if (iter % 3 == 0) engine.reset()
                    if (iter == 0) started.countDown()
                    iter++
                }
            }
                .onFailure { failure.compareAndSet(null, it) }
        }
        val closer = Thread {
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS))
                Thread.sleep(delayMs)
                engine.close()
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                stopWorker.set(true)
            }
        }

        worker.start()
        closer.start()
        closer.join(10_000)
        stopWorker.set(true)
        worker.join(10_000)
        assertFalse("closer thread timed out", closer.isAlive)
        assertFalse("worker thread timed out", worker.isAlive)
        assertEquals("unexpected concurrency failure: ${failure.get()}", null, failure.get())

        val postCloseProcess = engine.processBuffer(inBuf, 0, 512, true, outBuf, 0, 512, true, 1.0f)
        assertEquals(0, postCloseProcess.framesWritten)
        assertTrue(postCloseProcess.isMuted)
        assertTrue("a missing handle is a known failure", postCloseProcess.failed)

        val postCloseDrain = engine.drainBuffer(true, outBuf, 0, 512, true, 1.0f)
        assertEquals(0, postCloseDrain.framesWritten)
        assertTrue(postCloseDrain.isMuted)
        assertTrue(postCloseDrain.failed)
    }

    @Test
    fun `a native error is a failure while warm-up buffering is not`() {
        val engine = NativeMusicRemovalEngine(modelBlobsProvider = { realBlobs() })
        try {
            engine.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            val inBuf = directFloatBuf(FloatArray(100) { 0.1f })
            val outBuf = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder())

            val warmUp = engine.processBuffer(inBuf, 0, 100, true, outBuf, 0, 512, true, 1.0f)
            assertEquals("less than a hop is buffered", 0, warmUp.framesWritten)
            assertFalse(warmUp.failed)

            // More frames than the input buffer holds: the bridge rejects the call (-1).
            val error = engine.processBuffer(inBuf, 0, 10_000, true, outBuf, 0, 512, true, 1.0f)
            assertTrue(error.failed)
            assertEquals(0, error.framesWritten)

            val drainError = engine.drainBuffer(true, outBuf, 0, 10_000, true, 1.0f)
            assertTrue(drainError.failed)
        } finally {
            engine.close()
        }
    }
}
