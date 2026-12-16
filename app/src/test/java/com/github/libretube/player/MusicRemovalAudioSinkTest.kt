package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalAudioSinkTest {
    private val delegated = AtomicInteger(0)

    /** Accepts every buffer the wrapper hands over; other calls return defaults. */
    private val delegate =
        Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) {
            _,
            method,
            _ ->
            when {
                method.name == "handleBuffer" -> {
                    delegated.incrementAndGet()
                    true
                }
                method.returnType == java.lang.Boolean.TYPE -> false
                method.returnType == java.lang.Long.TYPE -> 0L
                method.returnType == Integer.TYPE -> 0
                method.returnType == java.lang.Float.TYPE -> 0f
                else -> null
            }
        } as AudioSink

    private val pcm16Mono16k =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .setChannelCount(1)
            .setSampleRate(16_000)
            .build()

    @Test
    fun `a saturated processor declines the buffer without calling the real sink`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
                ringBufferCapacityHops = 4,
                outputWaitTimeoutMs = 0L,
            )
        val sink = MusicRemovalAudioSink(delegate, processor)
        try {
            sink.configure(AudioSink.AudioSinkConfig.Builder(pcm16Mono16k).build())
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()
            processor.queueInput(ProcessorPcm.blocks(0..3))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))

            val buffer = ProcessorPcm.blocks(4..4)
            assertFalse(sink.handleBuffer(buffer, 0L, 1))
            assertEquals(0, delegated.get())
            assertEquals(0, buffer.position())

            engine.hold = false
            engine.release.countDown()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!sink.handleBuffer(buffer, 0L, 1)) {
                assertTrue("never admitted", System.nanoTime() < deadline)
                processor.getOutput() // the real sink would deliver this to the track
                Thread.sleep(1)
            }
            assertEquals(1, delegated.get())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `Music Removal off hands every buffer straight to the real sink`() {
        val processor =
            MusicRemovalAudioProcessor(
                engine = SequencedFakeEngine(),
                isMusicRemovalEnabled = { false },
            )
        val sink = MusicRemovalAudioSink(delegate, processor)
        try {
            sink.configure(AudioSink.AudioSinkConfig.Builder(pcm16Mono16k).build())
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()
            repeat(10) { assertTrue(sink.handleBuffer(ProcessorPcm.blocks(it..it), 0L, 1)) }
            assertEquals(10, delegated.get())
        } finally {
            processor.reset()
        }
    }
}
