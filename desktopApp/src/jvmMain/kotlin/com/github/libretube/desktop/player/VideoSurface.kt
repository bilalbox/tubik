package com.github.libretube.desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

/**
 * Draws the current video frame letterboxed into [modifier]. Controls sit above this in the player
 * tree (same construction as the spike).
 */
@Composable
fun VideoSurface(
    frame: ImageBitmap?,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier,
    background: Color = Color.Black,
) {
    Canvas(modifier.background(background)) {
        val image = frame ?: return@Canvas
        if (frameWidth <= 0 || frameHeight <= 0) return@Canvas
        val scale = min(size.width / frameWidth, size.height / frameHeight)
        val dw = (frameWidth * scale).toInt().coerceAtLeast(0)
        val dh = (frameHeight * scale).toInt().coerceAtLeast(0)
        drawImage(
            image,
            dstOffset =
                IntOffset(
                    ((size.width - dw) / 2).toInt(),
                    ((size.height - dh) / 2).toInt(),
                ),
            dstSize = IntSize(dw, dh),
        )
    }
}
