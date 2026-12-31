package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.collapse_sidebar
import com.github.libretube.shared.ui.resources.expand_sidebar
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_arrow_right
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CompactWidth = 600.dp
private val ExpandedWidth = 900.dp
private val SidebarWidth = 220.dp
private val SidebarItemShape = RoundedCornerShape(10.dp)
private const val MaxCount = 999
private const val MaxLabelScale = 1.5f

/** The baseline profile generator waits for it. */
const val TabBarTag = "bottomNav"

private val PhoneTabs = listOf(TubikTab.SUBSCRIPTIONS, TubikTab.LIBRARY, TubikTab.SETTINGS)

/** The Settings are below these, at the bottom. */
private val SideTabs = listOf(TubikTab.SUBSCRIPTIONS, TubikTab.LIBRARY, TubikTab.DOWNLOADS)

/**
 * The tabs that fit the window, and how many new videos each has.
 *
 * @property isShown false if there is only one screen
 */
data class TabBar(
    val selected: TubikTab?,
    val badges: Map<TubikTab, Int> = emptyMap(),
    val isShown: Boolean = true,
    val onSelect: (TubikTab) -> Unit,
)

/**
 * A bottom bar on phones, a rail on medium windows, and a collapsible sidebar on wide screens.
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
    content: @Composable (PaddingValues, hasDownloadsTab: Boolean) -> Unit,
) {
    val currentOnBottomPadding by rememberUpdatedState(onBottomPadding)
    var sidebarExpanded by rememberSaveable { mutableStateOf(true) }
    BoxWithConstraints(modifier) {
        val isCompact = maxWidth < CompactWidth
        val isWide = maxWidth >= ExpandedWidth
        Scaffold(
            topBar = topBar,
            bottomBar = { if (isCompact && bar.isShown) BottomBar(bar, barShift) },
        ) { padding ->
            val bottom = padding.calculateBottomPadding()
            SideEffect(bottom) { currentOnBottomPadding(bottom) }
            val hasSideNav = !isCompact && bar.isShown
            Row(
                if (hasSideNav) Modifier.padding(padding).consumeWindowInsets(padding)
                else Modifier,
            ) {
                if (hasSideNav) {
                    SideNavigation(
                        bar = bar,
                        isWide = isWide,
                        expanded = sidebarExpanded,
                        onToggleExpand = { sidebarExpanded = !sidebarExpanded },
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                content(if (hasSideNav) PaddingValues() else padding, hasSideNav)
            }
        }
    }
}

@Composable
private fun SideNavigation(
    bar: TabBar,
    isWide: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    if (isWide && expanded) {
        DesktopSidebar(bar, onCollapse = onToggleExpand)
    } else {
        Rail(
            bar = bar,
            onExpand = onToggleExpand.takeIf { isWide },
        )
    }
}

@Composable
private fun BottomBar(bar: TabBar, shift: () -> Float) {
    NavigationBar(
        Modifier.testTag(TabBarTag).graphicsLayer { translationY = size.height * shift() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        // the Downloads are in the Library here
        val selected = if (bar.selected == TubikTab.DOWNLOADS) TubikTab.LIBRARY else bar.selected
        PhoneTabs.forEach {
            NavigationBarItem(
                it == selected,
                { bar.onSelect(it) },
                { TabIcon(it, bar) },
                label = { LimitedText { Label(it) } },
            )
        }
    }
}

/** Larger names of tabs would be cut off, as they can't have more than one line. */
@Composable
private fun LimitedText(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val limited = Density(density.density, density.fontScale.coerceAtMost(MaxLabelScale))
    CompositionLocalProvider(LocalDensity provides limited, content)
}

@Composable
private fun Rail(
    bar: TabBar,
    onExpand: (() -> Unit)?,
) {
    NavigationRail(
        Modifier.fillMaxHeight().testTag(TabBarTag).verticalScroll(rememberScrollState()),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        header =
            onExpand?.let {
                {
                    IconButton(it) {
                        Icon(
                            painterResource(Res.drawable.ic_arrow_right),
                            stringResource(Res.string.expand_sidebar),
                        )
                    }
                }
            },
    ) {
        SideTabs.forEach { RailItem(it, bar) }
        Spacer(Modifier.weight(1f))
        RailItem(TubikTab.SETTINGS, bar)
    }
}

@Composable
private fun RailItem(tab: TubikTab, bar: TabBar) {
    NavigationRailItem(
        tab == bar.selected,
        { bar.onSelect(tab) },
        { TabIcon(tab, bar) },
        label = { Label(tab) },
    )
}

@Composable
private fun DesktopSidebar(
    bar: TabBar,
    onCollapse: () -> Unit,
) {
    Surface(
        Modifier.width(SidebarWidth).fillMaxHeight().testTag(TabBarTag),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onCollapse) {
                    Icon(
                        painterResource(Res.drawable.ic_arrow_back),
                        stringResource(Res.string.collapse_sidebar),
                    )
                }
            }
            SideTabs.forEach { SidebarItem(it, bar) }
            Spacer(Modifier.weight(1f))
            SidebarItem(TubikTab.SETTINGS, bar)
        }
    }
}

@Composable
private fun SidebarItem(tab: TubikTab, bar: TabBar) {
    SidebarNavRow(
        icon = tab.icon,
        label = stringResource(tab.title),
        isSelected = tab == bar.selected,
        badgeCount = bar.badges[tab] ?: 0,
        onClick = { bar.onSelect(tab) },
    )
}

@Composable
private fun SidebarNavRow(
    icon: DrawableResource,
    label: String,
    isSelected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth()
            .clip(SidebarItemShape)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { selected = isSelected },
        shape = SidebarItemShape,
        color = if (isSelected) colors.secondaryContainer else Color.Transparent,
        contentColor = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                label,
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            if (badgeCount > 0) {
                Badge { Text(if (badgeCount > MaxCount) "$MaxCount+" else "$badgeCount") }
            }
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
