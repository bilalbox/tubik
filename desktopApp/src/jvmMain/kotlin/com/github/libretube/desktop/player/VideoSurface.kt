package com.github.libretube.desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.github.libretube.shared.ui.player.ResizeMode
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the current video frame into [modifier]. [ResizeMode.FIT] letterboxes, [ResizeMode.ZOOM]
 * crops to fill, [ResizeMode.FILL] stretches. Controls sit above this in the player tree.
 */
@Composable
fun VideoSurface(
    frame: ImageBitmap?,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier,
    resizeMode: ResizeMode = ResizeMode.FIT,
    background: Color = Color.Black,
) = VideoSurface({ frame }, frameWidth, frameHeight, modifier, resizeMode, background)

/**
 * Draws the current video frame from [frameProvider] inside [Canvas]'s draw phase so frame ticks
 * never recompose sibling overlays.
 */
@Composable
fun VideoSurface(
    frameProvider: () -> ImageBitmap?,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier,
    resizeMode: ResizeMode = ResizeMode.FIT,
    background: Color = Color.Black,
) {
    Canvas(modifier.background(background)) {
        val image = frameProvider() ?: return@Canvas
        if (frameWidth <= 0 || frameHeight <= 0) return@Canvas
        when (resizeMode) {
            ResizeMode.FIT -> drawScaled(image, frameWidth, frameHeight, fill = false)
            ResizeMode.ZOOM -> drawScaled(image, frameWidth, frameHeight, fill = true)
            ResizeMode.FILL ->
                drawImage(
                    image,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.Medium,
                )
        }
    }
}

private fun DrawScope.drawScaled(
    image: ImageBitmap,
    frameWidth: Int,
    frameHeight: Int,
    fill: Boolean,
) {
    val scale =
        if (fill) {
            max(size.width / frameWidth, size.height / frameHeight)
        } else {
            min(size.width / frameWidth, size.height / frameHeight)
        }
    val dw = (frameWidth * scale).toInt().coerceAtLeast(0)
    val dh = (frameHeight * scale).toInt().coerceAtLeast(0)
    val dst =
        IntOffset(
            ((size.width - dw) / 2).toInt(),
            ((size.height - dh) / 2).toInt(),
        )
    if (fill) {
        clipRect(0f, 0f, size.width, size.height) {
            drawImage(
                image,
                dstOffset = dst,
                dstSize = IntSize(dw, dh),
                filterQuality = FilterQuality.Medium,
            )
        }
    } else {
        drawImage(
            image,
            dstOffset = dst,
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.Medium,
        )
    }
}
