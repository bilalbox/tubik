package com.github.libretube.shared.ui.feed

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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.all_caught_up
import com.github.libretube.shared.ui.resources.all_caught_up_summary
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.episode_marked_watched
import com.github.libretube.shared.ui.resources.episodes_empty
import com.github.libretube.shared.ui.resources.undo
import org.jetbrains.compose.resources.stringResource

internal class FeedActions(
    val change: (FeedChoices) -> Unit,
    val showFilters: () -> Unit,
    val markWatched: (FeedRow) -> Unit,
)

/** What [FeedContent] shows. */
internal data class FeedState(
    val shown: FeedRows,
    val choices: FeedChoices,
    val groups: FeedGroups = FeedGroups(),
    val loading: FeedLoading = FeedLoading(),
) {
    /** Whether an empty list only means that nothing has arrived yet. */
    val isWaiting: Boolean
        get() = loading.isLoading || (!shown.isLoaded && !loading.hasFailed)
}

@Composable
fun FeedScreen(
    controller: FeedController,
    loading: FeedLoading,
    host: FeedHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    var showsFilters by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // only when it changed since the list was last scrolled, not when coming back to it
    var handledRestarts by rememberSaveable { mutableStateOf(controller.restarts) }
    LaunchedEffect(controller.restarts) {
        if (handledRestarts != controller.restarts) gridState.scrollToItem(0)
        handledRestarts = controller.restarts
    }
    UndoSnackbar(controller, snackbar)

    FeedContent(
        FeedState(controller.shown, controller.choices, controller.groups, loading),
        host,
        layout,
        FeedActions(controller::change, { showsFilters = true }, controller::markWatched),
        modifier,
        gridState,
        snackbar,
    )

    if (showsFilters) {
        FeedFilterSheet(controller.choices, controller::change, { showsFilters = false })
    }
}

@Composable
private fun UndoSnackbar(controller: FeedController, snackbar: SnackbarHostState) {
    val message = stringResource(Res.string.episode_marked_watched)
    val undo = stringResource(Res.string.undo)
    val undoable = controller.undoable
    LaunchedEffect(undoable) {
        if (undoable == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) controller.undo()
        else controller.onUndoDismissed(undoable)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedContent(
    state: FeedState,
    host: FeedHost,
    layout: BrowseLayout,
    actions: FeedActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val episodes = state.choices.episodes
    Surface(modifier.fillMaxSize()) {
        PullToRefreshBox(state.loading.isRefreshing, host::refresh) {
            LazyVerticalGrid(
                if (episodes) RowColumns(1) else RowColumns(layout.cardColumns, CardMinWidth),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
            ) {
                fullWidth("header") { FeedHeader(state, host, actions) }
                if (episodes) {
                    items(state.shown.rows, { it.videoId }, contentType = { "episode" }) { row ->
                        SwipeToRemove({ actions.markWatched(row) }) {
                            EpisodeRow(row, host, layout.images)
                        }
                    }
                } else {
                    videos(state.shown, host, layout)
                }
                emptyOrLoading(state)
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(bottom = layout.bottomPadding),
            )
        }
    }
}

private val CardMinWidth = 160.dp

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

private fun LazyGridScope.videos(shown: FeedRows, host: FeedHost, layout: BrowseLayout) {
    val newRows = shown.caughtUpIndex?.let(shown.rows::take).orEmpty()
    items(newRows, { it.videoId }, contentType = { "card" }) {
        FeedCard(it, host, layout.images)
    }
    if (shown.caughtUpIndex != null) fullWidth("caughtUp") { CaughtUp() }
    items(shown.rows.drop(newRows.size), { it.videoId }, contentType = { "card" }) {
        FeedCard(it, host, layout.images)
    }
}

private fun LazyGridScope.emptyOrLoading(state: FeedState) {
    if (state.shown.rows.isNotEmpty()) return
    fullWidth("empty") {
        Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), Alignment.Center) {
            when {
                state.isWaiting -> CircularProgressIndicator()
                state.choices.episodes -> Text(stringResource(Res.string.episodes_empty))
                else -> Text(stringResource(Res.string.emptyList))
            }
        }
    }
}

@Composable
private fun CaughtUp() {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.all_caught_up),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            stringResource(Res.string.all_caught_up_summary),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
