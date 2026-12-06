package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.delete
import com.github.libretube.shared.ui.resources.deletePlaylist
import com.github.libretube.shared.ui.resources.delete_all
import com.github.libretube.shared.ui.resources.delete_only_watched_videos
import com.github.libretube.shared.ui.resources.delete_playlist_include_vidoes
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_shuffle
import com.github.libretube.shared.ui.resources.irreversible
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.shuffle
import com.github.libretube.shared.ui.resources.unknown_error
import org.jetbrains.compose.resources.painterResource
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
        Deletion.All ->
            ConfirmDialog(
                stringResource(Res.string.delete_all),
                { controller.deleteAll(onlyWatched = it) },
                onDismiss,
                choice = stringResource(Res.string.delete_only_watched_videos),
            )
    }
}

private val WideDownloadsWidth = 720.dp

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
        remember(state.showsPlaylists, state.shownPlaylists) {
            if (state.showsPlaylists) state.shownPlaylists else emptyList()
        }
    Surface(modifier.fillMaxSize()) {
        BoxWithConstraints {
            val isWide = maxWidth >= WideDownloadsWidth
            val bottomClearance = if (isWide) 16.dp else 144.dp
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + bottomClearance),
            ) {
                stickyHeader("tabs", "tabs") { DownloadTabs(state, actions) }
                if (rows.isNotEmpty() || playlists.isNotEmpty() || state.playlist != null) {
                    fullWidth("header") {
                        DownloadsHeader(state, actions, host, showInlineActions = isWide)
                    }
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
            if (rows.isNotEmpty() && !isWide) {
                Buttons(
                    state,
                    host,
                    actions,
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = layout.bottomPadding + 16.dp),
                )
            }
        }
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

@Composable
private fun Buttons(
    state: DownloadsState,
    host: DownloadsHost,
    actions: DownloadsActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier,
        Arrangement.spacedBy(8.dp),
        Alignment.End,
    ) {
        SmallFloatingActionButton({ actions.confirmDeletion(Deletion.All) }) {
            Icon(painterResource(Res.drawable.ic_delete), stringResource(Res.string.delete_all))
        }
        FloatingActionButton({ host.shuffle(state) }) {
            Icon(painterResource(Res.drawable.ic_shuffle), stringResource(Res.string.shuffle))
        }
    }
}

@Composable
private fun Empty(state: DownloadsState, actions: DownloadsActions) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 64.dp),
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
