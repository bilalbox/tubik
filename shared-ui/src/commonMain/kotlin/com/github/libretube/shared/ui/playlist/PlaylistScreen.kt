package com.github.libretube.shared.ui.playlist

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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.db.obj.SeriesOrder
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OnNearEnd
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.successfully_removed_from_playlist
import com.github.libretube.shared.ui.resources.undo
import com.github.libretube.shared.ui.resources.unknown_error
import org.jetbrains.compose.resources.stringResource

private const val MaxTitleLength = 50

internal class PlaylistUiActions(
    val toggleFollowed: () -> Unit,
    val changeOrder: (SeriesOrder) -> Unit,
    val changeSort: (PlaylistSort) -> Unit,
    val remove: (PlaylistRow) -> Unit,
    val retry: () -> Unit,
)

@Composable
fun PlaylistScreen(
    controller: PlaylistController,
    host: PlaylistHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val snackbar = remember { SnackbarHostState() }
    OnNearEnd(
        gridState,
        { controller.state.playlist to controller.state.rows.size },
        controller::loadMore,
    )
    UndoRemove(controller, snackbar)

    PlaylistContent(
        controller.state,
        host,
        layout,
        PlaylistUiActions(
            controller::toggleFollowed,
            controller::changeOrder,
            controller::changeSort,
            controller::remove,
            controller::retry,
        ),
        modifier,
        gridState,
        snackbar,
    )
}

@Composable
private fun UndoRemove(controller: PlaylistController, snackbar: SnackbarHostState) {
    val removed = controller.undoable ?: return
    val title = removed.row.item.title.orEmpty()
    val short = if (title.length > MaxTitleLength) title.take(MaxTitleLength) + "…" else title
    val message = stringResource(Res.string.successfully_removed_from_playlist, short)
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(removed) {
        val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) controller.undo()
        else controller.onUndoDismissed(removed)
    }
}

@Composable
internal fun PlaylistContent(
    state: PlaylistState,
    host: PlaylistHost,
    layout: BrowseLayout,
    actions: PlaylistUiActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val rows = remember(state) { state.shown }
    val playlist = state.playlist
    Surface(modifier.fillMaxSize()) {
        Box {
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
            ) {
                if (playlist != null) {
                    fullWidth("header") {
                        PlaylistHeader(state, playlist, host, actions, layout.images)
                    }
                }
                items(rows, { it.key }, contentType = { "video" }) { row ->
                    if (state.isOwn) {
                        SwipeToRemove({ actions.remove(row) }) { Video(row, host, layout.images) }
                    } else Video(row, host, layout.images)
                }
                fullWidth("end") { End(state, rows.isEmpty(), actions) }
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
private fun Video(row: PlaylistRow, host: PlaylistHost, images: MediaImages?) {
    val item = row.item
    MediaRow(
        MediaRowContent(
            title = item.title.orEmpty(),
            details = listOf(host.details(item), item.uploaderName.orEmpty()),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item),
            progress = watchedPart(row.positionMillis, item.duration),
            isDownloaded = row.isDownloaded,
        ),
        images,
        { host.play(row) },
        { host.showOptions(row) },
    )
}

@Composable
private fun End(state: PlaylistState, isEmpty: Boolean, actions: PlaylistUiActions) {
    val isReloading = state.isLoading && state.isOwn && state.playlist != null
    val showsNothing = !state.isLoading && !state.hasFailed && !isEmpty
    if (isReloading || showsNothing) return
    Column(
        Modifier.fillMaxWidth().padding(vertical = if (isEmpty) 64.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.isLoading -> CircularProgressIndicator()
            state.hasFailed -> {
                Text(stringResource(Res.string.unknown_error))
                TextButton(actions.retry) { Text(stringResource(Res.string.retry)) }
            }
            else -> Text(stringResource(Res.string.emptyList))
        }
    }
}
