package com.github.libretube.desktop.player

import kotlin.math.abs

/** Post-DSP duration change. Stateful implementations must drop buffered audio on [reset]. */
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

    /** Drops any buffered audio and resets pitch-tracking state. */
    fun reset() = Unit
}

/**
 * Pure-Kotlin pitch-preserving time stretcher based on Sonic's PSOLA/WSOLA algorithm (matching
 * Android Media3's `SonicAudioProcessor`). Preserves natural voice pitch across speed changes.
 */
class SonicTimeStretcher(private val sampleRate: Int = DEFAULT_SAMPLE_RATE) : TimeStretcher {
    private val minPeriod = (sampleRate / MAX_PITCH_HZ).coerceAtLeast(1)
    private val maxPeriod = (sampleRate / MIN_PITCH_HZ).coerceAtLeast(minPeriod + 1)
    private val maxRequired = 2 * maxPeriod

    private var currentChannels = 0
    private var inputBuffer = FloatArray(0)
    private var inputFrameCount = 0
    private var outputBuffer = FloatArray(0)
    private var outputFrameCount = 0
    private val downSampleBuffer = FloatArray(maxRequired)
    private var remainingInputToCopy = 0
    private var prevPeriod = 0
    private var prevMinDiff = 0f
    private var lastSpeed = 1f

    override fun process(
        input: FloatArray,
        inFrames: Int,
        channels: Int,
        speed: Float,
        output: FloatArray,
    ): Int {
        if (inFrames <= 0 || channels <= 0) return 0
        val outCapacity = output.size / channels
        return if (!speed.isFinite() || speed <= 0f || abs(speed - 1f) < UNITY_EPSILON) {
            reset()
            val copyFrames = minOf(inFrames, outCapacity)
            input.copyInto(output, 0, 0, copyFrames * channels)
            copyFrames
        } else {
            if (channels != currentChannels) {
                reset()
                currentChannels = channels
            }
            if (abs(speed - lastSpeed) >= UNITY_EPSILON) {
                remainingInputToCopy = 0
                lastSpeed = speed
            }
            appendInput(input, inFrames)
            changeSpeed(speed)
            drainOutput(output, outCapacity)
        }
    }

    override fun reset() {
        inputFrameCount = 0
        outputFrameCount = 0
        remainingInputToCopy = 0
        prevPeriod = 0
        prevMinDiff = 0f
        lastSpeed = 1f
    }

    private fun appendInput(input: FloatArray, frames: Int) {
        val needed = (inputFrameCount + frames) * currentChannels
        inputBuffer = ensureCapacity(inputBuffer, needed)
        input.copyInto(inputBuffer, inputFrameCount * currentChannels, 0, frames * currentChannels)
        inputFrameCount += frames
    }

    private fun drainOutput(output: FloatArray, outCapacity: Int): Int {
        val toCopy = minOf(outputFrameCount, outCapacity)
        if (toCopy > 0) {
            val samples = toCopy * currentChannels
            outputBuffer.copyInto(output, 0, 0, samples)
            val remaining = (outputFrameCount - toCopy) * currentChannels
            if (remaining > 0) {
                outputBuffer.copyInto(outputBuffer, 0, samples, samples + remaining)
            }
            outputFrameCount -= toCopy
        }
        return toCopy
    }

    private fun changeSpeed(speed: Float) {
        if (inputFrameCount < maxRequired) return
        var position = 0
        while (position + maxRequired <= inputFrameCount) {
            if (remainingInputToCopy > 0) {
                position += copyInputToOutput(position)
            } else {
                val period = findPitchPeriod(position)
                position +=
                    if (speed > 1f) {
                        period + skipPitchPeriod(position, speed, period)
                    } else {
                        insertPitchPeriod(position, speed, period)
                    }
            }
        }
        val remainingFrames = inputFrameCount - position
        if (remainingFrames > 0) {
            inputBuffer.copyInto(
                inputBuffer,
                0,
                position * currentChannels,
                inputFrameCount * currentChannels,
            )
        }
        inputFrameCount = remainingFrames
    }

    private fun copyInputToOutput(position: Int): Int {
        val amount = minOf(remainingInputToCopy, maxRequired)
        outputBuffer = ensureCapacity(outputBuffer, (outputFrameCount + amount) * currentChannels)
        val srcStart = position * currentChannels
        val count = amount * currentChannels
        inputBuffer.copyInto(
            outputBuffer,
            outputFrameCount * currentChannels,
            srcStart,
            srcStart + count,
        )
        outputFrameCount += amount
        remainingInputToCopy -= amount
        return amount
    }

    private fun findPitchPeriod(position: Int): Int {
        val skip = (sampleRate / AMDF_FREQ).coerceAtLeast(1)
        val match =
            if (skip == 1) {
                downsampleMono(position, 1)
                findPitchPeriodInRange(downSampleBuffer, minPeriod, maxPeriod)
            } else {
                downsampleMono(position, skip)
                val coarse =
                    findPitchPeriodInRange(downSampleBuffer, minPeriod / skip, maxPeriod / skip)
                val fineMin =
                    (coarse.period * skip - REFINE_WINDOW_MULTIPLIER * skip).coerceAtLeast(
                        minPeriod,
                    )
                val fineMax =
                    (coarse.period * skip + REFINE_WINDOW_MULTIPLIER * skip).coerceAtMost(maxPeriod)
                downsampleMono(position, 1)
                findPitchPeriodInRange(downSampleBuffer, fineMin, fineMax)
            }
        val retPeriod =
            if (previousPeriodMatches(prevPeriod, prevMinDiff, match)) prevPeriod else match.period
        prevMinDiff = match.minDiff
        prevPeriod = match.period
        return retPeriod
    }

