package com.github.libretube.shared.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.also_clear_watch_positions
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.clear_history
import com.github.libretube.shared.ui.resources.continue_watching
import com.github.libretube.shared.ui.resources.finished
import com.github.libretube.shared.ui.resources.history_empty
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.live
import com.github.libretube.shared.ui.resources.okay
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
    val clear: () -> Unit,
)

@Composable
fun WatchHistoryScreen(
    controller: WatchHistoryController,
    host: WatchHistoryHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    var confirmsClear by remember { mutableStateOf(false) }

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
        WatchHistoryActions(controller::changeStatus, controller::remove) { confirmsClear = true },
        modifier,
        gridState,
    )

    if (confirmsClear) {
        ClearDialog(
            onClear = {
                confirmsClear = false
                controller.clear(it)
            },
            onDismiss = { confirmsClear = false },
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
        Box {
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 88.dp),
            ) {
                item("filters", { GridItemSpan(maxLineSpan) }) { Filters(state, actions) }
                items(state.rows, { it.videoId }, contentType = { "row" }) { row ->
                    DismissibleRow(row, host, layout, actions.remove)
                }
            }
            EmptyOrLoading(state)
            if (state.rows.isNotEmpty()) {
                FloatingActionButton(
                    { host.playAll(state.rows) },
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = layout.bottomPadding + 16.dp),
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_play),
                        stringResource(Res.string.play_all),
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.EmptyOrLoading(state: WatchHistoryState) {
    if (state.rows.isNotEmpty()) return
    if (state.isLoading) {
        CircularProgressIndicator(Modifier.align(Alignment.Center))
    } else {
        Text(
            stringResource(Res.string.history_empty),
            Modifier.align(Alignment.Center),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Filters(state: WatchHistoryState, actions: WatchHistoryActions) {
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
            IconButton(actions.clear) {
                Icon(
                    painterResource(Res.drawable.ic_delete),
                    stringResource(Res.string.clear_history),
                )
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
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state,
        backgroundContent = {},
        onDismiss = { if (it != SwipeToDismissBoxValue.Settled) onRemove(row) },
    ) {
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

@Composable
private fun ClearDialog(onClear: (alsoPositions: Boolean) -> Unit, onDismiss: () -> Unit) {
    var alsoPositions by remember { mutableStateOf(false) }
    AlertDialog(
        onDismiss,
        {
            TextButton({ onClear(alsoPositions) }) { Text(stringResource(Res.string.okay)) }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
        title = { Text(stringResource(Res.string.clear_history)) },
        text = {
            Row(
                Modifier.fillMaxWidth().clickable { alsoPositions = !alsoPositions },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(alsoPositions, { alsoPositions = it })
                Text(stringResource(Res.string.also_clear_watch_positions))
            }
        },
    )
}
