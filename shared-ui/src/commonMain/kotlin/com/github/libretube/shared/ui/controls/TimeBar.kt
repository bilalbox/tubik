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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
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
import com.github.libretube.shared.ui.theme.TubikScrims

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
    val current = rememberUpdatedState(ui)
    var hoverFraction by remember { mutableStateOf<Float?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val dragged = controller.drag.position
        if (dragged != null) {
            Preview(dragged, ui, previewOffset(dragged, state.durationMillis, maxWidth.value))
        } else {
            val fraction = hoverFraction
            if (fraction != null && state.durationMillis > 0L) {
                val hoveredMs = (fraction * state.durationMillis).toLong()
                HoverTimestamp(
                    hoveredMs,
                    previewOffset(hoveredMs, state.durationMillis, maxWidth.value),
                )
            }
        }
        val played = MaterialTheme.colorScheme.secondary
        val marked = MaterialTheme.colorScheme.onSecondary
        Canvas(
            Modifier.fillMaxWidth()
                .height(32.dp)
                .timeBarSemantics(state.durationMillis, controller, ui)
                .trackMouseHover { hoverFraction = it }
                .timeBarGestures(current),
        ) {
            val position = dragged ?: controller.positionMillis
            drawBar(state, position, played, marked, isDragged = dragged != null)
        }
    }
}

private fun Modifier.timeBarSemantics(
    durationMillis: Long,
    controller: VideoControlsController,
    ui: VideoControlsUi,
): Modifier = semantics {
    val duration = durationMillis.toFloat().coerceAtLeast(1f)
    progressBarRangeInfo = ProgressBarRangeInfo(controller.positionMillis.toFloat(), 0f..duration)
    setProgress {
        controller.startOrMoveDrag(it.toLong())
        controller.endDrag(accept = true, ui.host::seekTo)
        true
    }
}

private fun Modifier.timeBarGestures(
    current: androidx.compose.runtime.State<VideoControlsUi>,
): Modifier =
    pointerInput(Unit) {
        val above = LimitAbove.toPx()
        val below = LimitBelow.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            var last = down.position
            fun move(to: Offset) {
                last = to
                val duration = current.value.controller.state.durationMillis
                current.value.controller.startOrMoveDrag(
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
                current.value.controller.endDrag(accept, current.value.host::seekTo)
            } else if (down.type == PointerType.Mouse) {
                val duration = current.value.controller.state.durationMillis
                if (duration > 0) {
                    val target = (down.position.x / size.width * duration).toLong()
                    current.value.controller.startOrMoveDrag(target)
                    current.value.controller.endDrag(accept = true, current.value.host::seekTo)
                }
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

    // the first chapter starts with the video; iterate segments without allocating lists
    val gap = ChapterGap.toPx() / 2
    val chapters = state.marks.chapters
    val chapterCount = chapters.size
    var segStart = 0f
    var chapterIndex = 0
    while (true) {
        var nextBoundary = size.width
        var nextChapterStart = 0f
        var hasNextChapter = false
        while (chapterIndex < chapterCount) {
            val chMs = chapters[chapterIndex++]
            if (chMs > 0L) {
                val cx = x(chMs)
                nextBoundary = (cx - gap).coerceAtLeast(segStart)
                nextChapterStart = (cx + gap).coerceAtMost(size.width)
                hasNextChapter = true
                break
            }
        }
        bar(segStart, nextBoundary, TubikScrims.TrackLight)
        bar(segStart, minOf(nextBoundary, x(position)), played)
        val segments = state.marks.segments
        for (i in segments.indices) {
            val seg = segments[i]
            bar(maxOf(segStart, x(seg.first)), minOf(nextBoundary, x(seg.last)), marked)
        }
        if (!hasNextChapter) break
        segStart = nextChapterStart
    }
    val radius = if (isDragged) 8.dp else 6.dp
    drawCircle(played, radius.toPx(), Offset(x(position), size.height / 2))
}

private fun Modifier.trackMouseHover(onHover: (Float?) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull()
                if (change?.type == PointerType.Mouse) {
                    when (event.type) {
                        PointerEventType.Enter,
                        PointerEventType.Move ->
                            onHover(
                                (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                            )
                        PointerEventType.Exit -> onHover(null)
                    }
                }
            }
        }
    }

@Composable
private fun HoverTimestamp(positionMillis: Long, offset: Float) {
    Text(
        formatDuration(positionMillis / MillisPerSecond),
        Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val x =
                    ((offset * constraints.maxWidth) - placeable.width / 2)
                        .toInt()
                        .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                layout(0, 0) { placeable.placeRelative(x, -placeable.height - 6.dp.roundToPx()) }
            }
            .background(Scrim, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
    )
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
