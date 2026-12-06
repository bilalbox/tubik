package com.github.libretube.desktop.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.browse.TubikIcon
import com.github.libretube.shared.ui.browse.TubikIconKey
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.theme.TubikScrims

private const val VideoRatio = 16f / 9f
private const val MiniWidthFraction = 0.92f
private val MiniMaxWidth = 400.dp
private val MiniThumbnailWidth = 104.dp

/** Compact bottom-right floating miniplayer for desktop; clicks outside pass through. */
@Composable
internal fun DesktopMiniPlayer(layer: DesktopPlayerLayer, bottom: Dp) {
    val colors = MaterialTheme.colorScheme
    val duration = layer.player.durationMs
    val progress =
        if (duration > 0L) (layer.player.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Box(Modifier.fillMaxSize()) {
        Surface(
            Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = bottom + 16.dp)
                .widthIn(max = MiniMaxWidth)
                .fillMaxWidth(MiniWidthFraction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = layer::maximize),
            shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(TubikScrims.TrackDark)) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(colors.primary))
                }
                MiniPlayerRow(layer)
            }
        }
    }
}

@Composable
private fun MiniPlayerRow(layer: DesktopPlayerLayer) {
    val colors = MaterialTheme.colorScheme
    val item = layer.player.currentItem
    val subtitle = layer.videoSession.details.state.video?.streams?.uploader.orEmpty()
    Row(
        Modifier.fillMaxWidth().padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(MiniThumbnailWidth)
                .aspectRatio(VideoRatio)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black),
        ) {
            VideoSurface(
                frameProvider = { layer.player.frame },
                frameWidth = layer.player.frameWidth,
                frameHeight = layer.player.frameHeight,
                modifier = Modifier.fillMaxSize(),
                resizeMode = layer.options.resizeMode,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item?.title.orEmpty(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (layer.player.overloadMuted) {
            TubikIcon(
                TubikIconKey.VOLUME_OFF,
                muteDescription(layer.player),
                Modifier.size(18.dp),
            )
        }
        val (playIcon, playDesc) =
            when (miniPlayAction(layer)) {
                PlayAction.PLAY -> TubikIconKey.PLAY to "Play"
                PlayAction.PAUSE -> TubikIconKey.PAUSE to "Pause"
                PlayAction.RESTART -> TubikIconKey.RESTART to "Restart"
            }
        IconButton({ layer.controlsHost.run(VideoAction.TOGGLE_PLAYING) }) {
            TubikIcon(playIcon, playDesc)
        }
        IconButton(layer::close) { TubikIcon(TubikIconKey.CLOSE, "Close player") }
    }
}

private fun miniPlayAction(layer: DesktopPlayerLayer): PlayAction =
    when {
        layer.player.isPlaying -> PlayAction.PAUSE
        layer.player.positionMs >= layer.player.durationMs && layer.player.durationMs > 0 ->
            PlayAction.RESTART
        else -> PlayAction.PLAY
    }

private fun muteDescription(player: DesktopPlayer): String =
    if (player.musicRemovalUnavailable) {
        "Audio muted: Music Removal could not start"
    } else {
        "Audio muted for Overload Mute"
    }
