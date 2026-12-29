package com.github.libretube.desktop.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.TubikIcon
import com.github.libretube.shared.ui.browse.TubikIconKey
import com.github.libretube.shared.ui.controls.CountdownNotice
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.theme.TubikScrims

/** Compact always-on-top PiP surface with hover-reveal icon controls and keyboard shortcuts. */
@Composable
fun DesktopPipContent(layer: DesktopPlayerLayer, modifier: Modifier = Modifier) {
    var hovered by remember { mutableStateOf(false) }
    val showControls = hovered || !layer.player.isPlaying
    Surface(
        modifier.fillMaxSize().onKeyEvent { event -> handlePipKeyEvent(event, layer) },
        color = Color.Black,
    ) {
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            when (awaitPointerEvent().type) {
                                PointerEventType.Enter,
                                PointerEventType.Move -> hovered = true
                                PointerEventType.Exit -> hovered = false
                            }
                        }
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    layer.controlsHost.run(VideoAction.TOGGLE_PLAYING)
                },
        ) {
            VideoSurface(
                frameProvider = { layer.player.frame },
                frameWidth = layer.player.frameWidth,
                frameHeight = layer.player.frameHeight,
                modifier = Modifier.fillMaxSize(),
                resizeMode = layer.options.resizeMode,
            )
            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                PipControlBar(layer)
            }
            CountdownNotice(layer.controls.countdown)
        }
    }
}

@Composable
private fun PipControlBar(layer: DesktopPlayerLayer) {
    val iconColors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)
    Row(
        Modifier.fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, TubikScrims.OverlayEdge),
                ),
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            layer.player.currentItem?.title.orEmpty(),
            Modifier.weight(1f).padding(horizontal = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
        )
        val playing = layer.player.isPlaying
        IconButton(
            { layer.controlsHost.run(VideoAction.TOGGLE_PLAYING) },
            colors = iconColors,
        ) {
            TubikIcon(
                if (playing) TubikIconKey.PAUSE else TubikIconKey.PLAY,
                if (playing) "Pause" else "Play",
            )
        }
        IconButton(layer::maximize, colors = iconColors) {
            TubikIcon(TubikIconKey.OPEN_IN_WINDOW, "Return to main window")
        }
        IconButton(layer::exitPictureInPicture, colors = iconColors) {
            TubikIcon(TubikIconKey.CLOSE, "Close PiP")
        }
    }
}

private fun handlePipKeyEvent(
    event: androidx.compose.ui.input.key.KeyEvent,
    layer: DesktopPlayerLayer,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    return when (event.key) {
        Key.Spacebar -> {
            layer.controlsHost.run(VideoAction.TOGGLE_PLAYING)
            true
        }
        Key.M -> {
            layer.player.toggleUserMute()
            true
        }
        Key.Escape -> {
            layer.maximize()
            true
        }
        else -> false
    }
}
