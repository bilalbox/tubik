package com.github.libretube.shared.ui.miniplayer

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.github.libretube.shared.ui.audio.AudioPlayer
import com.github.libretube.shared.ui.audio.AudioPlayerUi
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_audio
import org.jetbrains.compose.resources.painterResource

/** The audio player in both of its sizes. */
@Composable
fun AudioPlayerFrame(
    ui: AudioPlayerUi,
    position: PlayerPosition,
    host: PlayerFrameHost,
    isWide: Boolean,
    bottom: Dp,
    modifier: Modifier = Modifier,
) {
    PlayerFrame(
        position,
        host,
        bottom,
        { AudioPlayer(ui, isWide, Modifier.windowInsetsPadding(WindowInsets.systemBars)) },
        {
            val state = ui.controller.state
            MiniPlayer(
                MiniPlayerState(state.title, state.playAction, state.isMuted),
                ui.host::togglePlaying,
                host::onClosed,
            ) {
                val artwork = state.artwork
                if (artwork != null) Image(artwork, contentDescription = null)
                else Icon(painterResource(Res.drawable.ic_audio), contentDescription = null)
            }
        },
        modifier,
    )
}
