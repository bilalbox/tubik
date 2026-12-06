package com.github.libretube.shared.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.clear_history
import com.github.libretube.shared.ui.resources.history_empty
import com.github.libretube.shared.ui.resources.ic_arrow_up_left
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_history
import com.github.libretube.shared.ui.resources.ic_search
import com.github.libretube.shared.ui.theme.MaxContentWidth
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun SearchSuggestionsScreen(
    controller: SearchSuggestionsController,
    host: SearchSuggestionsHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    LaunchedEffect(controller.rows) { gridState.scrollToItem(0) }
    SearchSuggestionsContent(
        controller.rows,
        controller.showsEmptyHistory,
        host,
        controller::forget,
        layout,
        modifier,
        gridState,
    )
}

@Composable
internal fun SearchSuggestionsContent(
    rows: List<SuggestionRow>,
    showsEmptyHistory: Boolean,
    host: SearchSuggestionsHost,
    onForget: (SuggestionRow) -> Unit,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    Surface(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                GridCells.Fixed(1),
                Modifier.widthIn(max = MaxContentWidth).fillMaxHeight(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding),
            ) {
                items(rows, key = { it.query }, contentType = { "suggestion" }) {
                    SuggestionItem(it, host, onForget)
                }
            }
            if (showsEmptyHistory) {
                Text(
                    stringResource(Res.string.history_empty),
                    Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SuggestionItem(
    row: SuggestionRow,
    host: SearchSuggestionsHost,
    onForget: (SuggestionRow) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { host.search(row.query) }.padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(
                if (row.isHistory) Res.drawable.ic_history else Res.drawable.ic_search,
            ),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            row.query,
            Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (row.isHistory) {
            IconButton({ onForget(row) }) {
                Icon(
                    painterResource(Res.drawable.ic_close),
                    stringResource(Res.string.clear_history),
                )
            }
        }
        IconButton({ host.edit(row.query) }) {
            Icon(painterResource(Res.drawable.ic_arrow_up_left), contentDescription = row.query)
        }
    }
}
