package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Detects [gestures], though not on the buttons on top. Movements are never claimed: what the video
 * is in may take them over, e.g. to minimize the player.
 */
internal fun Modifier.videoGestures(gestures: VideoGestures): Modifier =
    pointerInput(gestures) {
        try {
            coroutineScope {
                val taps = Taps(this, gestures)
                awaitEachGesture {
                    try {
                        detect(gestures, taps)
                    } finally {
                        // also if something else takes the gesture over
                        gestures.end()
                    }
                }
            }
        } finally {
            gestures.end()
        }
    }

private suspend fun AwaitPointerEventScope.detect(gestures: VideoGestures, taps: Taps) {
    val down = awaitFirstDown()
    if (!gestures.begin(down.position, size)) return
    val isSecond = taps.begin(down)
    val press = Press(down.position)
    try {
        withTimeout(viewConfiguration.longPressTimeoutMillis) {
            while (press.isStill) follow(press, gestures)
        }
    } catch (_: PointerEventTimeoutCancellationException) {
        taps.cancel()
        press.isLong = true
        gestures.longPress()
    }
    // what is neither a tap nor a long press goes on until the fingers are gone
    while (!press.isOver) follow(press, gestures)
    when {
        press.isTaken || press.isLong || press.isMoved -> taps.cancel()
        press.isPinched -> {
            taps.cancel()
            gestures.pinch(press.zoom)
        }
        else -> taps.end(press.start, size, isSecond, viewConfiguration.doubleTapTimeoutMillis)
    }
}

private class Press(val start: Offset) {
    var isMoved = false
    var isPinched = false
    var isLong = false
    var isOver = false
    var isTaken = false
    var zoom = 1f

    val isStill
        get() = !isMoved && !isPinched && !isOver
}

/** @return whether the gesture goes on */
private suspend fun AwaitPointerEventScope.follow(press: Press, gestures: VideoGestures): Boolean {
    val event = awaitPointerEvent()
    val change = event.changes.first()
    press.isTaken = press.isTaken || event.changes.any { it.isConsumed }
    press.isOver = press.isTaken || event.changes.none { it.pressed }
    if (press.isOver) return false
    if (event.changes.count { it.pressed } > 1) pinch(press, event, gestures)
    else if (!press.isPinched && !press.isLong) move(press, change, gestures)
    return true
}

private fun pinch(press: Press, event: PointerEvent, gestures: VideoGestures) {
    // it ends any other gesture
    if (!press.isPinched && press.isMoved) gestures.end()
    press.isMoved = false
    press.isPinched = !press.isLong
    press.zoom *= event.calculateZoom()
}

private fun AwaitPointerEventScope.move(
    press: Press,
    change: PointerInputChange,
    gestures: VideoGestures,
) {
    val slop = viewConfiguration.touchSlop
    if ((change.position - press.start).getDistance() > slop) press.isMoved = true
    if (!press.isMoved) return
    val delta = change.position - change.previousPosition
    gestures.swipe(press.start, change.position, delta.x, -delta.y, size)
}

/** Tells double taps from single ones, for which it has to wait. */
private class Taps(private val scope: CoroutineScope, private val gestures: VideoGestures) {
    private var waiting: Job? = null
    private var last: Offset? = null

    /** @return whether this may become the second tap of a double tap */
    fun begin(down: PointerInputChange): Boolean {
        val previous = last.takeIf { waiting?.isActive == true }
        val isSecond = previous != null && (down.position - previous).getDistance() < MAX_DISTANCE
        if (isSecond) waiting?.cancel()
        return isSecond
    }

    fun cancel() {
        last = null
    }

    fun end(
        position: Offset,
        size: IntSize,
        isSecond: Boolean,
        timeout: Long,
    ) {
        if (isSecond) {
            last = null
            gestures.doubleTap(position, size)
        } else {
            last = position
            waiting = scope.launch {
                delay(timeout)
                gestures.tap(position, size)
            }
        }
    }

    private companion object {
        const val MAX_DISTANCE = 300f
    }
}
