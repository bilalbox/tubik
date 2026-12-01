package com.github.libretube.shared.ui.miniplayer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_audio
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme
import org.jetbrains.compose.resources.painterResource

private object NoFrameHost : PlayerFrameHost {
    override fun onMoved(progress: Float) = Unit

    override fun onSettled(isMini: Boolean) = Unit

    override fun onClosed() = Unit
}

@Composable
private fun Preview(progress: Float, isMuted: Boolean = false) {
    val position = remember {
        PlayerPosition().apply { if (progress == 1f) place(mini = true) else hold(progress) }
    }
    val state = MiniPlayerState("How rockets land, and fly again", PlayAction.PAUSE, isMuted)
    TubikTheme(isSystemInDarkTheme()) {
        Surface(Modifier.fillMaxSize()) {
            Text("What is behind the player")
            PlayerFrame(
                position,
                NoFrameHost,
                80.dp,
                { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("The full player") } },
                {
                    MiniPlayer(state, {}, {}, Modifier.height(54.dp)) {
                        Icon(painterResource(Res.drawable.ic_audio), contentDescription = null)
                    }
                },
            )
        }
    }
}

@PreviewScreens @Composable internal fun MiniPlayerPreview() = Preview(progress = 1f)

@PreviewScreens
@Composable
internal fun MiniPlayerOverloadMutePreview() = Preview(progress = 1f, isMuted = true)

@PreviewScreens @Composable internal fun MovingPlayerPreview() = Preview(progress = 0.5f)
