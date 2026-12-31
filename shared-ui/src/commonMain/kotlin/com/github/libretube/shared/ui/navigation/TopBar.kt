package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.IconAndText
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_pin
import com.github.libretube.shared.ui.resources.ic_pinned
import com.github.libretube.shared.ui.resources.ic_player_settings
import com.github.libretube.shared.ui.resources.ic_refresh
import com.github.libretube.shared.ui.resources.ic_three_dots
import com.github.libretube.shared.ui.resources.more_options
import com.github.libretube.shared.ui.resources.navigate_back
import com.github.libretube.shared.ui.resources.refresh
import com.github.libretube.shared.ui.resources.screen_pin
import com.github.libretube.shared.ui.resources.screen_pinned
import com.github.libretube.shared.ui.resources.settings
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val WideTopBarWidth = 720.dp

/**
 * @property isEnabled whether the **Screen Pin** is offered at all
 * @property isPinned whether Android keeps the user in the app right now
 */
data class ScreenPinState(val isEnabled: Boolean = false, val isPinned: Boolean = false)

/**
 * Something the shown screen offers in the top bar.
 *
 * @property isInMenu keeps it out of the way, such as what deletes everything
 */
data class ScreenAction(
    val title: StringResource,
    val icon: DrawableResource,
    val isInMenu: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * What the top bar says about the shown screen.
 *
 * @property title null if the screen shows its name itself
 * @property isOpened whether it was opened from another one, which the arrow leads back to
 */
data class TopBarScreen(
    val title: StringResource? = null,
    val isOpened: Boolean = false,
    val hasSearch: Boolean = true,
    val actions: List<ScreenAction> = emptyList(),
)

/**
 * @property onBack closes the search
 * @property onSettings only for a screen without tabs, which would lead there
 */
data class TopBarActions(
    val onPin: () -> Unit,
    val onBack: () -> Unit,
    val onSearch: () -> Unit,
    val onNavigateBack: () -> Unit = onBack,
    val onRefresh: (() -> Unit)? = null,
    val onSettings: (() -> Unit)? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    search: SearchBarState,
    screen: TopBarScreen,
    pin: ScreenPinState,
    actions: TopBarActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val isWide = maxWidth >= WideTopBarWidth
        TopAppBar(
            title = {
                if (isWide && screen.hasSearch) {
                    WideTopBarTitle(screen, search, actions.onSearch)
                } else if (search.isShown) {
                    SearchField(search)
                } else {
                    ScreenTitle(screen)
                }
            },
            navigationIcon = { BackButton(search, screen, actions) },
            actions = { Actions(search, screen, pin, actions, isWide) },
            colors =
                TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
        )
    }
}

@Composable
private fun BackButton(search: SearchBarState, screen: TopBarScreen, actions: TopBarActions) {
    if (!search.isShown && !screen.isOpened) return
    IconButton(if (search.isShown) actions.onBack else actions.onNavigateBack) {
        Icon(
            painterResource(Res.drawable.ic_arrow_back),
            stringResource(Res.string.navigate_back),
        )
    }
}

@Composable
private fun Actions(
    search: SearchBarState,
    screen: TopBarScreen,
    pin: ScreenPinState,
    actions: TopBarActions,
    isWide: Boolean,
) {
    val isSearching = search.isShown
    if (!isWide && !isSearching && screen.hasSearch) SearchButton(search.scope, actions.onSearch)
    if (!isSearching || isWide) {
        val (inMenu, inBar) = screen.actions.partition { it.isInMenu }
        inBar.forEach { ActionButton(it, isWide) }
        actions.onRefresh?.let { RefreshButton(it) }
        if (inMenu.isNotEmpty()) ActionMenu(inMenu)
    }
    if (pin.isEnabled) PinButton(pin, actions.onPin)
    if (!isSearching && screen.hasSearch) actions.onSettings?.let { SettingsButton(it) }
}

@Composable
private fun ScreenTitle(screen: TopBarScreen) {
    val title = screen.title ?: return
    Text(
        stringResource(title),
        Modifier.semantics { heading() },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun WideTopBarTitle(
    screen: TopBarScreen,
    search: SearchBarState,
    onSearch: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { ScreenTitle(screen) }
        WideSearchPill(search, onSearch, Modifier.weight(2f, fill = false).widthIn(max = 500.dp))
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ActionButton(action: ScreenAction, isWide: Boolean) {
    val title = stringResource(action.title)
    if (isWide) {
        TextButton(action.onClick) { IconAndText(action.icon, title) }
    } else {
        IconButton(action.onClick) { Icon(painterResource(action.icon), title) }
    }
}

@Composable
private fun ActionMenu(actions: List<ScreenAction>) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }) {
            Icon(
                painterResource(Res.drawable.ic_three_dots),
                stringResource(Res.string.more_options),
            )
        }
        DropdownMenu(isOpen, { isOpen = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    { Text(stringResource(action.title)) },
                    {
                        isOpen = false
                        action.onClick()
                    },
                    leadingIcon = { Icon(painterResource(action.icon), contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun RefreshButton(onRefresh: () -> Unit) {
    IconButton(onRefresh) {
        Icon(painterResource(Res.drawable.ic_refresh), stringResource(Res.string.refresh))
    }
}

@Composable
private fun PinButton(pin: ScreenPinState, onPin: () -> Unit) {
    IconButton(onPin) {
        Icon(
            painterResource(if (pin.isPinned) Res.drawable.ic_pinned else Res.drawable.ic_pin),
            stringResource(
                if (pin.isPinned) Res.string.screen_pinned else Res.string.screen_pin,
            ),
        )
    }
}

@Composable
private fun SettingsButton(onSettings: () -> Unit) {
    IconButton(onSettings) {
        Icon(
            painterResource(Res.drawable.ic_player_settings),
            stringResource(Res.string.settings),
        )
    }
}
