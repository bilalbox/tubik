package com.github.libretube.shared.ui.miniplayer

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.open_player
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

private val MiniHeight = 54.dp
private const val MoveMillis = 250

/** From here on the mini player is seen. */
private const val MiniAppears = 0.8f

interface PlayerFrameHost {
    fun onMoved(progress: Float)

    fun onSettled(isMini: Boolean)

    /** The mini player was swiped away. */
    fun onClosed()
}

/**
 * The full player, which becomes the mini player. Only what can be seen exists, so that nothing
 * else is clicked or read out.
 *
 * @param bottom what the mini player must not cover
 */
@Composable
fun PlayerFrame(
    position: PlayerPosition,
    host: PlayerFrameHost,
    bottom: Dp,
    full: @Composable () -> Unit,
    mini: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Moves(position, host)
    var swiped by remember { mutableFloatStateOf(0f) }
    val showsFull by remember(position) { derivedStateOf { position.progress < 1f } }
    val showsMini by remember(position) { derivedStateOf { position.progress > 0f } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        Box(
            Modifier.frame(position, bottom).clipToBounds().graphicsLayer {
                alpha = (1 - swiped / size.height).coerceIn(0f, 1f)
            },
        ) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(Modifier.fillMaxSize()) {
                    if (showsFull) {
                        Box(
                            Modifier.wrapContentHeight(Alignment.Top, unbounded = true)
                                .requiredHeight(height)
                                .graphicsLayer { alpha = 1 - position.progress },
                        ) {
                            full()
                        }
                    }
                    if (showsMini) {
                        val travel = height - MiniHeight - bottom
                        Mini(position, host, travel, { swiped = it }, mini)
                    }
                }
            }
        }
    }
}

@Composable
private fun Moves(position: PlayerPosition, host: PlayerFrameHost) {
    val current by rememberUpdatedState(host)
    LaunchedEffect(position) { snapshotFlow { position.progress }.collect(current::onMoved) }
    LaunchedEffect(position, position.moves) {
        if (position.isHeld) return@LaunchedEffect
        val isMini = position.isMini
        val target = if (isMini) 1f else 0f
        animate(position.progress, target, animationSpec = tween(MoveMillis)) { value, _ ->
            position.progress = value
        }
        position.progress = target
        current.onSettled(isMini)
    }
}

private fun Modifier.frame(position: PlayerPosition, bottom: Dp) =
    layout { measurable, constraints ->
        val height = constraints.maxHeight
        val mini = MiniHeight.roundToPx()
        val top = (position.progress * (height - mini - bottom.roundToPx())).roundToInt()
        val shown = height - (position.progress * (height - mini)).roundToInt()
        val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, shown))
        layout(constraints.maxWidth, height) { placeable.place(0, top) }
    }

@Composable
private fun Mini(
    position: PlayerPosition,
    host: PlayerFrameHost,
    travel: Dp,
    onSwipe: (Float) -> Unit,
    content: @Composable () -> Unit,
) {
    val current by rememberUpdatedState(host)
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val place = remember { Place() }
    Box(
        Modifier.fillMaxWidth()
            .height(MiniHeight)
            .graphicsLayer {
                alpha = ((position.progress - MiniAppears) / (1 - MiniAppears)).coerceIn(0f, 1f)
            }
            .onPlaced { place.coordinates = it }
            .pointerInput(position, travel) {
                var swiped = 0f
                fun end(canClose: Boolean) {
                    val closes = canClose && swiped > size.height / 2
                    if (swiped == 0f) position.endDrag()
                    swiped = 0f
                    currentOnSwipe(0f)
                    if (closes) current.onClosed()
                }
                // the mini player moves along, so only the window tells how far the finger got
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
                        position.drag(down / travel.toPx())
                    }
                    currentOnSwipe(swiped)
                }
            }
            .clickable(onClickLabel = stringResource(Res.string.open_player)) {
                position.maximize()
            },
        Alignment.Center,
    ) {
        content()
    }
}

private class Place {
    var coordinates: LayoutCoordinates? = null

    fun inRoot(offset: Offset): Float =
        coordinates?.takeIf { it.isAttached }?.localToRoot(offset)?.y ?: offset.y
}
