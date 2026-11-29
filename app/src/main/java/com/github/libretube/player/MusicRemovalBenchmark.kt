package com.github.libretube.player

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

object MusicRemovalBenchmark {
    private const val DEFAULT_DURATION_SECONDS = 10
    private const val DEFAULT_SAMPLE_RATE = 16_000
    private const val HOP_SIZE = 512
    private const val HOP_DURATION_MS = 32.0
    private const val NS_PER_MS = 1_000_000.0
    private const val SAFE_HEADROOM_FACTOR = 0.85
    private const val PRNG_MULTIPLIER = 6364136223846793005L
    private const val PRNG_INCREMENT = 1442695040888963407L
    private const val PRNG_SHIFT = 33
    private const val PRNG_MASK = 0x7FFF_FFFFL
    private const val PRNG_SCALE = 1.0f / PRNG_MASK.toFloat()
    private const val FORMANT_1_HZ = 180.0
    private const val FORMANT_2_HZ = 540.0
    private const val FORMANT_3_HZ = 1350.0
    private const val MODULATION_HZ = 3.0
    private const val SPEECH_GAIN = 0.35f
    private const val NOISE_GAIN = 0.05f
    private const val PERCENTILE_50 = 0.50
    private const val PERCENTILE_95 = 0.95
    private const val PERCENTILE_99 = 0.99

    data class BenchmarkReport(
        val modelName: String,
        val warmupMs: Double,
        val hopCount: Int,
        val p50HopMs: Double,
        val p95HopMs: Double,
        val p99HopMs: Double,
        val sustainedRealtimeMultiplier: Double,
        val safeMaxSpeed: Float,
        val triggeredOverloadMute: Boolean,
    )

    fun generateSyntheticSpeechNoisePcm(
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
    ): FloatArray {
        val totalSamples = durationSeconds * sampleRate
        val output = FloatArray(totalSamples)
        var state = 0x1234_5678_9ABC_DEF0L
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val envelope = 0.5 * (1.0 + sin(2.0 * PI * MODULATION_HZ * t))
            val speech =
                (sin(2.0 * PI * FORMANT_1_HZ * t) * 0.5 +
                    sin(2.0 * PI * FORMANT_2_HZ * t) * 0.3 +
                    sin(2.0 * PI * FORMANT_3_HZ * t) * 0.2) * envelope
            state = state * PRNG_MULTIPLIER + PRNG_INCREMENT
            val randomSigned = (((state ushr PRNG_SHIFT) and PRNG_MASK) * PRNG_SCALE) * 2.0f - 1.0f
            output[i] =
                (speech.toFloat() * SPEECH_GAIN + randomSigned * NOISE_GAIN).coerceIn(-1f, 1f)
        }
        return output
    }

    fun runBenchmark(
        modelName: String,
        engineFactory: () -> MusicRemovalProcessorEngine,
        audioSamples: FloatArray = generateSyntheticSpeechNoisePcm(),
        playbackSpeed: Float = NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
    ): BenchmarkReport {
        val hopCount = audioSamples.size / HOP_SIZE
        require(hopCount > 0) { "audioSamples must contain at least $HOP_SIZE samples" }
        val hopDurationsNs = LongArray(hopCount)
        val hop = FloatArray(HOP_SIZE)
        var warmupMs = 0.0
        var triggeredOverloadMute = false

        engineFactory().use { engine ->
            val warmupStart = System.nanoTime()
            engine.configure(
                inputSampleRate = DEFAULT_SAMPLE_RATE,
                inputChannels = 1,
                outputSampleRate = DEFAULT_SAMPLE_RATE,
                outputChannels = 1,
                initialEnabled = true,
            )
            System.arraycopy(audioSamples, 0, hop, 0, HOP_SIZE)
            engine.processHop(hop, enabled = true, playbackSpeed = playbackSpeed)
            warmupMs = (System.nanoTime() - warmupStart) / NS_PER_MS
            triggeredOverloadMute = engine.isMutedForOverload

            for (hopIdx in 0 until hopCount) {
                val offset = hopIdx * HOP_SIZE
                System.arraycopy(audioSamples, offset, hop, 0, HOP_SIZE)
                val startNs = System.nanoTime()
                val out = engine.processHop(hop, enabled = true, playbackSpeed = playbackSpeed)
                hopDurationsNs[hopIdx] = System.nanoTime() - startNs
                if (out.isMuted || engine.isMutedForOverload) {
                    triggeredOverloadMute = true
                }
            }
        }

        val sortedMs = DoubleArray(hopCount) { hopDurationsNs[it] / NS_PER_MS }
        sortedMs.sort()
        val meanHopMs = (sortedMs.sum() / hopCount).coerceAtLeast(1e-6)
        val sustainedMultiplier =
            (HOP_DURATION_MS / meanHopMs) *
                (playbackSpeed.coerceAtLeast(0.25f) /
                    NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL)
        val rawMultiplier = HOP_DURATION_MS / meanHopMs
        val safeMaxSpeed =
            minOf(
                NativeMusicRemovalEngine.MAX_SPEED_WITH_MUSIC_REMOVAL,
                (rawMultiplier * SAFE_HEADROOM_FACTOR).toFloat(),
            )

        return BenchmarkReport(
            modelName = modelName,
            warmupMs = warmupMs,
            hopCount = hopCount,
            p50HopMs = percentile(sortedMs, PERCENTILE_50),
            p95HopMs = percentile(sortedMs, PERCENTILE_95),
            p99HopMs = percentile(sortedMs, PERCENTILE_99),
            sustainedRealtimeMultiplier = sustainedMultiplier,
            safeMaxSpeed = safeMaxSpeed,
            triggeredOverloadMute = triggeredOverloadMute,
        )
    }

    private fun percentile(sorted: DoubleArray, fraction: Double): Double {
        val index = (ceil(fraction * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }
}
