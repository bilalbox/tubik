package com.github.libretube.shared.ui.miniplayer

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A video, which the [PlayerFrame] shows in one place for as long as it is there, as its surface
 * would be lost otherwise. It is only moved and resized: neither transparency nor clipping reaches
 * a surface.
 *
 * @property widthFraction how much of the window's width it has while the player has its full size
 * @property top what is above it then
 * @property fills whether it is all there is, as in full screen and in picture-in-picture
 */
class PlayerPicture(
    val widthFraction: Float = 1f,
    val top: Dp = 0.dp,
    val fills: Boolean = false,
    val content: @Composable () -> Unit,
)
