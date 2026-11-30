package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CompactWidth = 600.dp

/** A bottom bar on phones and a rail on wider windows. Not hosted by the app until Plan 028. */
@Composable
fun TubikScaffold(
    tabs: List<TubikTab>,
    selected: TubikTab?,
    onSelect: (TubikTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val isCompact = maxWidth < CompactWidth
        Scaffold(
            bottomBar = {
                if (isCompact) {
                    NavigationBar {
                        tabs.forEach {
                            NavigationBarItem(
                                it == selected,
                                { onSelect(it) },
                                { Icon(painterResource(it.icon), contentDescription = null) },
                                label = { Label(it) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(if (isCompact) Modifier else Modifier.padding(padding)) {
                if (!isCompact) Rail(tabs, selected, onSelect)
                content(if (isCompact) padding else PaddingValues())
            }
        }
    }
}

@Composable
private fun Rail(tabs: List<TubikTab>, selected: TubikTab?, onSelect: (TubikTab) -> Unit) {
    NavigationRail {
        tabs.forEach {
            NavigationRailItem(
                it == selected,
                { onSelect(it) },
                { Icon(painterResource(it.icon), contentDescription = null) },
                label = { Label(it) },
            )
        }
    }
}

@Composable
private fun Label(tab: TubikTab) =
    Text(stringResource(tab.title), overflow = TextOverflow.Ellipsis, maxLines = 1)
