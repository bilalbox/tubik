package com.github.libretube.ui.browse

import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.ui.audio.AudioPlayerLayer

/** What is drawn around the screens. */
class BrowseFrame(
    val bar: TabBar,
    val pin: ScreenPinState,
    val actions: TopBarActions,
    val isMiniPlayerVisible: Boolean,
    val player: PlayerContainer,
    val audio: AudioPlayerLayer,
    val onRetry: () -> Unit = {},
)