    private fun downsampleMono(position: Int, skip: Int) {
        val numSamples = maxRequired / skip
        val divisor = (skip * currentChannels).toFloat()
        var srcFrame = position
        for (i in 0 until numSamples) {
            var sum = 0f
            for (j in 0 until skip) {
                val base = (srcFrame + j) * currentChannels
                for (c in 0 until currentChannels) {
                    sum += inputBuffer[base + c]
                }
            }
            downSampleBuffer[i] = sum / divisor
            srcFrame += skip
        }
    }

    private fun skipPitchPeriod(position: Int, speed: Float, period: Int): Int {
        val newFrames =
            if (speed >= DOUBLE_SPEED) {
                (period / (speed - 1f)).toInt().coerceAtLeast(1)
            } else {
                remainingInputToCopy = (period * (DOUBLE_SPEED - speed) / (speed - 1f)).toInt()
                period
            }
        outputBuffer =
            ensureCapacity(outputBuffer, (outputFrameCount + newFrames) * currentChannels)
        overlapAdd(newFrames, outputFrameCount, position, position + period)
        outputFrameCount += newFrames
        return newFrames
    }

    private fun insertPitchPeriod(position: Int, speed: Float, period: Int): Int {
        val newFrames =
            if (speed < HALF_SPEED) {
                (period * speed / (1f - speed)).toInt().coerceAtLeast(1)
            } else {
                remainingInputToCopy = (period * (DOUBLE_SPEED * speed - 1f) / (1f - speed)).toInt()
                period
            }
        val totalNew = period + newFrames
        outputBuffer = ensureCapacity(outputBuffer, (outputFrameCount + totalNew) * currentChannels)
        val srcStart = position * currentChannels
        val periodSamples = period * currentChannels
        inputBuffer.copyInto(
            outputBuffer,
            outputFrameCount * currentChannels,
            srcStart,
            srcStart + periodSamples,
        )
        overlapAdd(newFrames, outputFrameCount + period, position + period, position)
        outputFrameCount += period + newFrames
        return newFrames
    }

    private fun overlapAdd(numFrames: Int, outPos: Int, rampDownPos: Int, rampUpPos: Int) {
        for (i in 0 until numFrames) {
            val weightUp = i.toFloat() / numFrames
            val weightDown = 1f - weightUp
            val outBase = (outPos + i) * currentChannels
            val downBase = (rampDownPos + i) * currentChannels
            val upBase = (rampUpPos + i) * currentChannels
            for (c in 0 until currentChannels) {
                outputBuffer[outBase + c] =
                    inputBuffer[downBase + c] * weightDown + inputBuffer[upBase + c] * weightUp
            }
        }
    }

    private companion object {
        const val DEFAULT_SAMPLE_RATE = 48_000
        const val MIN_PITCH_HZ = 65
        const val MAX_PITCH_HZ = 400
        const val AMDF_FREQ = 4_000
        const val REFINE_WINDOW_MULTIPLIER = 4
        const val HALF_SPEED = 0.5f
        const val DOUBLE_SPEED = 2.0f
        const val UNITY_EPSILON = 1e-4f
    }
}

private data class PeriodMatch(val period: Int, val minDiff: Float, val maxDiff: Float)

private fun previousPeriodMatches(
    prevPeriod: Int,
    prevMinDiff: Float,
    match: PeriodMatch,
): Boolean =
    match.minDiff > 0f &&
        prevPeriod > 0 &&
        match.maxDiff <= match.minDiff * OctaveMaxDiffFactor &&
        match.minDiff * OctavePrevMinNum > prevMinDiff * OctavePrevMinDen

private fun findPitchPeriodInRange(samples: FloatArray, minP: Int, maxP: Int): PeriodMatch {
    val safeMin = minP.coerceAtLeast(1)
    val safeMax = maxP.coerceAtLeast(safeMin)
    var bestPeriod = safeMin
    var minDiff = Float.MAX_VALUE
    var maxDiff = 0f
    for (period in safeMin..safeMax) {
        var diff = 0f
        for (i in 0 until period) {
            diff += abs(samples[i] - samples[i + period])
        }
        val normDiff = diff / period
        if (normDiff < minDiff) {
            minDiff = normDiff
            bestPeriod = period
        }
        if (normDiff > maxDiff) {
            maxDiff = normDiff
        }
    }
    return PeriodMatch(bestPeriod, minDiff, maxDiff)
}

private fun ensureCapacity(buffer: FloatArray, needed: Int): FloatArray {
    if (needed <= buffer.size) return buffer
    var nextSize = if (buffer.isEmpty()) needed else buffer.size * BufferGrowthFactor
    if (nextSize < needed) nextSize = needed
    return buffer.copyOf(nextSize)
}

private const val OctaveMaxDiffFactor = 3f
private const val OctavePrevMinNum = 2f
private const val OctavePrevMinDen = 3f
private const val BufferGrowthFactor = 2
