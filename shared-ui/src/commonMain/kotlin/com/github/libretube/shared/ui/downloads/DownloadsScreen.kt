package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.browse.EmptyText
import com.github.libretube.shared.ui.browse.ListEnd
import com.github.libretube.shared.ui.browse.ListStatus
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.ScreenTabs
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.delete
import com.github.libretube.shared.ui.resources.deletePlaylist
import com.github.libretube.shared.ui.resources.delete_all
import com.github.libretube.shared.ui.resources.delete_only_watched_videos
import com.github.libretube.shared.ui.resources.delete_playlist_include_vidoes
import com.github.libretube.shared.ui.resources.downloads_empty
import com.github.libretube.shared.ui.resources.downloads_empty_hint
import com.github.libretube.shared.ui.resources.irreversible
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsScreen(
    controller: DownloadsController,
    host: DownloadsHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    var deletion by remember { mutableStateOf<Deletion?>(null) }
    DownloadsContent(
        controller.state,
        host,
        layout,
        DownloadsActions(
            controller::selectTab,
            DownloadsOrder(controller::changeSort, controller::sortPlaylists),
            controller::openPlaylist,
            DownloadsResume(controller::toggle, controller::resumeAll),
            controller::load,
        ) {
            deletion = it
        },
        modifier,
        gridState,
    )
    deletion?.let { DeleteDialog(it, controller) { deletion = null } }
    if (controller.confirmsDeleteAll) {
        ConfirmDialog(
            stringResource(Res.string.delete_all),
            { controller.deleteAll(onlyWatched = it) },
            { controller.confirmsDeleteAll = false },
            choice = stringResource(Res.string.delete_only_watched_videos),
        )
    }
}

@Composable
private fun DeleteDialog(
    deletion: Deletion,
    controller: DownloadsController,
    onDismiss: () -> Unit,
) {
    when (deletion) {
        is Deletion.Video ->
            ConfirmDialog(
                stringResource(Res.string.delete),
                { controller.delete(deletion.row) },
                onDismiss,
                text = stringResource(Res.string.irreversible),
            )
        is Deletion.Playlist ->
            ConfirmDialog(
                stringResource(Res.string.deletePlaylist),
                { controller.deletePlaylist(deletion.row, includeVideos = it) },
                onDismiss,
                choice = stringResource(Res.string.delete_playlist_include_vidoes),
            )
    }
}

@Composable
internal fun DownloadsContent(
    state: DownloadsState,
    host: DownloadsHost,
    layout: BrowseLayout,
    actions: DownloadsActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val rows = remember(state) { if (state.showsPlaylists) emptyList() else state.shown }
    val playlists =
        remember(state) {
            if (state.showsPlaylists) state.shownPlaylists else emptyList()
        }
    Surface(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            RowColumns(layout.columns),
            Modifier.fillMaxSize(),
            gridState,
            contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
        ) {
            stickyHeader("tabs", "tabs") { _ ->
                ScreenTabs(DownloadTab.entries, state.tab, { it.title }, actions.selectTab)
            }
            if (rows.isNotEmpty() || playlists.isNotEmpty() || state.playlist != null) {
                fullWidth("header") { DownloadsHeader(state, actions) { host.shuffle(state) } }
            }
            items(rows, { it.id }, contentType = { "video" }) {
                DownloadItem(it, state, host, layout.images, actions)
            }
            items(playlists, { "playlist ${it.id}" }, contentType = { "playlist" }) {
                DownloadPlaylistItem(it, layout.images, actions)
            }
            if (rows.isEmpty() && playlists.isEmpty()) {
                fullWidth("empty") { Empty(state, actions) }
            }
        }
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

@Composable
private fun Empty(state: DownloadsState, actions: DownloadsActions) =
    ListEnd(
        ListStatus(state.isLoading, state.hasFailed, isEmpty = true),
        actions.retry,
        EmptyText(Res.string.downloads_empty, Res.string.downloads_empty_hint),
    )
