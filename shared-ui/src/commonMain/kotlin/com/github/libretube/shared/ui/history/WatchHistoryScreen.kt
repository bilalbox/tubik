package com.github.libretube.shared.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.browse.EmptyText
import com.github.libretube.shared.ui.browse.ListEnd
import com.github.libretube.shared.ui.browse.ListStatus
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.also_clear_watch_positions
import com.github.libretube.shared.ui.resources.clear_history
import com.github.libretube.shared.ui.resources.continue_watching
import com.github.libretube.shared.ui.resources.finished
import com.github.libretube.shared.ui.resources.history_empty
import com.github.libretube.shared.ui.resources.history_empty_hint
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.live
import com.github.libretube.shared.ui.resources.play_all
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val PrefetchDistance = 20

internal data class WatchHistoryState(
    val rows: List<HistoryRow>,
    val isLoading: Boolean,
    val status: WatchHistoryStatus,
)

internal class WatchHistoryActions(
    val changeStatus: (continueWatching: Boolean, finished: Boolean) -> Unit,
    val remove: (HistoryRow) -> Unit,
)

@Composable
fun WatchHistoryScreen(
    controller: WatchHistoryController,
    host: WatchHistoryHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    LaunchedEffect(controller, gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            // the number of rows also changes when a page is too short to scroll
            (last + PrefetchDistance >= info.totalItemsCount) to controller.rows.size
        }
            .collect { (isNearEnd, _) -> if (isNearEnd) controller.loadMore() }
    }

    WatchHistoryContent(
        WatchHistoryState(controller.rows, controller.isLoading, controller.status),
        host,
        layout,
        WatchHistoryActions(controller::changeStatus, controller::remove),
        modifier,
        gridState,
    )

    if (controller.confirmsClear) {
        ConfirmDialog(
            title = stringResource(Res.string.clear_history),
            onConfirm = {
                controller.confirmsClear = false
                controller.clear(it)
            },
            onDismiss = { controller.confirmsClear = false },
            choice = stringResource(Res.string.also_clear_watch_positions),
        )
    }
}

@Composable
internal fun WatchHistoryContent(
    state: WatchHistoryState,
    host: WatchHistoryHost,
    layout: BrowseLayout,
    actions: WatchHistoryActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    Surface(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            RowColumns(layout.columns),
            Modifier.fillMaxSize(),
            gridState,
            contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
        ) {
            item("filters", { GridItemSpan(maxLineSpan) }) {
                Filters(state, actions) { host.playAll(state.rows) }
            }
            items(state.rows, { it.videoId }, contentType = { "row" }) { row ->
                DismissibleRow(row, host, layout, actions.remove)
            }
            if (state.rows.isEmpty()) {
                item("empty", { GridItemSpan(maxLineSpan) }) {
                    ListEnd(
                        ListStatus(state.isLoading, hasFailed = false, isEmpty = true),
                        onRetry = {},
                        EmptyText(Res.string.history_empty, Res.string.history_empty_hint),
                    )
                }
            }
        }
    }
}

@Composable
private fun Filters(
    state: WatchHistoryState,
    actions: WatchHistoryActions,
    onPlayAll: () -> Unit,
) {
    val continues = state.status != WatchHistoryStatus.FINISHED
    val finished = state.status != WatchHistoryStatus.CONTINUE_WATCHING
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                continues,
                { actions.changeStatus(!continues, finished) },
                { Text(stringResource(Res.string.continue_watching)) },
            )
            FilterChip(
                finished,
                { actions.changeStatus(continues, !finished) },
                { Text(stringResource(Res.string.finished)) },
            )
        }
        if (state.rows.isNotEmpty()) {
            FilledTonalIconButton(onPlayAll) {
                Icon(painterResource(Res.drawable.ic_play), stringResource(Res.string.play_all))
            }
        }
    }
}

@Composable
private fun DismissibleRow(
    row: HistoryRow,
    host: WatchHistoryHost,
    layout: BrowseLayout,
    onRemove: (HistoryRow) -> Unit,
) {
    SwipeToRemove({ onRemove(row) }) {
        val video = row.video
        MediaRow(
            MediaRowContent(
                title = video.title.orEmpty(),
                details =
                    listOfNotNull(
                        video.uploaderName,
                        host.formatDate(video.uploaded).takeIf { !video.isLive },
                    ),
                thumbnailUrl = video.thumbnail,
                badge =
                    video.duration?.let {
                        if (it < 0) stringResource(Res.string.live) else formatDuration(it)
                    },
                progress = watchedPart(row.positionMillis, video.duration),
                isDownloaded = row.isDownloaded,
            ),
            layout.images,
            { host.open(row) },
            { host.showOptions(row) },
            trailing = { ChannelAvatar(row, host, layout) },
        )
    }
}

@Composable
private fun ChannelAvatar(row: HistoryRow, host: WatchHistoryHost, layout: BrowseLayout) {
    val avatar = row.video.uploaderAvatar
    if (avatar != null) {
        Avatar(
            avatar,
            row.video.uploaderName.orEmpty(),
            layout.images,
            { host.openChannel(row) },
        )
    }
}
