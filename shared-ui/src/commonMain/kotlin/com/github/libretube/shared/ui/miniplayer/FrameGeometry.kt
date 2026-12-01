package com.github.libretube.shared.ui.miniplayer

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val MiniHeight = 54.dp

/** As wide as the mini player leaves room for a picture. */
internal val MiniPictureWidth = 96.dp

private const val RATIO = 9f / 16

/** Where everything is, in pixels. */
internal class FrameGeometry(
    private val width: Int,
    private val height: Int,
    private val miniHeight: Int,
    private val miniPictureWidth: Int,
    private val bottom: Int,
) {
    /** How far the player moves between its two sizes. */
    val travel: Int
        get() = (height - miniHeight - bottom).coerceAtLeast(1)

    fun frame(progress: Float): IntRect {
        val top = (progress * travel).roundToInt()
        return IntRect(0, top, width, top + between(height, miniHeight, progress))
    }

    fun mini(progress: Float): IntRect {
        val top = (progress * travel).roundToInt()
        return IntRect(0, top, width, top + miniHeight)
    }

    fun picture(progress: Float, widthFraction: Float, above: Int, fills: Boolean): IntRect {
        if (fills) return IntRect(0, 0, width, height)
        val fullWidth = (width * widthFraction).roundToInt()
        val fullHeight = (fullWidth * RATIO).roundToInt().coerceAtMost(height - above)
        val top = between(above, 0, progress) + (progress * travel).roundToInt()
        return IntRect(
            0,
            top,
            between(fullWidth, miniPictureWidth, progress),
            top + between(fullHeight, miniHeight, progress),
        )
    }

    private fun between(full: Int, mini: Int, progress: Float) =
        full + (progress * (mini - full)).roundToInt()
}
