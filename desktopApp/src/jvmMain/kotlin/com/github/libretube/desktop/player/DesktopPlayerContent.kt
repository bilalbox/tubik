package com.github.libretube.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.controls.Brightness
import com.github.libretube.shared.ui.controls.BrightnessSwipe
import com.github.libretube.shared.ui.controls.GestureFeedback
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControls
import com.github.libretube.shared.ui.controls.VideoControlsUi
import com.github.libretube.shared.ui.miniplayer.MiniPlayer
import com.github.libretube.shared.ui.miniplayer.MiniPlayerState
import com.github.libretube.shared.ui.miniplayer.PlayerFrame
import com.github.libretube.shared.ui.miniplayer.PlayerPicture
import com.github.libretube.shared.ui.player.PlayerSheets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

private const val VideoRatio = 16f / 9f
private const val ControlsTickMs = 250L
private const val MsPerSecond = 1_000L
private const val HalfLevel = 0.5f

@Composable
internal fun DesktopPlayerContent(layer: DesktopPlayerLayer, bottom: Dp) {
    if (!layer.isOpen) return
    val scope = rememberCoroutineScope()
    val ui = remember(layer) { controlsUi(layer, scope) }
    LaunchedEffect(layer.player, layer.isOpen) {
        while (layer.isOpen) {
            layer.syncControls()
            delay(ControlsTickMs)
        }
    }
    PlayerShell(layer, bottom, ui)
}

@Composable
private fun PlayerShell(layer: DesktopPlayerLayer, bottom: Dp, ui: VideoControlsUi) {
    Box(Modifier.fillMaxSize()) {
        PlayerFrame(
            layer.position,
            layer.frameHost,
            bottom,
            full = { FullBelow(layer) },
            mini = { Mini(layer) },
            picture = PlayerPicture(fills = layer.fills) { SurfaceWithControls(layer, ui) },
        )
        layer.sheet?.let { open ->
            PlayerSheets(
                open,
                layer.sheetHost,
                onOpen = { layer.sheet = it },
                onDismiss = { layer.sheet = null },
            )
        }
    }
}

@Composable
private fun SurfaceWithControls(layer: DesktopPlayerLayer, ui: VideoControlsUi) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurface(
            frame = layer.player.frame,
            frameWidth = layer.player.frameWidth,
            frameHeight = layer.player.frameHeight,
            modifier = Modifier.fillMaxSize(),
            resizeMode = layer.options.resizeMode,
        )
        CaptionOverlay(layer.captions.cueText)
        VideoControls(ui, Modifier.fillMaxSize())
    }
}

@Composable
private fun CaptionOverlay(text: String?) {
    if (text.isNullOrBlank()) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Text(
            text,
            Modifier.padding(horizontal = 24.dp, vertical = 48.dp)
                .background(Color.Black.copy(alpha = 0.7f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun Mini(layer: DesktopPlayerLayer) {
    MiniPlayer(
        MiniPlayerState(
            layer.player.currentItem?.title.orEmpty(),
            playAction(layer),
            layer.player.overloadMuted,
        ),
        onTogglePlaying = { layer.controlsHost.run(VideoAction.TOGGLE_PLAYING) },
        onClose = layer::close,
    ) {}
}

@Composable
private fun FullBelow(layer: DesktopPlayerLayer) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(VideoRatio))
        Text(
            layer.player.currentItem?.title.orEmpty(),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun controlsUi(layer: DesktopPlayerLayer, scope: CoroutineScope): VideoControlsUi {
    val volume = VolumeSwipe({ true }, { HalfLevel }, {})
    val brightness =
        BrightnessSwipe(
            object : Brightness {
                override var value = HalfLevel

                override fun reset() {
                    value = HalfLevel
                }
            },
        ) {
            1f
        }
    return VideoControlsUi(
        layer.controls,
        GestureFeedback(scope, volume, brightness),
        gestures = null,
        layer.controlsHost,
    ) {
        DesktopVideoControlsHost.DEFAULT_SEEK_MS / MsPerSecond
    }
}

private fun playAction(layer: DesktopPlayerLayer): PlayAction =
    when {
        layer.player.isPlaying -> PlayAction.PAUSE
        layer.player.positionMs >= layer.player.durationMs && layer.player.durationMs > 0 ->
            PlayAction.RESTART
        else -> PlayAction.PLAY
    }
