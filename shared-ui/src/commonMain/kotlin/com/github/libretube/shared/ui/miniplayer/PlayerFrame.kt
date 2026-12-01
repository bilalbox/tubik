package com.github.libretube.shared.ui.miniplayer

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.open_player
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

private const val MoveMillis = 250
private const val MaxFullProgress = 0.99f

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
 * @param picture what is in front of both, if it is a video
 */
@Composable
fun PlayerFrame(
    position: PlayerPosition,
    host: PlayerFrameHost,
    bottom: Dp,
    full: @Composable () -> Unit,
    mini: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    picture: PlayerPicture? = null,
) {
    Moves(position, host)
    var swiped by remember { mutableFloatStateOf(0f) }
    val showsFull by remember(position) { derivedStateOf { position.progress < 1f } }
    val showsMini by remember(position) { derivedStateOf { position.progress > 0f } }
    val fills = picture?.fills == true
    Box(modifier.fillMaxSize()) {
        if (fills) {
            Surface(Modifier.fillMaxSize(), color = Color.Black) {}
        } else {
            Surface(
                Modifier.placed(bottom, { swiped }) { it.frame(position.progress) }
                    .clipToBounds()
                    .fades { swiped },
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                if (showsFull) Full(position, full)
            }
        }
        // always here, whatever is around it
        if (picture != null) Picture(position, picture, bottom) { swiped }
        if (showsMini && !fills) Mini(position, host, bottom, { swiped }, { swiped = it }, mini)
    }
}

private fun Modifier.fades(swiped: () -> Float) = graphicsLayer {
    alpha = (1 - swiped() / MiniHeight.toPx()).coerceIn(0f, 1f)
}

/** Laid out in all of the room there is, so that it isn't squeezed while it moves. */
@Composable
private fun Full(position: PlayerPosition, content: @Composable () -> Unit) {
    Box(
        Modifier.layout { measurable, constraints ->
                val shown = constraints.maxHeight
                // the frame's height is between that of the window and that of the mini player
                val progress = position.progress.coerceAtMost(MaxFullProgress)
                val mini = MiniHeight.roundToPx()
                val height = ((shown - progress * mini) / (1 - progress)).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                layout(constraints.maxWidth, shown) { placeable.place(0, 0) }
            }
            .graphicsLayer { alpha = 1 - position.progress },
    ) {
        content()
    }
}

@Composable
private fun Picture(
    position: PlayerPosition,
    picture: PlayerPicture,
    bottom: Dp,
    swiped: () -> Float,
) {
    val current by rememberUpdatedState(picture)
    val place = remember { Place() }
    Box(
        Modifier.placed(bottom, swiped) {
                it.picture(
                    position.progress,
                    current.widthFraction,
                    current.top.roundToPx(),
                    current.fills,
                )
            }
            .dragsDown(place, position, bottom) { !current.fills },
    ) {
        picture.content()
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

/** In the window, and not only drawn there, as a surface has to be there as well. */
private fun Modifier.placed(
    bottom: Dp,
    swiped: () -> Float,
    where: Density.(FrameGeometry) -> IntRect,
) = layout { measurable, constraints ->
    val bounds = where(geometry(IntSize(constraints.maxWidth, constraints.maxHeight), bottom))
    val placeable = measurable.measure(Constraints.fixed(bounds.width, bounds.height))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(bounds.left, bounds.top + swiped().roundToInt())
    }
}

internal fun Density.geometry(window: IntSize, bottom: Dp) =
    FrameGeometry(
        window.width,
        window.height,
        MiniHeight.roundToPx(),
        MiniPictureWidth.roundToPx(),
        bottom.roundToPx(),
    )

@Composable
private fun Mini(
    position: PlayerPosition,
    host: PlayerFrameHost,
    bottom: Dp,
    swiped: () -> Float,
    onSwipe: (Float) -> Unit,
    content: @Composable () -> Unit,
) {
    val current by rememberUpdatedState(host)
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val place = remember { Place() }
    Box(
        Modifier.placed(bottom, swiped) { it.mini(position.progress) }
            .graphicsLayer {
                val appeared = (position.progress - MiniAppears) / (1 - MiniAppears)
                alpha = appeared.coerceIn(0f, 1f)
            }
            .fades(swiped)
            .swipes(place, position, bottom, { currentOnSwipe(it) }) { current.onClosed() }
            .clickable(onClickLabel = stringResource(Res.string.open_player)) {
                position.maximize()
            },
        Alignment.Center,
    ) {
        content()
    }
}
