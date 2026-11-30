package com.github.libretube.shared.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.UndoUnsubscribe
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.all
import com.github.libretube.shared.ui.resources.channels
import com.github.libretube.shared.ui.resources.did_you_mean
import com.github.libretube.shared.ui.resources.music_albums
import com.github.libretube.shared.ui.resources.music_artists
import com.github.libretube.shared.ui.resources.music_playlists
import com.github.libretube.shared.ui.resources.music_songs
import com.github.libretube.shared.ui.resources.music_videos
import com.github.libretube.shared.ui.resources.no_search_result
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.showing_results_for
import com.github.libretube.shared.ui.resources.unknown_error
import com.github.libretube.shared.ui.resources.videos
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val PrefetchDistance = 10

internal class SearchActions(val changeFilter: (SearchFilter) -> Unit, val retry: () -> Unit)

internal val SearchFilter.title: StringResource
    get() =
        when (this) {
            SearchFilter.ALL -> Res.string.all
            SearchFilter.VIDEOS -> Res.string.videos
            SearchFilter.CHANNELS -> Res.string.channels
            SearchFilter.PLAYLISTS -> Res.string.playlists
            SearchFilter.MUSIC_SONGS -> Res.string.music_songs
            SearchFilter.MUSIC_VIDEOS -> Res.string.music_videos
            SearchFilter.MUSIC_ALBUMS -> Res.string.music_albums
            SearchFilter.MUSIC_PLAYLISTS -> Res.string.music_playlists
            SearchFilter.MUSIC_ARTISTS -> Res.string.music_artists
        }

@Composable
fun SearchResultsScreen(
    controller: SearchResultsController,
    subscribe: SubscribeController,
    host: SearchResultsHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val snackbar = remember { SnackbarHostState() }
    // only when it changed since the list was last scrolled, not when coming back to it
    var handledRestarts by rememberSaveable { mutableStateOf(controller.restarts) }
    LaunchedEffect(controller.restarts) {
        if (handledRestarts != controller.restarts) gridState.scrollToItem(0)
        handledRestarts = controller.restarts
    }
    LaunchedEffect(controller, gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            // the number of rows also changes when a page is too short to scroll
            (last + PrefetchDistance >= info.totalItemsCount) to controller.state.rows.size
        }
            .collect { (isNearEnd, _) -> if (isNearEnd) controller.loadMore() }
    }
    UndoUnsubscribe(subscribe, snackbar)

    SearchResultsContent(
        controller.state,
        subscribe,
        host,
        layout,
        SearchActions(controller::changeFilter, controller::retry),
        modifier,
        gridState,
        snackbar,
    )
}

@Composable
internal fun SearchResultsContent(
    state: SearchState,
    subscribe: SubscribeController,
    host: SearchResultsHost,
    layout: BrowseLayout,
    actions: SearchActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Surface(modifier.fillMaxSize()) {
        Box {
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
            ) {
                fullWidth("filters") { Filters(state, actions) }
                state.correction?.let { fullWidth("correction") { Correction(it, host) } }
                items(state.rows, { it.key }, contentType = { it.item.type }) {
                    SearchItem(it, subscribe, host, layout.images)
                }
                fullWidth("end") { End(state, actions) }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(bottom = layout.bottomPadding),
            )
        }
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

@Composable
private fun Filters(state: SearchState, actions: SearchActions) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.filters.forEach { filter ->
            FilterChip(
                filter == state.filter,
                { actions.changeFilter(filter) },
                { Text(stringResource(filter.title)) },
            )
        }
    }
}

@Composable
private fun Correction(correction: SearchCorrection, host: SearchResultsHost) {
    val label =
        if (correction.isApplied) Res.string.showing_results_for else Res.string.did_you_mean
    val row = Modifier.fillMaxWidth()
    Row(
        (if (correction.isApplied) row else row.clickable { host.search(correction.query) })
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(correction.query, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun End(state: SearchState, actions: SearchActions) {
    if (!state.isLoading && !state.hasFailed && state.rows.isNotEmpty()) return
    Column(
        Modifier.fillMaxWidth().padding(vertical = if (state.rows.isEmpty()) 64.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.isLoading -> CircularProgressIndicator()
            state.hasFailed -> {
                Text(stringResource(Res.string.unknown_error))
                TextButton(actions.retry) { Text(stringResource(Res.string.retry)) }
            }
            else -> Text(stringResource(Res.string.no_search_result))
        }
    }
}
