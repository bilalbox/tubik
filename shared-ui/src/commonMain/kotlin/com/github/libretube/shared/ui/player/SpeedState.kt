package com.github.libretube.shared.ui.player

import com.github.libretube.domain.PlaybackPolicy
import kotlin.math.roundToInt

/**
 * @property effective what is played
 * @property removesMusic whether Music Removal limits the speed of the current video
 */
data class SpeedState(val effective: Float = 1f, val removesMusic: Boolean = false) {
    /** The fastest speed that is offered. */
    val max: Float
        get() = PlaybackPolicy.clampPlaybackSpeed(MaxSpeed, removesMusic)

    val suggestions: List<Float>
        get() = Suggestions.filter { it <= max }

    /** The slider positions between its ends. */
    val steps: Int
        get() = ((max - MinSpeed) / SpeedStep).toInt() - 1

    companion object {
        const val MinSpeed = 0.25f
        private const val MaxSpeed = 4f
        private const val SpeedStep = 0.25f
        private val Suggestions = listOf(0.5f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    }
}

/** "1.25x" or "2x". */
fun formatSpeed(speed: Float): String = "${trimmed(speed)}x"

private fun trimmed(value: Float): String {
    val rounded = (value * TwoDigits).roundToInt() / TwoDigits
    return rounded.toString().removeSuffix(".0")
}

private const val TwoDigits = 100f
