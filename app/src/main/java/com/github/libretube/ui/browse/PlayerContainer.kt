package com.github.libretube.ui.browse

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * Moves the view with the player above the tabs while it is minimized.
 *
 * @property container must be in the layout from the start, so that a player can be restored into
 *   it
 */
class PlayerContainer(private val container: View) {
    private var clearance = 0f
    private var position by mutableFloatStateOf(1f)

    /** @param pixels the height of what the mini player must not cover */
    fun setClearance(pixels: Float) {
        clearance = pixels
        update()
    }

    /** @param progress 0 if the player is maximized, 1 if it is minimized or there is none */
    fun setProgress(progress: Float) {
        position = progress
        update()
    }

    /** How much of the tabs' height they are moved down. */
    fun barShift(): Float = 1f - position

    private fun update() {
        container.translationY = -clearance * ((position - START) / (1 - START)).coerceIn(0f, 1f)
    }

    private companion object {
        /** Before that, the player still covers most of the window. */
        const val START = 0.35f
    }
}
