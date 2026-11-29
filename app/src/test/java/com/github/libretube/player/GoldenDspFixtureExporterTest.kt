package com.github.libretube.player

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exports deterministic TBKF v1 golden DSP fixtures for `native/tubik-dsp` parity tests when
 * `-Dtubik.exportGoldenFixtures=true` (or when a fixture file is missing), and otherwise verifies
 * that live Kotlin DSP output still matches the committed fixtures.
 */
class GoldenDspFixtureExporterTest {

    private data class HopMeta(
        val validSamples: Int,
        val isMuted: Int,
        val isUsingFallback: Int,
        val startsFromSilence: Int,
    )

    private data class FixtureData(
        val sampleRate: Int,
        val hopSize: Int,
        val flags: Int,
        val inSamples: FloatArray,
        val outSamples: FloatArray,
        val hopsMeta: List<HopMeta>,
    )

    private class TimedSpeechModel(
        private val delegate: SpeechModel,
        private val clock: AtomicLong,
        private val hopElapsedNs: (Int) -> Long,
    ) : SpeechModel by delegate {
        private var hopIndex = 0

        override fun processHop(hop: FloatArray): FloatArray {
            val out = delegate.processHop(hop)
            clock.addAndGet(hopElapsedNs(hopIndex++))
            return out
        }
    }

    @Test
    fun `export or verify resampler and post-filter fixtures`() {
        verifyOrExport("resampler_48k_to_16k.bin", buildResampler48kTo16k())
        verifyOrExport("resampler_16k_to_48k.bin", buildResampler16kTo48k())
        verifyOrExport("postfilter_16k.bin", buildPostFilter16k())
    }

    @Test
    fun `export or verify end-to-end engine parity fixtures`() {
        verifyOrExport("e2e_model_postfilter_no_vad.bin", buildModelPostFilterNoVad())
        verifyOrExport("e2e_speech_music_with_vad.bin", buildSpeechMusicWithVad())
        verifyOrExport("e2e_pure_silence.bin", buildPureSilence())
        verifyOrExport("e2e_pure_music.bin", buildPureMusic())
        verifyOrExport("e2e_toggle_midstream.bin", buildToggleMidstream())
        verifyOrExport("e2e_seek_reset.bin", buildSeekReset())
        verifyOrExport("e2e_overload_downshift_recovery.bin", buildOverloadDownshiftRecovery())
        verifyOrExport("e2e_eos_drain.bin", buildEosDrain())
    }

    private fun buildResampler48kTo16k(): FixtureData {
        val hops = 8
        val resampler = AudioResampler(fromRate = RATE_48K, toRate = RATE_16K)
        val inputs = FloatArray(hops * HOP_SIZE)
        val outputs = ArrayList<Float>()
        val metas = ArrayList<HopMeta>(hops)
        for (h in 0 until hops) {
            val hop = multiToneHop(RATE_48K, HOP_SIZE, h * HOP_SIZE)
            System.arraycopy(hop, 0, inputs, h * HOP_SIZE, HOP_SIZE)
            val count = resampler.resample(hop, HOP_SIZE, mutateInput = false)
            for (i in 0 until count) outputs.add(resampler.outputBuffer[i])
            metas.add(HopMeta(count, 0, 0, 0))
        }
        return FixtureData(RATE_48K, HOP_SIZE, 0, inputs, outputs.toFloatArray(), metas)
    }

    private fun buildResampler16kTo48k(): FixtureData {
        val hops = 8
        val resampler = AudioResampler(fromRate = RATE_16K, toRate = RATE_48K)
        val inputs = FloatArray(hops * HOP_SIZE)
        val outputs = ArrayList<Float>()
        val metas = ArrayList<HopMeta>(hops)
        for (h in 0 until hops) {
            if (h == 4) resampler.resetToSilence()
            val hop = speechLikeSignal(1, RATE_16K, HOP_SIZE, h * HOP_SIZE)
            System.arraycopy(hop, 0, inputs, h * HOP_SIZE, HOP_SIZE)
            val count = resampler.resample(hop, HOP_SIZE, mutateInput = false)
            for (i in 0 until count) outputs.add(resampler.outputBuffer[i])
            metas.add(HopMeta(count, 0, 0, if (h == 4) 1 else 0))
        }
        return FixtureData(RATE_16K, HOP_SIZE, 0, inputs, outputs.toFloatArray(), metas)
    }

