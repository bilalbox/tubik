package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import com.github.libretube.shared.ui.browse.DragHandle
import com.github.libretube.shared.ui.browse.RowDrag
import com.github.libretube.shared.ui.browse.rowMoves
import com.github.libretube.shared.ui.navigation.TabChoice
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.ic_home_dark
import com.github.libretube.shared.ui.resources.ic_home_outlined
import com.github.libretube.shared.ui.resources.navigation_bar
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.show_tab
import com.github.libretube.shared.ui.resources.start_tab
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Moves [tab] to where [target] is. */
internal fun TabSettings.move(tab: TubikTab, target: TubikTab): TabSettings {
    val moved = choices.first { it.tab == tab }
    val place = choices.indexOfFirst { it.tab == target }
    val others = choices - moved
    return copy(choices = others.take(place) + moved + others.drop(place))
}

internal fun TabSettings.show(tab: TubikTab, isVisible: Boolean) =
    copy(choices = choices.map { if (it.tab == tab) it.copy(isVisible = isVisible) else it })

/** Which tabs there are, in which order, and which of them the app starts with. */
@Composable
fun TabsDialog(saved: TabSettings, onSave: (TabSettings) -> Unit, onDismiss: () -> Unit) {
    var settings by remember { mutableStateOf(saved) }
    AlertDialog(
        onDismiss,
        {
            TextButton({ onSave(settings) }) { Text(stringResource(Res.string.okay)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(stringResource(Res.string.navigation_bar)) },
        text = { TabList(settings, { settings = it }) },
    )
}

@Composable
internal fun TabList(
    settings: TabSettings,
    onChange: (TabSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val drag = remember(listState) { RowDrag(listState) }
    val shown by rememberUpdatedState(settings)
    LazyColumn(modifier.fillMaxWidth(), listState) {
        items(settings.choices, { it.tab.name }) { choice ->
            val index = settings.choices.indexOf(choice)
            val moves =
                rowMoves(
                    settings.choices.getOrNull(index - 1)?.tab,
                    settings.choices.getOrNull(index + 1)?.tab,
                ) {
                    onChange(settings.move(choice.tab, it))
                }
            val place =
                if (drag.draggedId == choice.tab.name) {
                    Modifier.zIndex(1f).graphicsLayer { translationY = drag.offset }
                } else {
                    Modifier.animateItem()
                }
            TabRow(
                choice,
                settings,
                onChange,
                place.semantics { customActions = moves },
            ) {
                DragHandle(
                    choice.tab.name,
                    drag,
                    { onChange(shown.move(choice.tab, TubikTab.valueOf(it))) },
                )
            }
        }
    }
}

@Composable
private fun TabRow(
    choice: TabChoice,
    settings: TabSettings,
    onChange: (TabSettings) -> Unit,
    modifier: Modifier = Modifier,
    handle: @Composable () -> Unit,
) {
    val isStart = settings.start == choice.tab
    val title = stringResource(choice.tab.title)
    val show = stringResource(Res.string.show_tab)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            { onChange(settings.copy(start = choice.tab)) },
            Modifier.semantics { selected = isStart },
        ) {
            Icon(
                painterResource(
                    if (isStart) Res.drawable.ic_home_dark else Res.drawable.ic_home_outlined,
                ),
                "$title: ${stringResource(Res.string.start_tab)}",
            )
        }
        Checkbox(
            choice.isVisible,
            { onChange(settings.show(choice.tab, it)) },
            Modifier.semantics { contentDescription = "$title: $show" },
        )
        Text(
            title,
            Modifier.weight(1f),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
        handle()
    }
}
