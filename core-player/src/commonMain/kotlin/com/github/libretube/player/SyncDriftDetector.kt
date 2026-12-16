package com.github.libretube.player

import kotlin.math.abs
import kotlin.math.sign

/**
 * Plan 048 step 8, observation only: flags a persistent A/V offset from about one observation per
 * second. Nothing acts on the flag; recovery stays disabled until devices show residual drift that
 * prevention did not remove and a safe platform mechanism exists.
 *
 * Offsets use the plan's sign: positive means audio leads video. A flag needs [consecutive]
 * same-sign observations beyond [thresholdMs]; it clears only once the offset falls below
 * [resetBelowMs] (hysteresis). After a [Disturbance] the next [settleObservations] valid
 * observations are ignored and any flag or streak is dropped: the clocks are re-established.
 * Observations from another stream generation, or without a valid offset, count as disturbances.
 */
class SyncDriftDetector(
    private val thresholdMs: Long = DEFAULT_THRESHOLD_MS,
    private val consecutive: Int = DEFAULT_CONSECUTIVE,
    private val resetBelowMs: Long = DEFAULT_RESET_BELOW_MS,
    private val settleObservations: Int = DEFAULT_SETTLE_OBSERVATIONS,
) {
    /** Events after which offsets are not trusted until playback is stable again. */
    enum class Disturbance {
        STARTUP,
        PAUSE,
        SEEK,
        REBUFFER,
        INTENTIONAL_SKIP,
        GENERATION_CHANGE,
        ROUTE_CHANGE,
        INVALID_CLOCK,
    }

    init {
        require(consecutive > 0 && resetBelowMs in 0L until thresholdMs) { "invalid limits" }
    }

    private var generation: Long? = null
    private var settling = settleObservations
    private var streak = 0
    private var streakSign = 0

    /** Whether a persistent offset is currently flagged. */
    var isFlagged: Boolean = false
        private set

    /** +1 when the flagged offset is audio leading, -1 when lagging, 0 when not flagged. */
    var flaggedSign: Int = 0
        private set

    /** The most recent disturbance, for diagnostics; null before the first one. */
    var lastDisturbance: Disturbance? = null
        private set

    fun disturb(kind: Disturbance) {
        lastDisturbance = kind
        settling = settleObservations
        streak = 0
        streakSign = 0
        isFlagged = false
        flaggedSign = 0
    }

    /**
     * Feeds one observation: [offsetMs] (null when no valid estimate) measured in stream
     * [streamGeneration]. Returns [isFlagged] afterwards.
     */
    fun observe(offsetMs: Long?, streamGeneration: Long): Boolean {
        when {
            offsetMs == null -> disturb(Disturbance.INVALID_CLOCK)
            generation != streamGeneration -> {
                generation = streamGeneration
                disturb(Disturbance.GENERATION_CHANGE)
            }
            settling > 0 -> settling--
            else -> update(offsetMs)
        }
        return isFlagged
    }

    private fun update(offsetMs: Long) {
        val magnitude = abs(offsetMs)
        val sign = offsetMs.sign
        if (isFlagged) {
            if (magnitude < resetBelowMs) {
                isFlagged = false
                flaggedSign = 0
                streak = 0
                streakSign = 0
            }
            return
        }
        if (magnitude > thresholdMs) {
            streak = if (sign == streakSign) streak + 1 else 1
            streakSign = sign
            if (streak >= consecutive) {
                isFlagged = true
                flaggedSign = sign
            }
        } else {
            streak = 0
            streakSign = 0
        }
    }

    companion object {
        const val DEFAULT_THRESHOLD_MS = 250L
        const val DEFAULT_CONSECUTIVE = 3
        const val DEFAULT_RESET_BELOW_MS = 80L
        const val DEFAULT_SETTLE_OBSERVATIONS = 2
    }
}