    private fun buildPostFilter16k(): FixtureData {
        val hops = 24
        val total = hops * HOP_SIZE
        val pf = SpeechPostFilter(sampleRate = RATE_16K, modelDelaySamples = SUB_HOP)
        val inAll = FloatArray(total * 2)
        val outAll = FloatArray(total)
        val metas = ArrayList<HopMeta>(hops)
        for (h in 0 until hops) {
            val raw = speechLikeSignal(1, RATE_16K, HOP_SIZE, h * HOP_SIZE)
            val enh = FloatArray(HOP_SIZE) { i -> raw[i] * ENH_ATTENUATION }
            System.arraycopy(raw, 0, inAll, h * HOP_SIZE, HOP_SIZE)
            System.arraycopy(enh, 0, inAll, total + h * HOP_SIZE, HOP_SIZE)
            val pre = pf.preFilterInput(raw)
            if (h in 12..15) {
                pf.advanceDelayOnly(pre, enh)
                metas.add(HopMeta(HOP_SIZE, 1, 0, 0))
            } else {
                val filtered = pf.applySpectralFilter(pre, enh)
                System.arraycopy(filtered, 0, outAll, h * HOP_SIZE, HOP_SIZE)
                metas.add(HopMeta(HOP_SIZE, 0, 0, 0))
            }
        }
        return FixtureData(RATE_16K, HOP_SIZE, FLAG_POST_FILTER, inAll, outAll, metas)
    }

    private fun buildModelPostFilterNoVad(): FixtureData {
        val hops = 32
        val pcm = MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm(durationSeconds = 2)
        val inputs = pcm.copyOfRange(0, hops * HOP_SIZE)
        val engine = createRealEngine(useVad = false, useFallback = false)
        return engine.use {
            val data = runHops(it, inputs, hops, FLAG_POST_FILTER)
            assertTrue("Expected non-zero steady speech RMS", rms(data.outSamples) > 0.05f)
            data
        }
    }

    private fun buildSpeechMusicWithVad(): FixtureData {
        val hops = 48
        val inputs = speechPlusMusicSignal(hops * HOP_SIZE)
        val engine = createRealEngine(useVad = true, useFallback = false)
        return engine.use { runHops(it, inputs, hops, FLAG_VAD or FLAG_POST_FILTER) }
    }

    private fun buildPureSilence(): FixtureData {
        val hops = 16
        val inputs = FloatArray(hops * HOP_SIZE)
        val engine = createRealEngine(useVad = true, useFallback = false)
        return engine.use {
            val data = runHops(it, inputs, hops, FLAG_VAD or FLAG_POST_FILTER)
            assertTrue("Expected strict 0f on pure silence", data.outSamples.all { s -> s == 0f })
            data
        }
    }

    private fun buildPureMusic(): FixtureData {
        val hops = 24
        val inputs = musicChordSignal(hops * HOP_SIZE)
        val engine = createRealEngine(useVad = true, useFallback = false)
        return engine.use {
            val data = runHops(it, inputs, hops, FLAG_VAD or FLAG_POST_FILTER)
            val tail = data.outSamples.copyOfRange((hops - 4) * HOP_SIZE, hops * HOP_SIZE)
            assertTrue("Expected pure music gated down, rms=${rms(tail)}", rms(tail) < 0.01f)
            data
        }
    }

    private fun buildToggleMidstream(): FixtureData {
        val hops = 32
        val inputs =
            MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm(durationSeconds = 2)
                .copyOfRange(0, hops * HOP_SIZE)
        val outputs = FloatArray(hops * HOP_SIZE)
        val metas = ArrayList<HopMeta>(hops)
        val hop = FloatArray(HOP_SIZE)
        createRealEngine(useVad = false, useFallback = false).use { engine ->
            var prevEnabled: Boolean? = null
            for (h in 0 until hops) {
                val enabled = h !in 10..17
                System.arraycopy(inputs, h * HOP_SIZE, hop, 0, HOP_SIZE)
                val out = engine.processHop(hop, enabled = enabled, previousEnabled = prevEnabled)
                prevEnabled = enabled
                System.arraycopy(out.samples, 0, outputs, h * HOP_SIZE, out.validSamples)
                metas.add(hopMeta(out, engine))
            }
        }
        return FixtureData(RATE_16K, HOP_SIZE, FLAG_POST_FILTER, inputs, outputs, metas)
    }

