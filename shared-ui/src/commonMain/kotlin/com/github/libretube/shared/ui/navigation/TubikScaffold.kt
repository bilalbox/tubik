package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CompactWidth = 600.dp
private const val MaxCount = 999

/** The baseline profile generator waits for it. */
const val TabBarTag = "bottomNav"

/** The user's [tabs], of which none has to be there, and how many new videos each has. */
data class TabBar(
    val tabs: List<TubikTab>,
    val selected: TubikTab?,
    val badges: Map<TubikTab, Int> = emptyMap(),
    val onSelect: (TubikTab) -> Unit,
)

/**
 * A bottom bar on phones and a rail on wider windows.
 *
 * @param barShift how much of its height the bottom bar is moved down, behind the player
 * @param onBottomPadding how far the mini player must be away from the bottom
 */
@Composable
fun TubikScaffold(
    bar: TabBar,
    modifier: Modifier = Modifier,
    onBottomPadding: (Dp) -> Unit = {},
    barShift: () -> Float = { 0f },
    topBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val currentOnBottomPadding by rememberUpdatedState(onBottomPadding)
    BoxWithConstraints(modifier) {
        val isCompact = maxWidth < CompactWidth
        Scaffold(
            topBar = topBar,
            bottomBar = { if (isCompact && bar.tabs.isNotEmpty()) BottomBar(bar, barShift) },
        ) { padding ->
            val bottom = padding.calculateBottomPadding()
            SideEffect(bottom) { currentOnBottomPadding(bottom) }
            val hasRail = !isCompact && bar.tabs.isNotEmpty()
            Row(if (hasRail) Modifier.padding(padding).consumeWindowInsets(padding) else Modifier) {
                if (hasRail) Rail(bar)
                content(if (hasRail) PaddingValues() else padding)
            }
        }
    }
}

@Composable
private fun BottomBar(bar: TabBar, shift: () -> Float) {
    NavigationBar(
        Modifier.testTag(TabBarTag).graphicsLayer { translationY = size.height * shift() },
    ) {
        bar.tabs.forEach {
            NavigationBarItem(
                it == bar.selected,
                { bar.onSelect(it) },
                { TabIcon(it, bar) },
                label = { Label(it) },
            )
        }
    }
}

@Composable
private fun Rail(bar: TabBar) {
    NavigationRail(Modifier.testTag(TabBarTag).verticalScroll(rememberScrollState())) {
        bar.tabs.forEach {
            NavigationRailItem(
                it == bar.selected,
                { bar.onSelect(it) },
                { TabIcon(it, bar) },
                label = { Label(it) },
            )
        }
    }
}

@Composable
private fun TabIcon(tab: TubikTab, bar: TabBar) {
    val count = bar.badges[tab] ?: 0
    BadgedBox({ if (count > 0) Badge { Text(if (count > MaxCount) "$MaxCount+" else "$count") } }) {
        Icon(painterResource(tab.icon), contentDescription = null)
    }
}

@Composable
private fun Label(tab: TubikTab) =
    Text(stringResource(tab.title), overflow = TextOverflow.Ellipsis, maxLines = 1)
