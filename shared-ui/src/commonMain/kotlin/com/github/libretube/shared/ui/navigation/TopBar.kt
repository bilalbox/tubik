package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.about
import com.github.libretube.shared.ui.resources.app_name
import com.github.libretube.shared.ui.resources.clear_search
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_download_search
import com.github.libretube.shared.ui.resources.ic_pin
import com.github.libretube.shared.ui.resources.ic_pinned
import com.github.libretube.shared.ui.resources.ic_playlist_search
import com.github.libretube.shared.ui.resources.ic_search
import com.github.libretube.shared.ui.resources.ic_three_dots
import com.github.libretube.shared.ui.resources.more_options
import com.github.libretube.shared.ui.resources.navigate_back
import com.github.libretube.shared.ui.resources.screen_pin
import com.github.libretube.shared.ui.resources.screen_pinned
import com.github.libretube.shared.ui.resources.search_hint
import com.github.libretube.shared.ui.resources.settings
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * @property isEnabled whether the **Screen Pin** is offered at all
 * @property isPinned whether Android keeps the user in the app right now
 */
data class ScreenPinState(val isEnabled: Boolean = false, val isPinned: Boolean = false)

data class TopBarActions(
    val onPin: () -> Unit,
    val onSettings: () -> Unit,
    val onAbout: () -> Unit,
    val onBack: () -> Unit,
    val onSearch: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    search: SearchBarState,
    pin: ScreenPinState,
    actions: TopBarActions,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        {
            if (search.isShown) SearchField(search) else Text(stringResource(Res.string.app_name))
        },
        modifier,
        navigationIcon = {
            if (search.isShown) {
                IconButton(actions.onBack) {
                    Icon(
                        painterResource(Res.drawable.ic_arrow_back),
                        stringResource(Res.string.navigate_back),
                    )
                }
            }
        },
        actions = {
            if (!search.isShown) SearchButton(search.scope, actions.onSearch)
            if (pin.isEnabled) PinButton(pin, actions.onPin)
            Menu(actions)
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
    )
}

@Composable
private fun SearchButton(scope: SearchScope, onSearch: () -> Unit) {
    val icon =
        when (scope) {
            SearchScope.ONLINE -> Res.drawable.ic_search
            SearchScope.PLAYLIST -> Res.drawable.ic_playlist_search
            SearchScope.DOWNLOADS -> Res.drawable.ic_download_search
        }
    IconButton(onSearch) {
        Icon(painterResource(icon), stringResource(Res.string.search_hint))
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
private fun Menu(actions: TopBarActions) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }) {
            Icon(
                painterResource(Res.drawable.ic_three_dots),
                stringResource(Res.string.more_options),
            )
        }
        DropdownMenu(isOpen, { isOpen = false }) {
            listOf(
                    Res.string.settings to actions.onSettings,
                    Res.string.about to actions.onAbout,
                )
                .forEach { (title, action) ->
                    DropdownMenuItem(
                        { Text(stringResource(title)) },
                        {
                            isOpen = false
                            action()
                        },
                    )
                }
        }
    }
}

@Composable
private fun SearchField(search: SearchBarState) {
    val requester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    SideEffect(search.isFocused) {
        if (search.isFocused) requester.requestFocus() else focusManager.clearFocus()
    }
    var value by remember { mutableStateOf(TextFieldValue()) }
    // the text also changes without typing, and then the user goes on at its end
    if (value.text != search.text)
        value = TextFieldValue(search.text, TextRange(search.text.length))
    val hint = stringResource(Res.string.search_hint)
    BasicTextField(
        value,
        {
            val isChanged = it.text != value.text
            value = it
            if (isChanged) search.type(it.text)
        },
        Modifier.fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged {
                if (it.isFocused || hadFocus) search.isFocused = it.isFocused
                hadFocus = it.isFocused
            }
            .semantics { contentDescription = hint },
        textStyle =
            MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { search.submit() },
        singleLine = true,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    ) { field ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (search.text.isEmpty()) {
                    Text(
                        hint,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                    )
                }
                field()
            }
            if (search.text.isNotEmpty()) {
                IconButton({ search.type("") }) {
                    Icon(
                        painterResource(Res.drawable.ic_close),
                        stringResource(Res.string.clear_search),
                    )
                }
            }
        }
    }
}
