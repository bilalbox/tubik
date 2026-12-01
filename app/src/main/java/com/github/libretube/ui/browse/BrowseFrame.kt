package com.github.libretube.ui.browse

import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.ui.audio.AudioPlayerLayer
import com.github.libretube.ui.video.VideoPlayerLayer

/** What is drawn around the screens. */
class BrowseFrame(
    val bar: TabBar,
    val pin: ScreenPinState,
    val actions: TopBarActions,
    val isMiniPlayerVisible: Boolean,
    val video: VideoPlayerLayer,
    val audio: AudioPlayerLayer,
    val onRetry: () -> Unit = {},
) {
    /** 0 while a player has its full size, 1 while it is mini or there is none. */
    fun playerProgress(): Float =
        when {
            video.isOpen -> video.session.position.progress
            audio.isOpen -> audio.session.position.progress
            else -> 1f
        }
}
