package com.github.libretube.shared.ui.channel

/** What the user can do on the screen of a channel. */
internal class ChannelUiActions(
    val refresh: () -> Unit,
    val retryTab: () -> Unit,
    val selectTab: (Int) -> Unit,
)
