package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.browse.formatDuration

private const val MillisPerSecond = 1000L
private const val PreviewStep = 5 * MillisPerSecond
private val BarHeight = 2.dp
private val ChapterGap = 4.dp
private val PreviewWidth = 140.dp
private val LimitAbove = (-70).dp
private val LimitBelow = 200.dp
private const val PreviewRatio = 16f / 9f

/** Only dragging seeks, a tap doesn't. Letting go far above or below doesn't either. */
@Composable
internal fun TimeBar(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val controller = ui.controller
    val state = controller.state
    val current by rememberUpdatedState(ui)
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val dragged = controller.drag.position
        if (dragged != null) {
            Preview(dragged, ui, previewOffset(dragged, state.durationMillis, maxWidth.value))
        }
        val played = MaterialTheme.colorScheme.secondary
        val marked = MaterialTheme.colorScheme.onSecondary
        Canvas(
            Modifier.fillMaxWidth()
                .height(32.dp)
                .semantics {
                    val duration = state.durationMillis.toFloat().coerceAtLeast(1f)
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(state.positionMillis.toFloat(), 0f..duration)
                    setProgress {
                        controller.startOrMoveDrag(it.toLong())
                        controller.endDrag(accept = true, ui.host::seekTo)
                        true
                    }
                }
                .pointerInput(Unit) {
                    val above = LimitAbove.toPx()
                    val below = LimitBelow.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var last = down.position
                        fun move(to: Offset) {
                            last = to
                            val duration = current.controller.state.durationMillis
                            current.controller.startOrMoveDrag(
                                (to.x / size.width * duration).toLong(),
                            )
                        }
                        val start =
                            awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                change.consume()
                                move(change.position)
                            }
                        if (start != null) {
                            val ended =
                                drag(start.id) {
                                    it.consume()
                                    move(it.position)
                                }
                            val accept = ended && last.y in above..below
                            current.controller.endDrag(accept, current.host::seekTo)
                        }
                    }
                },
        ) {
            val position = dragged ?: state.positionMillis
            drawBar(state, position, played, marked, isDragged = dragged != null)
        }
    }
}

/** Centers the preview on the position, but keeps it within the bar. */
private fun previewOffset(position: Long, duration: Long, width: Float): Float {
    val center = if (duration > 0) width * position / duration else 0f
    val last = (width - PreviewWidth.value).coerceAtLeast(0f)
    return (center - PreviewWidth.value / 2).coerceIn(0f, last)
}

private fun DrawScope.drawBar(
    state: VideoControlsState,
    position: Long,
    played: Color,
    marked: Color,
    isDragged: Boolean,
) {
    val duration = state.durationMillis
    val top = (size.height - BarHeight.toPx()) / 2
    fun x(millis: Long) =
        if (duration > 0) (millis.toFloat() / duration * size.width).coerceIn(0f, size.width)
        else 0f
    fun bar(from: Float, to: Float, color: Color) =
        drawRect(color, Offset(from, top), Size((to - from).coerceAtLeast(0f), BarHeight.toPx()))

    // the first chapter starts with the video
    val starts = state.marks.chapters.filter { it > 0 }.map(::x)
    val gap = ChapterGap.toPx() / 2
    val edges = listOf(0f) + starts.flatMap { listOf(it - gap, it + gap) } + size.width
    for ((from, to) in edges.chunked(2).map { it.first() to it.last() }) {
        bar(from, to, Color.White.copy(alpha = 0.33f))
        bar(from, minOf(to, x(position)), played)
        state.marks.segments.forEach {
            bar(maxOf(from, x(it.first)), minOf(to, x(it.last)), marked)
        }
    }
    val radius = if (isDragged) 8.dp else 6.dp
    drawCircle(played, radius.toPx(), Offset(x(position), size.height / 2))
}

@Composable
private fun Preview(position: Long, ui: VideoControlsUi, startDp: Float) {
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    // asking for every position would be slow
    val step = position / PreviewStep
    LaunchedEffect(step) { image = ui.host.preview(position) ?: image }
    Column(
        // it takes no room, or the bar would move away from the finger
        Modifier.layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                layout(0, 0) { placeable.place(startDp.dp.roundToPx(), -placeable.height) }
            }
            .width(PreviewWidth),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val modifier = Modifier.width(PreviewWidth).height(PreviewWidth / PreviewRatio)
        image?.let {
            Image(
                it,
                contentDescription = null,
                modifier = modifier.clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit,
            )
        } ?: Spacer(modifier)
        Text(
            formatDuration(position / MillisPerSecond),
            Modifier.background(Scrim, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
