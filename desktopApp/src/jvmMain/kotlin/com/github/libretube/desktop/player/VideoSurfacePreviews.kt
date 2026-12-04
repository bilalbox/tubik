// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.desktop.player

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

private const val StillWidth = 64
private const val StillHeight = 36
private const val AccentLeft = 8f
private const val AccentTop = 8f
private const val AccentRight = 32f
private const val AccentBottom = 28f

@Preview(name = "light", widthDp = 320, heightDp = 180)
@Composable
private fun VideoSurfaceStillPreview() {
    val frame = remember {
        ImageBitmap(StillWidth, StillHeight).also { bitmap ->
            val canvas = Canvas(bitmap)
            val paint = Paint().apply { color = Color(0xFF1B4F72) }
            canvas.drawRect(
                left = 0f,
                top = 0f,
                right = StillWidth.toFloat(),
                bottom = StillHeight.toFloat(),
                paint = paint,
            )
            paint.color = Color(0xFFE67E22)
            canvas.drawRect(
                left = AccentLeft,
                top = AccentTop,
                right = AccentRight,
                bottom = AccentBottom,
                paint = paint,
            )
        }
    }
    VideoSurface(
        frame = frame,
        frameWidth = StillWidth,
        frameHeight = StillHeight,
        modifier = Modifier.size(320.dp, 180.dp),
    )
}