    private fun buildSeekReset(): FixtureData {
        val hops = 32
        val inputs = speechPlusMusicSignal(hops * HOP_SIZE)
        val outputs = FloatArray(hops * HOP_SIZE)
        val metas = ArrayList<HopMeta>(hops)
        val hop = FloatArray(HOP_SIZE)
        createRealEngine(useVad = true, useFallback = false).use { engine ->
            for (h in 0 until hops) {
                if (h == 16) engine.reset()
                System.arraycopy(inputs, h * HOP_SIZE, hop, 0, HOP_SIZE)
                val prev = if (h == 0 || h == 16) null else true
                val out = engine.processHop(hop, enabled = true, previousEnabled = prev)
                System.arraycopy(out.samples, 0, outputs, h * HOP_SIZE, out.validSamples)
                metas.add(hopMeta(out, engine))
            }
        }
        return FixtureData(
            RATE_16K,
            HOP_SIZE,
            FLAG_VAD or FLAG_POST_FILTER,
            inputs,
            outputs,
            metas,
        )
    }

    private fun buildOverloadDownshiftRecovery(): FixtureData {
        val hops = 24
        val inputs =
            MusicRemovalBenchmark.generateSyntheticSpeechNoisePcm(durationSeconds = 2)
                .copyOfRange(0, hops * HOP_SIZE)
        val clock = AtomicLong(0L)
        val smallBytes = loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME)
        val tinyBytes = loadAssetBytes(OrtSpeechRuntime.FALLBACK_ASSET_FILENAME)
        val engine =
            MusicRemovalEngine(
                modelProvider = {
                    TimedSpeechModel(FastEnhancerSpeechModel(smallBytes), clock) { idx ->
                        if (idx in 4..5) SLOW_HOP_NS else FAST_HOP_NS
                    }
                },
                fallbackModelProvider = {
                    TimedSpeechModel(FastEnhancerSpeechModel(tinyBytes), clock) { idx ->
                        if (idx in 2..7) SLOW_HOP_NS else FAST_HOP_NS
                    }
                },
                gateProvider = null,
                config =
                    MusicRemovalConfig(
                        nanoTimeProvider = { clock.get() },
                        overloadSustainHops = OVERLOAD_SUSTAIN_HOPS,
                        downshiftSustainHops = DOWNSHIFT_SUSTAIN_HOPS,
                        enablePostFilter = true,
                        logTelemetry = false,
                        onOverloadMuted = { _, _ -> },
                    ),
            )
        return engine.use {
            runHops(it, inputs, hops, FLAG_POST_FILTER or FLAG_FALLBACK)
        }
    }

    private fun buildEosDrain(): FixtureData {
        val fullHops = 12
        val partialValid = EOS_PARTIAL_VALID
        val totalIn = fullHops * HOP_SIZE + HOP_SIZE
        val raw = speechPlusMusicSignal(totalIn)
        val inputs = raw.copyOf()
        for (i in fullHops * HOP_SIZE + partialValid until totalIn) inputs[i] = 0f

        val outputs = ArrayList<Float>()
        val metas = ArrayList<HopMeta>()
        val hop = FloatArray(HOP_SIZE)
        createRealEngine(useVad = true, useFallback = false).use { engine ->
            for (h in 0 until fullHops) {
                System.arraycopy(inputs, h * HOP_SIZE, hop, 0, HOP_SIZE)
                val out =
                    engine.processHop(
                        hop,
                        enabled = true,
                        previousEnabled = if (h == 0) null else true,
                    )
                for (i in 0 until out.validSamples) outputs.add(out.samples[i])
                metas.add(hopMeta(out, engine))
            }
            System.arraycopy(inputs, fullHops * HOP_SIZE, hop, 0, HOP_SIZE)
            engine.drainEndOfStream(
                finalHop = hop,
                validSamples = partialValid,
                enabled = true,
                previousEnabled = true,
            ) { chunk ->
                for (i in 0 until chunk.validSamples) outputs.add(chunk.samples[i])
                metas.add(hopMeta(chunk, engine))
                true
            }
        }
        return FixtureData(
            RATE_16K,
            HOP_SIZE,
            FLAG_VAD or FLAG_POST_FILTER,
            inputs,
            outputs.toFloatArray(),
            metas,
        )
    }

    private fun runHops(
        engine: MusicRemovalEngine,
        inputs: FloatArray,
        hops: Int,
        flags: Int,
    ): FixtureData {
        val outputs = FloatArray(hops * HOP_SIZE)
        val metas = ArrayList<HopMeta>(hops)
        val hop = FloatArray(HOP_SIZE)
        for (h in 0 until hops) {
            System.arraycopy(inputs, h * HOP_SIZE, hop, 0, HOP_SIZE)
            val prev = if (h == 0) null else true
            val out = engine.processHop(hop, enabled = true, previousEnabled = prev)
            System.arraycopy(out.samples, 0, outputs, h * HOP_SIZE, out.validSamples)
            metas.add(hopMeta(out, engine))
        }
        return FixtureData(RATE_16K, HOP_SIZE, flags, inputs, outputs, metas)
    }

    private fun createRealEngine(useVad: Boolean, useFallback: Boolean): MusicRemovalEngine {
        val smallBytes = loadAssetBytes(OrtSpeechRuntime.ASSET_FILENAME)
        val tinyBytes =
            if (useFallback) loadAssetBytes(OrtSpeechRuntime.FALLBACK_ASSET_FILENAME) else null
        val vadBytes = if (useVad) loadAssetBytes(OrtSpeechRuntime.VAD_ASSET_FILENAME) else null
        return MusicRemovalEngine(
            modelProvider = { FastEnhancerSpeechModel(smallBytes) },
            fallbackModelProvider = tinyBytes?.let { bytes -> { FastEnhancerSpeechModel(bytes) } },
            gateProvider = vadBytes?.let { bytes -> { SileroVadGate(bytes) } },
            config =
                MusicRemovalConfig(
                    enablePostFilter = true,
                    logTelemetry = false,
                    onOverloadMuted = { _, _ -> },
                ),
        )
    }

    private fun hopMeta(out: HopOutput, engine: MusicRemovalEngine): HopMeta =
        HopMeta(
            validSamples = out.validSamples,
            isMuted = if (out.isMuted) 1 else 0,
            isUsingFallback = if (engine.isUsingFallbackModel) 1 else 0,
            startsFromSilence = if (out.startsFromSilence) 1 else 0,
        )

    private fun verifyOrExport(filename: String, actual: FixtureData) {
        val dir = resolveFixturesDir()
        val file = File(dir, filename)
        val forceExport = System.getProperty("tubik.exportGoldenFixtures") == "true"
        if (forceExport || !file.exists()) {
            dir.mkdirs()
            writeFixture(file, actual)
            return
        }
        val expected = readFixture(file)
        assertEquals("$filename sampleRate", expected.sampleRate, actual.sampleRate)
        assertEquals("$filename hopSize", expected.hopSize, actual.hopSize)
        assertEquals("$filename flags", expected.flags, actual.flags)
        assertEquals("$filename inSamples.size", expected.inSamples.size, actual.inSamples.size)
        assertEquals("$filename outSamples.size", expected.outSamples.size, actual.outSamples.size)
        assertEquals("$filename hopsMeta", expected.hopsMeta, actual.hopsMeta)
        val diffRms = rmsDiff(expected.outSamples, actual.outSamples)
        assertTrue("$filename parity RMS $diffRms >= 1e-4", diffRms < PARITY_RMS_TOL)
    }

    private fun writeFixture(file: File, data: FixtureData) {
        val totalBytes =
            HEADER_BYTES +
                (data.inSamples.size + data.outSamples.size) * FLOAT_BYTES +
                data.hopsMeta.size * HOP_META_BYTES
        val buf = ByteBuffer.allocate(totalBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(MAGIC)
        buf.putInt(FORMAT_VERSION)
        buf.putInt(data.sampleRate)
        buf.putInt(data.hopSize)
        buf.putInt(data.inSamples.size)
        buf.putInt(data.outSamples.size)
        buf.putInt(data.hopsMeta.size)
        buf.putInt(data.flags)
        for (s in data.inSamples) buf.putFloat(s)
        for (s in data.outSamples) buf.putFloat(s)
        for (m in data.hopsMeta) {
            buf.putInt(m.validSamples)
            buf.putInt(m.isMuted)
            buf.putInt(m.isUsingFallback)
            buf.putInt(m.startsFromSilence)
        }
        file.writeBytes(buf.array())
    }

    private fun readFixture(file: File): FixtureData {
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(MAGIC, buf.int)
        assertEquals(FORMAT_VERSION, buf.int)
        val sampleRate = buf.int
        val hopSize = buf.int
        val numIn = buf.int
        val numOut = buf.int
        val numMeta = buf.int
        val flags = buf.int
        val inSamples = FloatArray(numIn) { buf.float }
        val outSamples = FloatArray(numOut) { buf.float }
        val metas =
            List(numMeta) {
                HopMeta(buf.int, buf.int, buf.int, buf.int)
            }
        return FixtureData(sampleRate, hopSize, flags, inSamples, outSamples, metas)
    }

    private fun resolveFixturesDir(): File {
        val candidates =
            listOf(
                File("../native/tubik-dsp/tests/fixtures"),
                File("native/tubik-dsp/tests/fixtures"),
            )
        return candidates.firstOrNull { it.parentFile?.parentFile?.exists() == true }
            ?: candidates.first()
    }

    private fun loadAssetBytes(filename: String): ByteArray =
        sequenceOf(File("src/main/assets/$filename"), File("app/src/main/assets/$filename"))
            .first { it.exists() }
            .readBytes()

    private fun multiToneHop(sampleRate: Int, size: Int, startSample: Int): FloatArray =
        FloatArray(size) { i ->
            val t = (startSample + i).toDouble() / sampleRate
            (0.35 * sin(2.0 * PI * 310.0 * t) +
                    0.35 * sin(2.0 * PI * 1000.0 * t) +
                    0.20 * sin(2.0 * PI * 12000.0 * t))
                .toFloat()
        }

    private fun speechLikeSignal(
        seconds: Int,
        sampleRate: Int,
        size: Int = seconds * sampleRate,
        startSample: Int = 0,
    ): FloatArray =
        FloatArray(size) { i ->
            val t = (startSample + i).toDouble() / sampleRate
            val env = 0.5 * (1.0 + sin(2.0 * PI * 3.0 * t))
            ((0.45 * sin(2.0 * PI * 180.0 * t) +
                    0.30 * sin(2.0 * PI * 540.0 * t) +
                    0.20 * sin(2.0 * PI * 1350.0 * t)) * env * 0.6)
                .toFloat()
        }

    private fun musicChordSignal(totalSamples: Int): FloatArray =
        FloatArray(totalSamples) { i ->
            val t = i.toDouble() / RATE_16K
            (0.25 * sin(2.0 * PI * 440.0 * t) +
                    0.20 * sin(2.0 * PI * 554.37 * t) +
                    0.20 * sin(2.0 * PI * 659.25 * t))
                .toFloat()
        }

    private fun speechPlusMusicSignal(totalSamples: Int): FloatArray {
        val speech = speechLikeSignal(1, RATE_16K, totalSamples)
        val music = musicChordSignal(totalSamples)
        return FloatArray(totalSamples) { i -> (speech[i] + music[i] * 0.4f).coerceIn(-1f, 1f) }
    }

    private fun rms(samples: FloatArray): Float =
        if (samples.isEmpty()) 0f
        else sqrt(samples.sumOf { (it * it).toDouble() } / samples.size).toFloat()

    private fun rmsDiff(a: FloatArray, b: FloatArray): Float =
        if (a.isEmpty()) 0f
        else
            sqrt(a.indices.sumOf { i -> (a[i] - b[i]).toDouble().let { it * it } } / a.size)
                .toFloat()

    companion object {
        private const val MAGIC = 0x54424B46
        private const val FORMAT_VERSION = 1
        private const val HEADER_BYTES = 32
        private const val HOP_META_BYTES = 16
        private const val FLOAT_BYTES = 4

        private const val RATE_16K = 16_000
        private const val RATE_48K = 48_000
        private const val HOP_SIZE = 512
        private const val SUB_HOP = 256
        private const val ENH_ATTENUATION = 0.85f
        private const val EOS_PARTIAL_VALID = 137

        private const val FLAG_VAD = 1
        private const val FLAG_POST_FILTER = 2
        private const val FLAG_FALLBACK = 4

        private const val FAST_HOP_NS = 4_000_000L
        private const val SLOW_HOP_NS = 60_000_000L
        private const val OVERLOAD_SUSTAIN_HOPS = 4
        private const val DOWNSHIFT_SUSTAIN_HOPS = 2

        private const val PARITY_RMS_TOL = 1e-4f
    }
}
