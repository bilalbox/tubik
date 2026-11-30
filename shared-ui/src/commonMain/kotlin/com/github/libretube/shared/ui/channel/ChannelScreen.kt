package com.github.libretube.shared.ui.channel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.OnNearEnd
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.albums
import com.github.libretube.shared.ui.resources.channel_not_allowed
import com.github.libretube.shared.ui.resources.courses
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.livestreams
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.podcasts
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.unknown_error
import com.github.libretube.shared.ui.resources.videos
import com.github.libretube.shared.ui.resources.yt_shorts
import com.github.libretube.shared.ui.search.SearchItem
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun ChannelScreen(
    controller: ChannelController,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: ChannelHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    OnNearEnd(
        gridState,
        { controller.tab to controller.tab?.state?.rows?.size },
        { controller.tab?.loadMore() },
    )
    UndoUnsubscribe(subscribe, snackbar)

    ChannelContent(
        controller.state,
        controller.tab?.state ?: ChannelTabState(),
        subscribe,
        rules,
        host,
        layout,
        ChannelUiActions(controller::refresh, { controller.tab?.retry() }) {
            controller.selectTab(it)
            // a tab starts at its top, but the header stays if it is visible
            if (gridState.firstVisibleItemIndex > 0) scope.launch { gridState.scrollToItem(1) }
        },
        modifier,
        gridState,
        snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelContent(
    state: ChannelState,
    tab: ChannelTabState,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: ChannelHost,
    layout: BrowseLayout,
    actions: ChannelUiActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val details = state.details
    Surface(modifier.fillMaxSize()) {
        PullToRefreshBox(state.isLoading && details != null, actions.refresh) {
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
            ) {
                if (details == null) {
                    fullWidth("message") { Message(state, actions) }
                } else {
                    fullWidth("header") {
                        ChannelHeader(details, subscribe, rules, host, layout.images)
                    }
                    stickyHeader("tabs", "tabs") { Tabs(details, state.selectedTab, actions) }
                    items(tab.rows, { it.key }, contentType = { it.item.type }) {
                        SearchItem(
                            it,
                            subscribe,
                            host,
                            layout.images,
                            showsUploader = !it.item.isFrom(details.id),
                        )
                    }
                    fullWidth("end") { End(tab, actions.retryTab) }
                }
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
private fun Message(state: ChannelState, actions: ChannelUiActions) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.isNotAllowed -> Text(stringResource(Res.string.channel_not_allowed))
            state.hasFailed -> {
                Text(stringResource(Res.string.unknown_error))
                TextButton(actions.refresh) { Text(stringResource(Res.string.retry)) }
            }
            else -> CircularProgressIndicator()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(details: ChannelDetails, selected: Int, actions: ChannelUiActions) {
    PrimaryScrollableTabRow(selected, edgePadding = 0.dp) {
        details.tabs.forEachIndexed { index, tab ->
            Tab(
                index == selected,
                { actions.selectTab(index) },
                text = { Text(tabTitle(tab.name)) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun tabTitle(name: String): String {
    val title =
        when (name) {
            "videos" -> Res.string.videos
            "shorts" -> Res.string.yt_shorts
            "livestreams" -> Res.string.livestreams
            "playlists" -> Res.string.playlists
            "albums" -> Res.string.albums
            "podcasts" -> Res.string.podcasts
            "courses" -> Res.string.courses
            else -> null
        }
    return title?.let { stringResource(it) } ?: name.replaceFirstChar(Char::titlecase)
}

@Composable
private fun End(tab: ChannelTabState, retry: () -> Unit) {
    if (!tab.isLoading && !tab.hasFailed && tab.rows.isNotEmpty()) return
    Box(
        Modifier.fillMaxWidth().padding(vertical = if (tab.rows.isEmpty()) 64.dp else 16.dp),
        Alignment.Center,
    ) {
        when {
            tab.isLoading -> CircularProgressIndicator()
            tab.hasFailed ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.unknown_error))
                    TextButton(retry) { Text(stringResource(Res.string.retry)) }
                }
            else -> Text(stringResource(Res.string.emptyList))
        }
    }
}
