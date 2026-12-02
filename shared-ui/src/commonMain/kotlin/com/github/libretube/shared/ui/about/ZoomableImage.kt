package com.github.libretube.shared.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.toSize

/** @param image null while it is loaded */
@Composable
fun ZoomableImage(image: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        Alignment.Center,
    ) {
        if (image == null) {
            CircularProgressIndicator()
        } else {
            var zoom by remember(image) { mutableStateOf(Zoom()) }
            val size = Size(image.width.toFloat(), image.height.toFloat())
            Image(
                image,
                contentDescription = null,
                Modifier.fillMaxSize()
                    .pointerInput(image) {
                        detectTransformGestures { center, pan, by, _ ->
                            val window = this.size.toSize()
                            val middle = Offset(window.width / 2, window.height / 2)
                            zoom = zoom.change(window, size, center - middle, pan, by)
                        }
                    }
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                    },
                contentScale = ContentScale.Fit,
            )
        }
    }
}
