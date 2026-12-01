package com.github.libretube.shared.ui.controls

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What the user lets gestures do. */
interface GestureSettings {
    val doubleTapSeeks: Boolean
    val swipesChangeLevels: Boolean
    val swipesChangeFullscreen: Boolean
    val pinches: Boolean
    val longPressFastForwards: Boolean
    val isLandscape: Boolean
}

interface VideoGestureHost {
    fun togglePlaying()

    fun seek(forward: Boolean)

    fun toggleFullscreen()

    /** Whether the video fills the screen, though parts of it are cut off. */
    fun zoom(fills: Boolean)

    fun fastForward(isOn: Boolean)
}

/** What gestures on the video do. */
class VideoGestures(
    private val controller: VideoControlsController,
    private val feedback: GestureFeedback,
    private val settings: GestureSettings,
    private val host: VideoGestureHost,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    val fullscreen = FullscreenSwipe(controller, host::toggleFullscreen)

    private var lastDoubleTap: TimeMark? = null
    private var isSwiping = false
    private var isPressed = false

    /** @return whether a gesture may begin there */
    fun begin(position: Offset, size: IntSize): Boolean {
        // the bars of the system are pulled in from there
        val isAtTop = position.y < size.height * TOP_PART && settings.isLandscape
        if (controller.isLocked && !isAtTop) controller.show()
        return controller.isEnabled && !controller.isLocked && !isAtTop
    }

    fun tap(position: Offset, size: IntSize) {
        // tapping on goes on seeking after a double tap
        val last = lastDoubleTap
        if (last != null && last.elapsedNow() < REPEAT_MILLIS.milliseconds)
            doubleTap(position, size)
        else controller.toggle()
    }

    fun doubleTap(position: Offset, size: IntSize) {
        lastDoubleTap = time.markNow()
        when {
            position.x < size.width * LEFT_PART -> seek(forward = false)
            position.x > size.width * RIGHT_PART -> seek(forward = true)
            else -> host.togglePlaying()
        }
    }

    private fun seek(forward: Boolean) {
        if (!settings.doubleTapSeeks) return
        host.seek(forward)
        feedback.showSeek(forward)
    }

    /** @param up how far the finger went since the last time, in pixels */
    fun swipe(start: Offset, position: Offset, right: Float, up: Float, size: IntSize) {
        val isSmall = abs(position.y - start.y) <= MIN_DISTANCE
        val isHorizontal = abs(right) > abs(up)
        val isNone = isSmall || isHorizontal || isAtBorder(start, size)
        if (isNone && !isSwiping) return
        isSwiping = true
        val isFullscreen = controller.state.isFullscreen
        val isCenter = start.x in size.width * LEFT_PART..size.width * RIGHT_PART
        when {
            // swiping up works everywhere unless the video is in full screen
            isCenter || (!isFullscreen && up > 0) -> swipeFullscreen(position, up)
            !isFullscreen -> Unit
            !settings.swipesChangeLevels -> swipeFullscreen(position, up)
            else -> {
                if (controller.isShown) controller.hide()
                if (start.x < size.width * LEFT_PART) feedback.brightness.swipe(up)
                else feedback.volume.swipe(up)
            }
        }
    }

    private fun isAtBorder(start: Offset, size: IntSize) =
        start.x < BORDER ||
            start.y < BORDER ||
            start.x > size.width - BORDER ||
            start.y > size.height - BORDER

    private fun swipeFullscreen(position: Offset, up: Float) {
        if (settings.swipesChangeFullscreen) fullscreen.swipe(up, position.y)
    }

    fun longPress() {
        if (!settings.longPressFastForwards) return
        isPressed = true
        controller.update { copy(isFastForward = true) }
        host.fastForward(true)
    }

    fun pinch(scale: Float) {
        if (!settings.pinches) return
        if (scale < MAX_MINIMIZE) host.zoom(false)
        if (scale > MIN_ZOOM) host.zoom(true)
    }

    /** The fingers are gone, or something else took the gesture over. */
    fun end() {
        if (isSwiping) {
            isSwiping = false
            fullscreen.end()
            feedback.endSwipe()
        }
        if (isPressed) {
            isPressed = false
            controller.update { copy(isFastForward = false) }
            host.fastForward(false)
        }
    }

    private companion object {
        const val TOP_PART = 0.1f
        const val LEFT_PART = 0.35f
        const val RIGHT_PART = 0.65f
        const val MIN_DISTANCE = 30f
        const val BORDER = 90f
        const val REPEAT_MILLIS = 700L
        const val MAX_MINIMIZE = 0.8f
        const val MIN_ZOOM = 1.2f
    }
}
