// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.audio

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private const val Position = 83_000L
private const val Duration = 640_000L
private const val HalfVolume = 0.5f

private object PreviewHost : AudioPlayerHost {
    override fun togglePlaying() = Unit

    override fun seekTo(positionMillis: Long) = Unit

    override fun seek(forward: Boolean) = Unit

    override fun skip(next: Boolean) = Unit

    override fun changePlaysNext(playsNext: Boolean) = Unit

    override fun open(destination: AudioPlayerDestination) = Unit

    override fun copy(text: String) = Unit
}

@Composable
private fun Player(state: AudioPlayerState, isWide: Boolean = false, isSwiping: Boolean = false) {
    val ui = remember {
        val controller = AudioPlayerController().apply { update { state } }
        val volume = VolumeSwipe({ true }, { HalfVolume }, {})
        if (isSwiping) volume.swipe(0f)
        AudioPlayerUi(controller, volume, PreviewHost)
    }
    TubikTheme(isSystemInDarkTheme()) {
        AudioPlayer(ui, isWide)
    }
}

private val Playing =
    AudioPlayerState(
        title = "How rockets land",
        uploader = "Science Channel",
        playAction = PlayAction.PAUSE,
        positionMillis = Position,
        durationMillis = Duration,
        hasChapters = true,
        playsNext = true,
    )

@PreviewScreens @Composable private fun AudioPlayerPreview() = Player(Playing)

@PreviewScreens
@Composable
private fun AudioPlayerOverloadMutePreview() =
    Player(Playing.copy(isMuted = true, playAction = PlayAction.RESTART), isSwiping = true)

@PreviewScreens
@Composable
private fun AudioPlayerLivePreview() = Player(Playing.copy(durationMillis = 0, hasChapters = false))

@Preview(name = "landscape", widthDp = 800, heightDp = 360)
@Composable
private fun AudioPlayerWidePreview() = Player(Playing, isWide = true)
