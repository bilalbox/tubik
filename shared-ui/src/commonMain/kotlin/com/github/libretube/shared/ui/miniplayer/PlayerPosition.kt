package com.github.libretube.shared.ui.miniplayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Where the player is between its full and its mini size. [PlayerFrame] moves it. */
class PlayerPosition {
    /** 0 if the player has its full size, 1 if it has its mini size. */
    var progress by mutableFloatStateOf(1f)
        internal set

    /** The size it has or is moving to, unless the user holds it in between. */
    var isMini by mutableStateOf(true)
        private set

    internal var isHeld by mutableStateOf(false)
        private set

    /** Counts the moves, as it may be asked to move to where it already goes. */
    internal var moves by mutableIntStateOf(0)
        private set

    fun maximize() = moveTo(mini = false)

    fun minimize() = moveTo(mini = true)

    /** Without moving there. */
    fun place(mini: Boolean) {
        progress = if (mini) 1f else 0f
        moveTo(mini)
    }

    /** Follows the predictive Back gesture or a finger, until it is told where to go. */
    fun hold(progress: Float) {
        isHeld = true
        moves++
        this.progress = progress.coerceIn(0f, 1f)
    }

    /** @param change of the progress, of which not all is needed to open the player */
    fun drag(change: Float) = hold((progress + change).coerceIn(MIN_DRAGGED, 1f))

    /** A short way is enough, whichever the direction. */
    fun endDrag() = moveTo(progress > if (isMini) OPENING_PROGRESS else MINIMIZING_PROGRESS)

    private fun moveTo(mini: Boolean) {
        isMini = mini
        isHeld = false
        moves++
    }

    private companion object {
        const val OPENING_PROGRESS = 0.8f
        const val MINIMIZING_PROGRESS = 0.2f

        /** At 0 the mini player isn't shown, and the finger is on it. */
        const val MIN_DRAGGED = 0.01f
    }
}
