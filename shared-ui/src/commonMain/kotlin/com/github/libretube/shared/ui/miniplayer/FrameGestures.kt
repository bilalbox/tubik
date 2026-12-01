package com.github.libretube.shared.ui.miniplayer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import kotlin.math.abs

/** The mini player is opened by dragging it up, and closed by swiping it down. */
internal fun Modifier.swipes(
    place: Place,
    position: PlayerPosition,
    bottom: Dp,
    onSwipe: (Float) -> Unit,
    onClose: () -> Unit,
) =
    onPlaced(place::update).pointerInput(position, bottom) {
        var swiped = 0f
        fun end(canClose: Boolean) {
            val closes = canClose && swiped > size.height / 2
            if (swiped == 0f) position.endDrag()
            swiped = 0f
            onSwipe(0f)
            if (closes) onClose()
        }
        var last = 0f
        detectVerticalDragGestures(
            onDragStart = { last = place.inRoot(it) },
            onDragEnd = { end(canClose = true) },
            onDragCancel = { end(canClose = false) },
        ) { change, _ ->
            val now = place.inRoot(change.position)
            val down = now - last
            last = now
            if (position.progress == 1f && swiped + down > 0) {
                swiped += down
            } else {
                swiped = 0f
                position.drag(down / place.travel(MiniHeight.toPx(), bottom.toPx()))
            }
            onSwipe(swiped)
        }
    }

/**
 * The full player is minimized by dragging its picture down. That is taken from what is inside of
 * the picture, which has gestures of its own.
 */
internal fun Modifier.dragsDown(
    place: Place,
    position: PlayerPosition,
    bottom: Dp,
    isOn: () -> Boolean,
) =
    onPlaced(place::update).pointerInput(position, bottom) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
            if (!isOn() || !awaitDragDown(down, place)) return@awaitEachGesture
            val travel = place.travel(MiniHeight.toPx(), bottom.toPx())
            var last: Float? = null
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.find { it.id == down.id }
                    event.changes.forEach { it.consume() }
                    if (change != null) {
                        val now = place.inRoot(change.position)
                        position.drag((now - (last ?: now)) / travel)
                        last = now
                    }
                } while (change?.pressed == true)
            } finally {
                position.endDrag()
            }
        }
    }

/** @return whether the finger moved down, and not elsewhere or with another one */
private suspend fun AwaitPointerEventScope.awaitDragDown(
    down: PointerInputChange,
    place: Place,
): Boolean {
    val start = place.inRoot(down.position)
    var isDown: Boolean? = null
    while (isDown == null) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.singleOrNull()
        if (change == null || !change.pressed) return false
        val distance = place.inRoot(change.position) - start
        val aside = abs(change.position.x - down.position.x)
        val slop = viewConfiguration.touchSlop
        if (distance > slop) {
            change.consume()
            isDown = true
        } else if (distance < -slop || aside > slop) {
            isDown = false
        }
    }
    return isDown
}
