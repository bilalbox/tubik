package com.github.libretube.player

/**
 * Duration accounting for one continuous stream generation at constant rates, before any time
 * stretching. One frame is one sample across all channels.
 *
 * Output owed for accepted source frames is converted cumulatively (`floor(total × out / in)`),
 * never per buffer, so chunk boundaries cannot add or lose a frame. A rate change or a seek ends
 * the generation: start a new account with the new rates.
 */
class FrameAccount(val inputRate: Int, val outputRate: Int) {
    init {
        require(inputRate > 0 && outputRate > 0) { "rates must be positive" }
    }

    /** Source frames accepted in this generation; a retried buffer counts once. */
    var sourceFrames: Long = 0L
        private set

    /** Output frames produced or delivered in this generation, silence included. */
    var outputFrames: Long = 0L
        private set

    /** Output frames that [sourceFrames] represent at [outputRate]. */
    val expectedOutputFrames: Long
        get() = convertFrames(sourceFrames, inputRate, outputRate)

    /** Accepted media not yet represented by output: buffering, lookahead or lost work. */
    val owedOutputFrames: Long
        get() = (expectedOutputFrames - outputFrames).coerceAtLeast(0L)

    /** Records accepted source frames; returns the output frames they add at [outputRate]. */
    fun addSource(frames: Long): Long {
        require(frames >= 0L) { "frames must not be negative" }
        val before = expectedOutputFrames
        sourceFrames += frames
        return expectedOutputFrames - before
    }

    fun addOutput(frames: Long) {
        require(frames >= 0L) { "frames must not be negative" }
        outputFrames += frames
    }

    fun reset() {
        sourceFrames = 0L
        outputFrames = 0L
    }

    companion object {
        /** `floor(frames × toRate / fromRate)` in Long arithmetic. */
        fun convertFrames(frames: Long, fromRate: Int, toRate: Int): Long =
            if (fromRate == toRate) frames else (frames * toRate).floorDiv(fromRate.toLong())
    }
}
