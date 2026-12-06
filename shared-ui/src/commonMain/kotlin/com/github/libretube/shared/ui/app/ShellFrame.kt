package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions

/** What the platform draws around the screens: the bars and its players. */
interface ShellFrame {
    val bar: TabBar
    val pin: ScreenPinState
    val actions: TopBarActions
    val isMiniPlayerVisible: Boolean
    val onRetry: () -> Unit
    val showSidebarFooter: Boolean
        get() = false

    /** 0 while a player has its full size, 1 while it is mini or there is none. */
    fun playerProgress(): Float

    /** Whether a player covers all of the screens. */
    fun playerFills(): Boolean

    /** @param bottom how much of the bottom the bars take */
    @Composable fun Players(bottom: Dp)
}
