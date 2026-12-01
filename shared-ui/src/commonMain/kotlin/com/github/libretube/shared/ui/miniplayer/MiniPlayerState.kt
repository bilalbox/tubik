package com.github.libretube.shared.ui.miniplayer

import com.github.libretube.shared.ui.audio.PlayAction

/** @property isMuted whether there is an **Overload Mute** */
data class MiniPlayerState(
    val title: String,
    val playAction: PlayAction,
    val isMuted: Boolean = false,
)
