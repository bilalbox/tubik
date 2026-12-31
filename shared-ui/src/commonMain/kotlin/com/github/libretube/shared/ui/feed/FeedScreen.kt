package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import com.github.libretube.shared.ui.browse.CardMargin
import com.github.libretube.shared.ui.browse.EmptyText
import com.github.libretube.shared.ui.browse.ListEnd
import com.github.libretube.shared.ui.browse.ListStatus
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.ScreenTabs
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.all_caught_up
import com.github.libretube.shared.ui.resources.episode_marked_watched
import com.github.libretube.shared.ui.resources.episodes
import com.github.libretube.shared.ui.resources.episodes_empty
import com.github.libretube.shared.ui.resources.feed_empty
import com.github.libretube.shared.ui.resources.feed_empty_hint
import com.github.libretube.shared.ui.resources.undo
import com.github.libretube.shared.ui.resources.videos
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.stringResource

internal class FeedActions(
    val change: (FeedChoices) -> Unit,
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

/** @param onHideFilters null while the filters aren't shown */
@Composable
fun FeedScreen(
    controller: FeedController,
    loading: FeedLoading,
    host: FeedHost,
    layout: BrowseLayout,
    onHideFilters: (() -> Unit)?,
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
    UndoSnackbar(controller, snackbar)

    FeedContent(
        FeedState(controller.shown, controller.choices, controller.groups, loading),
        host,
        layout,
        FeedActions(controller::change, controller::markWatched),
        modifier,
        gridState,
        snackbar,
    )

    if (onHideFilters != null) {
        FeedFilterSheet(controller.choices, controller::change, onHideFilters)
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
        Column {
            ScreenTabs(
                listOf(false, true),
                episodes,
                { if (it) Res.string.episodes else Res.string.videos },
                { actions.change(state.choices.copy(episodes = it)) },
            )
            PullToRefreshBox(state.loading.isRefreshing, host::refresh) {
                FeedList(state, host, layout, actions, gridState)
                FeedUpdate(
                    state.loading.progress,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = layout.bottomPadding),
                )
                SnackbarHost(
                    snackbar,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = layout.bottomPadding),
                )
            }
        }
    }
}

@Composable
private fun FeedList(
    state: FeedState,
    host: FeedHost,
    layout: BrowseLayout,
    actions: FeedActions,
    gridState: LazyGridState,
) {
    val episodes = state.choices.episodes
    // cards keep a distance to each other, which is a part of the margin
    val margin = if (episodes) 0.dp else TubikSpacing.Page - CardMargin
    LazyVerticalGrid(
        if (episodes) RowColumns(1) else RowColumns(layout.cardColumns, CardMinWidth),
        Modifier.fillMaxSize(),
        gridState,
        contentPadding =
            PaddingValues(start = margin, end = margin, bottom = layout.bottomPadding + 16.dp),
    ) {
        fullWidth("groups") {
            GroupBar(state, host, actions.change, TubikSpacing.Page - margin)
        }
        if (episodes) {
            items(state.shown.rows, { it.videoId }, contentType = { "episode" }) { row ->
                SwipeToRemove({ actions.markWatched(row) }) { EpisodeRow(row, host, layout.images) }
            }
        } else {
            videos(state.shown, host, layout)
        }
        emptyOrLoading(state, host)
    }
}

private val CardMinWidth = 160.dp

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

private fun LazyGridScope.videos(shown: FeedRows, host: FeedHost, layout: BrowseLayout) {
    if (shown.caughtUpIndex != null) fullWidth("caughtUp") { CaughtUp() }
    items(shown.rows, { it.videoId }, contentType = { "card" }) {
        FeedCard(it, host, layout.images)
    }
}

private fun LazyGridScope.emptyOrLoading(state: FeedState, host: FeedHost) {
    if (state.shown.rows.isNotEmpty()) return
    fullWidth("empty") {
        ListEnd(
            ListStatus(state.isWaiting, state.loading.hasFailed, isEmpty = true),
            host::refresh,
            if (state.choices.episodes) EmptyText(Res.string.episodes_empty)
            else EmptyText(Res.string.feed_empty, Res.string.feed_empty_hint),
        )
    }
}

/** Everything below was already seen. */
@Composable
private fun CaughtUp() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = CardMargin, vertical = TubikSpacing.Md),
        Arrangement.spacedBy(TubikSpacing.Md),
        Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Text(
            stringResource(Res.string.all_caught_up),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        HorizontalDivider(Modifier.weight(1f))
    }
}
