package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalAudioProcessorTest {

    private class FakeProcessorEngine(
        private val onProcess:
            (
                inBuf: ByteBuffer,
                inOff: Int,
                inFrames: Int,
                isFloat: Boolean,
                outBuf: ByteBuffer,
                outOff: Int,
                outCap: Int,
                enabled: Boolean,
            ) -> NativeProcessResult =
            { inBuf, inOff, inFrames, isFloat, outBuf, outOff, _, _ ->
                val sampleBytes = if (isFloat) 4 else 2
                val copyBytes = inFrames * sampleBytes
                inBuf.position(inOff)
                val oldLim = inBuf.limit()
                inBuf.limit(inOff + copyBytes)
                outBuf.position(outOff)
                outBuf.put(inBuf)
                inBuf.limit(oldLim)
                NativeProcessResult(inFrames, isMuted = false, startsFromSilence = false)
            },
    ) : MusicRemovalProcessorEngine {
        override val sampleRate: Int = 16_000
        override val hopSize: Int = 512
        override val latencySamples: Int = 0
        override var isMutedForOverload: Boolean = false
        override var isUsingFallbackModel: Boolean = false

        val processCalls = AtomicInteger(0)
        val resetCalls = AtomicInteger(0)
        val closeCalls = AtomicInteger(0)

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
        ): NativeProcessResult {
            processCalls.incrementAndGet()
            return onProcess(
                inDirectBuf,
                inOffsetBytes,
                inFrames,
                isFloatPcm,
                outDirectBuf,
                outOffsetBytes,
                outCapacityFrames,
                enabled,
            )
        }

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
        ): NativeProcessResult = NativeProcessResult(hop.size, false, false)

        override fun reset() {
            resetCalls.incrementAndGet()
            isMutedForOverload = false
        }

        override fun close() {
            closeCalls.incrementAndGet()
        }
    }

    private fun pcm16Buffer(samples: ShortArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            for (s in samples) putShort(s)
            flip()
        }

    private fun drainShorts(
        processor: MusicRemovalAudioProcessor,
        minShorts: Int,
        timeoutMs: Long = 2000L,
    ): ShortArray {
        val collected = ArrayList<Short>()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (collected.size < minShorts && System.currentTimeMillis() < deadline) {
            val out = processor.getOutput()
            if (out.hasRemaining()) {
                out.order(ByteOrder.nativeOrder())
                while (out.hasRemaining()) collected.add(out.short)
            } else {
                Thread.sleep(1)
            }
        }
        return collected.toShortArray()
    }

    private fun drainUntilEnded(
        processor: MusicRemovalAudioProcessor,
        timeoutMs: Long = 2000L,
    ): ShortArray {
        val collected = ArrayList<Short>()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!processor.isEnded() && System.currentTimeMillis() < deadline) {
            val out = processor.getOutput()
            if (out.hasRemaining()) {
                out.order(ByteOrder.nativeOrder())
                while (out.hasRemaining()) collected.add(out.short)
            } else {
                Thread.sleep(1)
            }
        }
        return collected.toShortArray()
    }

    private fun loadAssetBytes(filename: String): ByteArray =
        sequenceOf(File("src/main/assets/$filename"), File("app/src/main/assets/$filename"))
            .first { it.exists() }
            .readBytes()

    @Test
    fun `when Music Removal is off, multi-channel native-rate audio passes through without invoking engine`() {
        val engine = FakeProcessorEngine()
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { false },
            )
        try {
            val inputFormat = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)
            val outputFormat = processor.configure(inputFormat)
            assertEquals(inputFormat, outputFormat)
            processor.flush()

            val input = ShortArray(2048) { i -> ((i * 17) % 10000 - 5000).toShort() }
            processor.queueInput(pcm16Buffer(input))
            val out = processor.getOutput().order(ByteOrder.nativeOrder())
            assertEquals(input.size * 2, out.remaining())
            for (expected in input) assertEquals(expected, out.short)
            assertEquals(0, engine.processCalls.get())
        } finally {
            processor.reset()
        }
    }

    @Test
    fun `stereo 48 kHz input resamples with anti-aliasing to 16 kHz mono output via native tubik-dsp`() {
        val engine =
            NativeMusicRemovalEngine(
                modelBlobsProvider = {
                    ModelBlobs(
                        primary = loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME),
                        fallback = loadAssetBytes(OrtSpeechRuntime.FALLBACK_ASSET_FILENAME),
                        vad = loadAssetBytes(OrtSpeechRuntime.VAD_ASSET_FILENAME),
                    )
                },
            )
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
            )
        try {
            val outputFormat =
                processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            assertEquals(16000, outputFormat.sampleRate)
            assertEquals(1, outputFormat.channelCount)
            processor.flush()

            val frames = 48000 / 2
            val stereo =
                ShortArray(frames * 2) { idx ->
                    val frame = idx / 2
                    (0.5 * sin(2.0 * PI * 14000.0 * frame / 48000.0) * 32767.0).toInt().toShort()
                }
            processor.queueInput(pcm16Buffer(stereo))
            val out = drainShorts(processor, minShorts = 512 * 10)
            assertTrue(out.size >= 512 * 10)
            val tail = out.sliceArray(512 * 4 until out.size)
            val tailRms = sqrt(tail.map { (it / 32767.0) * (it / 32767.0) }.average())
            assertTrue(
                "Expected 14 kHz tone suppressed after 48k->16k decimation, rms=$tailRms",
                tailRms < 0.01,
            )
        } finally {
            processor.reset()
        }
    }

    @Test
    fun `Overload Mute silences emitted samples and reports via callback`() {
        var mutedMode = true
        lateinit var engine: FakeProcessorEngine
        engine = FakeProcessorEngine { inBuf, inOff, inFrames, _, outBuf, outOff, _, _ ->
            engine.isMutedForOverload = mutedMode
            outBuf.position(outOff)
            val shorts = inFrames * 2
            for (i in 0 until shorts) {
                outBuf.putShort(if (mutedMode) 0 else 15000)
            }
            NativeProcessResult(
                framesWritten = inFrames,
                isMuted = mutedMode,
                startsFromSilence = !mutedMode,
            )
        }

        val muteEvents = ArrayList<Boolean>()
        var enabled = false
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { enabled },
                onOverloadMuteChanged = { synchronized(muteEvents) { muteEvents.add(it) } },
            )
        try {
            processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            processor.flush()

            enabled = true
            val oneHopStereo = ShortArray(1600 * 2) { 20000 }
            processor.queueInput(pcm16Buffer(oneHopStereo))
            val mutedOut = drainShorts(processor, minShorts = 1500 * 2)
            assertTrue(mutedOut.isNotEmpty())
            assertTrue(mutedOut.all { it == 0.toShort() })
            assertTrue(processor.isMutedForOverload)
            assertTrue(synchronized(muteEvents) { muteEvents.contains(true) })

            mutedMode = false
            processor.queueInput(pcm16Buffer(oneHopStereo))
            val recoveredOut = drainShorts(processor, minShorts = 1500 * 2)
            assertFalse(processor.isMutedForOverload)
            assertTrue(synchronized(muteEvents) { muteEvents.lastOrNull() == false })
            assertTrue(recoveredOut.any { abs(it.toInt()) > 10000 })
        } finally {
            processor.reset()
        }
    }

    private fun saturatedProcessor(engine: SequencedFakeEngine) =
        MusicRemovalAudioProcessor(
            engine = engine,
            isMusicRemovalEnabled = { true },
            ringBufferCapacityHops = 4,
            // Production setting (PlayerFactory): getOutput never waits for the worker.
            outputWaitTimeoutMs = 0L,
        )

    @Test
    fun `a full ring leaves rejected input unread and returns promptly`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = saturatedProcessor(engine)
        try {
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()

            processor.queueInput(ProcessorPcm.blocks(0..0))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            // Block 0 stays in its slot while the worker holds it, so three more fill the ring.
            for (id in 1..3) {
                val block = ProcessorPcm.blocks(id..id)
                processor.queueInput(block)
                assertEquals("block $id accepted whole", 0, block.remaining())
            }

            val rejected = ProcessorPcm.blocks(4..4)
            val startNs = System.nanoTime()
            processor.queueInput(rejected)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            assertTrue("queueInput blocked for ${elapsedMs}ms", elapsedMs < 250L)
            assertEquals("rejected bytes must stay unread", 0, rejected.position())
            assertEquals("the worker is still held on block 0", 1, engine.processCalls.get())

            engine.hold = false
            engine.release.countDown()
            val out = ArrayList<Short>()
            ProcessorPcm.pumpToEnd(processor, listOf(rejected), out)
            assertArrayEquals(ProcessorPcm.negated(0..4), out.toShortArray())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `input larger than the free slots advances only by the accepted prefix`() {
        val engine = SequencedFakeEngine().apply { hold = true }
        val processor = saturatedProcessor(engine)
        try {
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()

            processor.queueInput(ProcessorPcm.blocks(0..0))
            assertTrue(engine.entered.await(2, TimeUnit.SECONDS))
            processor.queueInput(ProcessorPcm.blocks(1..1))

            // Two slots are free; blocks 2..4 need three.
            val large = ProcessorPcm.blocks(2..4)
            processor.queueInput(large)
            assertEquals(2 * ProcessorPcm.SLOT_BYTES, large.position())
            processor.queueInput(large)
            assertEquals("a retry into a full ring", 2 * ProcessorPcm.SLOT_BYTES, large.position())

            engine.hold = false
            engine.release.countDown()
            val out = ArrayList<Short>()
            ProcessorPcm.pumpToEnd(processor, listOf(large), out)
            assertArrayEquals(ProcessorPcm.negated(0..4), out.toShortArray())
        } finally {
            engine.release.countDown()
            processor.reset()
        }
    }

    @Test
    fun `flush on seek discards stale in-flight failing buffer without re-muting and aborts EOS drain`() {
        val startedSlow = CountDownLatch(1)
        val releaseSlow = CountDownLatch(1)
        val failNext = AtomicBoolean(true)
        lateinit var engine: FakeProcessorEngine
        engine = FakeProcessorEngine { _, _, inFrames, _, outBuf, outOff, _, _ ->
            if (failNext.getAndSet(false)) {
                startedSlow.countDown()
                releaseSlow.await(2, TimeUnit.SECONDS)
                engine.isMutedForOverload = true
                NativeProcessResult(0, isMuted = true, startsFromSilence = false)
            } else {
                engine.isMutedForOverload = false
                outBuf.position(outOff)
                repeat(inFrames) { outBuf.putShort(15000) }
                NativeProcessResult(inFrames, isMuted = false, startsFromSilence = false)
            }
        }
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
            )
        try {
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()

            processor.queueInput(pcm16Buffer(ShortArray(512) { 5000 }))
            assertTrue(startedSlow.await(1, TimeUnit.SECONDS))

            processor.flush()
            releaseSlow.countDown()

            processor.queueInput(pcm16Buffer(ShortArray(512 * 2) { 5000 }))
            val postSeek = drainShorts(processor, minShorts = 512)
            assertTrue(postSeek.any { it > 10000 })
            assertFalse(processor.isMutedForOverload)

            processor.queueEndOfStream()
            processor.flush()
            assertFalse(processor.isEnded())
            assertEquals(0, processor.getOutput().remaining())
        } finally {
            releaseSlow.countDown()
            processor.reset()
        }
    }

    @Test
    fun `end-to-end integration through native tubik-dsp drains full latencySamples`() {
        val smallBytes = loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME)
        val vadBytes = loadAssetBytes(OrtSpeechRuntime.VAD_ASSET_FILENAME)
        val engine =
            NativeMusicRemovalEngine(
                modelBlobsProvider = { ModelBlobs(smallBytes, null, vadBytes) },
            )
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
            )
        try {
            val outFmt =
                processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            assertEquals(16000, outFmt.sampleRate)
            processor.flush()

            // Feed 1 full hop (512) + 128 partial samples, then EOS -> 512 + 128 + 1024 = 1664
            processor.queueInput(pcm16Buffer(ShortArray(512 + 128) { 1000 }))
            processor.queueEndOfStream()
            val emitted = drainUntilEnded(processor)
            assertTrue(processor.isEnded())
            assertEquals(512 + 128 + 1024, emitted.size)
        } finally {
            processor.reset()
        }
    }

    @Test
    fun `slow exiting worker after reset and restart does not close engine or break new worker`() {
        val slowEntered = CountDownLatch(1)
        val releaseSlow = CountDownLatch(1)
        val blockFirst = AtomicBoolean(true)
        val engine = FakeProcessorEngine { _, _, inFrames, _, outBuf, outOff, _, _ ->
            if (blockFirst.getAndSet(false)) {
                slowEntered.countDown()
                releaseSlow.await(3, TimeUnit.SECONDS)
                outBuf.position(outOff)
                repeat(inFrames) { outBuf.putShort(1000) }
            } else {
                outBuf.position(outOff)
                repeat(inFrames) { outBuf.putShort(15000) }
            }
            NativeProcessResult(inFrames, isMuted = false, startsFromSilence = false)
        }
        val processor =
            MusicRemovalAudioProcessor(
                engine = engine,
                isMusicRemovalEnabled = { true },
            )
        try {
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()

            processor.queueInput(pcm16Buffer(ShortArray(512 * 2) { 5000 }))
            assertTrue(slowEntered.await(1, TimeUnit.SECONDS))

            processor.reset()
            processor.configure(AudioProcessor.AudioFormat(16000, 1, C.ENCODING_PCM_16BIT))
            processor.flush()
            processor.queueInput(pcm16Buffer(ShortArray(512 * 2) { 5000 }))

            releaseSlow.countDown()

            val out = drainShorts(processor, minShorts = 512)
            assertTrue("Expected processed output from restarted worker", out.any { it > 10000 })
            assertFalse(processor.isMutedForOverload)
            assertEquals(0, engine.closeCalls.get())
        } finally {
            releaseSlow.countDown()
            processor.reset()
        }
        assertEquals(1, engine.closeCalls.get())
    }
}
