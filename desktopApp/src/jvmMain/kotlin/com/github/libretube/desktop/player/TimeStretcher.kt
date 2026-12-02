package com.github.libretube.desktop.player

import kotlin.math.abs

/**
 * Post-DSP duration change. Pitch-preserving atempo (FFmpeg) can replace this later; a linear
 * resampler keeps pipeline tests hermetic and latency low for step 3.
 */
fun interface TimeStretcher {
    /**
     * Writes stretched samples into [output] (interleaved). Returns output frame count. [speed] > 1
     * plays faster (fewer output frames for the same source).
     */
    fun process(
        input: FloatArray,
        inFrames: Int,
        channels: Int,
        speed: Float,
        output: FloatArray,
    ): Int
}

/** Linear-interpolation rate converter (pitch tracks speed). */
object LinearTimeStretcher : TimeStretcher {
    override fun process(
        input: FloatArray,
        inFrames: Int,
        channels: Int,
        speed: Float,
        output: FloatArray,
    ): Int {
        val outFrames =
            when {
                inFrames <= 0 -> 0
                !speed.isFinite() || speed <= 0f || abs(speed - 1f) < UNITY_EPSILON -> {
                    input.copyInto(output, 0, 0, inFrames * channels)
                    inFrames
                }
                else -> {
                    val n = (inFrames / speed).toInt().coerceAtLeast(0)
                    val last = inFrames - 1
                    for (f in 0 until n) {
                        val srcPos = f * speed
                        val i0 = srcPos.toInt().coerceIn(0, last)
                        val i1 = (i0 + 1).coerceAtMost(last)
                        val t = srcPos - i0
                        for (c in 0 until channels) {
                            val a = input[i0 * channels + c]
                            val b = input[i1 * channels + c]
                            output[f * channels + c] = a + (b - a) * t
                        }
                    }
                    n
                }
            }
        return outFrames
    }

    private const val UNITY_EPSILON = 1e-4f
}
