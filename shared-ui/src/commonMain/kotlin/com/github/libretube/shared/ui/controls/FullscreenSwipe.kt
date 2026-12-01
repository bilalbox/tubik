package com.github.libretube.shared.ui.controls

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/** Enters full screen by swiping up and leaves it by swiping down. The video grows or shrinks. */
class FullscreenSwipe(
    private val controller: VideoControlsController,
    private val toggle: () -> Unit,
) {
    /** In pixels, how far to swipe. */
    var threshold = DEFAULT_THRESHOLD

    /** How large the video is meanwhile. */
    var scale by mutableFloatStateOf(1f)
        private set

    private var start: Float? = null
    private var direction = 0

    /** Whether swiping on has no effect, as it was the wrong direction or is done. */
    private var isOver = false

    fun swipe(up: Float, y: Float) {
        val begin = start
        if (begin == null) {
            start = y
            direction = if (up > 0) 1 else -1
            isOver = (direction > 0) == controller.state.isFullscreen
            if (!isOver) controller.hide()
        } else if (!isOver) {
            val distance = ((begin - y) * direction).coerceAtLeast(0f)
            if (distance >= threshold) {
                isOver = true
                toggle()
            } else {
                scale = 1f + direction * distance / threshold * MAX_DIFFERENCE
            }
        }
    }

    fun end() {
        start = null
        scale = 1f
    }

    private companion object {
        const val MAX_DIFFERENCE = 0.12f
        const val DEFAULT_THRESHOLD = 150f
    }
}
