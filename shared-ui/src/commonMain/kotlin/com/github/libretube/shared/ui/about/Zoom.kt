package com.github.libretube.shared.ui.about

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** How an image is zoomed and moved. It never leaves more room than it needs to. */
internal data class Zoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    /**
     * @param window in which the image was fitted
     * @param center where the fingers are, from the middle of the window
     */
    fun change(window: Size, image: Size, center: Offset, pan: Offset, by: Float): Zoom {
        val scale = (scale * by).coerceIn(MIN, MAX)
        val grown = scale / this.scale
        // what is under the fingers stays there
        val moved = center - (center - offset) * grown + pan
        val fit = minOf(window.width / image.width, window.height / image.height)
        val x = ((image.width * fit * scale - window.width) / 2).coerceAtLeast(0f)
        val y = ((image.height * fit * scale - window.height) / 2).coerceAtLeast(0f)
        return Zoom(scale, Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y)))
    }

    private companion object {
        const val MIN = 1f
        const val MAX = 4f
    }
}
