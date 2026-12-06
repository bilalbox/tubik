package com.github.libretube.shared.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.NoInternetScreen
import com.github.libretube.shared.ui.navigation.SidebarFooterActions
import com.github.libretube.shared.ui.navigation.TopBar
import com.github.libretube.shared.ui.navigation.TubikScaffold

/**
 * The tabs, the top bar and the shown screen, with the players above them.
 *
 * @param shownSemanticsModifier for the screens while no player covers them
 */
@Composable
fun BrowseShell(
    browse: BrowseHost,
    frame: ShellFrame,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    shownSemanticsModifier: Modifier = Modifier,
) {
    var bottom by remember { mutableStateOf(0.dp) }
    val isCovered by remember {
        derivedStateOf { frame.playerProgress() == 0f || frame.playerFills() }
    }
    Box(modifier.fillMaxSize()) {
        TubikScaffold(
            frame.bar,
            // nothing is read out that is behind the player
            if (isCovered) Modifier.clearAndSetSemantics {} else shownSemanticsModifier,
            onBottomPadding = { bottom = it },
            // behind the player they come and go with its size
            barShift = { 1 - frame.playerProgress() },
            topBar = { TopBar(browse.search, frame.pin, frame.actions) },
            sidebarFooter =
                if (frame.showSidebarFooter) {
                    { expanded ->
                        SidebarFooterActions(
                            frame.actions.onSettings,
                            frame.actions.onAbout,
                            expanded,
                        )
                    }
                } else {
                    null
                },
        ) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                if (browse.isLanding) {
                    NoInternetScreen(frame.onRetry, { browse.isLanding = false })
                } else {
                    browse.Page(layout, frame.isMiniPlayerVisible)
                }
            }
        }
        frame.Players(bottom)
    }
}
