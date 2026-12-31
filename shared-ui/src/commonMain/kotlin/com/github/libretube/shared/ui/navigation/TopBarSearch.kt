package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.clear_search
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_download_search
import com.github.libretube.shared.ui.resources.ic_playlist_search
import com.github.libretube.shared.ui.resources.ic_search
import com.github.libretube.shared.ui.resources.search_hint
import com.github.libretube.shared.ui.theme.rememberSyncedText
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val SearchPillShape = RoundedCornerShape(24.dp)

@Composable
internal fun WideSearchPill(
    search: SearchBarState,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(Res.string.search_hint)
    val borderColor =
        if (search.isShown) colors.primary.copy(alpha = 0.6f) else colors.outlineVariant
    Surface(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(SearchPillShape)
            .then(
                if (search.isShown) Modifier
                else
                    Modifier.pointerHoverIcon(PointerIcon.Hand)
                        .clickable(role = Role.Button, onClick = onSearch)
                        .semantics { contentDescription = hint },
            ),
        shape = SearchPillShape,
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(scopeIcon(search.scope)),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.onSurfaceVariant,
            )
            if (search.isShown) {
                SearchField(search)
            } else {
                Text(
                    hint,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun scopeIcon(scope: SearchScope): DrawableResource =
    when (scope) {
        SearchScope.ONLINE -> Res.drawable.ic_search
        SearchScope.PLAYLIST -> Res.drawable.ic_playlist_search
        SearchScope.DOWNLOADS -> Res.drawable.ic_download_search
    }

@Composable
internal fun SearchButton(scope: SearchScope, onSearch: () -> Unit) {
    IconButton(onSearch) {
        Icon(painterResource(scopeIcon(scope)), stringResource(Res.string.search_hint))
    }
}

@Composable
internal fun SearchField(search: SearchBarState) {
    val requester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    SideEffect(search.isFocused) {
        if (search.isFocused) requester.requestFocus() else focusManager.clearFocus()
    }
    // the text also changes without typing, and then the user goes on at its end
    val synced = rememberSyncedText(search.text, search::type)
    val hint = stringResource(Res.string.search_hint)
    BasicTextField(
        synced.state,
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
        onKeyboardAction = { search.submit() },
        inputTransformation = synced.input,
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { field ->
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
        },
    )
}
