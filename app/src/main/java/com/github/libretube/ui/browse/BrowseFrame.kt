package com.github.libretube.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.github.libretube.shared.ui.app.ShellFrame
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.ui.audio.AudioPlayerLayer
import com.github.libretube.ui.video.VideoPlayerLayer

/** What is drawn around the screens. */
class BrowseFrame(
    override val bar: TabBar,
    override val pin: ScreenPinState,
    override val actions: TopBarActions,
    override val isMiniPlayerVisible: Boolean,
    val video: VideoPlayerLayer,
    val audio: AudioPlayerLayer,
    override val onRetry: () -> Unit = {},
) : ShellFrame {
    override fun playerProgress(): Float =
        when {
            video.isOpen -> video.session.position.progress
            audio.isOpen -> audio.session.position.progress
            else -> 1f
        }

    override fun playerFills() = video.fills

    @Composable
    override fun Players(bottom: Dp) {
        audio.Content(bottom)
        video.Content(bottom)
    }
}
