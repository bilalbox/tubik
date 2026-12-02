package com.github.libretube.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.controls.VideoAction

/** Compact always-on-top PiP surface: video + play/pause + close. */
@Composable
fun DesktopPipContent(layer: DesktopPlayerLayer, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = Color.Black) {
        Box(Modifier.fillMaxSize()) {
            VideoSurface(
                frame = layer.player.frame,
                frameWidth = layer.player.frameWidth,
                frameHeight = layer.player.frameHeight,
                modifier = Modifier.fillMaxSize(),
                resizeMode = layer.options.resizeMode,
            )
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    layer.player.currentItem?.title.orEmpty(),
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val playing = layer.player.isPlaying
                TextButton({ layer.controlsHost.run(VideoAction.TOGGLE_PLAYING) }) {
                    Text(if (playing) "Pause" else "Play")
                }
                TextButton(layer::exitPictureInPicture) { Text("Close") }
            }
        }
    }
}
