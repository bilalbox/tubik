package com.github.libretube.shared.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.EmptyText
import com.github.libretube.shared.ui.browse.ListEnd
import com.github.libretube.shared.ui.browse.ListStatus
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OrderMenu
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.SectionHeading
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alphabetic
import com.github.libretube.shared.ui.resources.alphabetic_reversed
import com.github.libretube.shared.ui.resources.createPlaylist
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.follow_series
import com.github.libretube.shared.ui.resources.ic_add
import com.github.libretube.shared.ui.resources.ic_arrow_right
import com.github.libretube.shared.ui.resources.ic_bookmark
import com.github.libretube.shared.ui.resources.ic_bookmark_outlined
import com.github.libretube.shared.ui.resources.ic_download
import com.github.libretube.shared.ui.resources.ic_history
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.most_recent
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.playlists_empty
import com.github.libretube.shared.ui.resources.series
import com.github.libretube.shared.ui.resources.series_empty_hint
import com.github.libretube.shared.ui.resources.series_unwatched_count
import com.github.libretube.shared.ui.resources.unfollow_series
import com.github.libretube.shared.ui.resources.watch_history
import com.github.libretube.shared.ui.theme.TubikSpacing
import java.text.NumberFormat
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

internal val PlaylistOrder.title: StringResource
    get() =
        when (this) {
            PlaylistOrder.OLDEST -> Res.string.least_recent
            PlaylistOrder.NEWEST -> Res.string.most_recent
            PlaylistOrder.ALPHABETIC -> Res.string.alphabetic
            PlaylistOrder.ALPHABETIC_REVERSED -> Res.string.alphabetic_reversed
        }

@Composable
fun LibraryScreen(
    controller: LibraryController,
    host: LibraryHost,
    layout: BrowseLayout,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    LibraryContent(
        controller.state,
        controller.order,
        host,
        layout,
        LibraryActions(
            reload = controller::reload,
            changeOrder = controller::changeOrder,
            toggleFollowed = controller::toggleFollowed,
        ),
        modifier,
        gridState,
    )
}

internal class LibraryActions(
    val reload: () -> Unit,
    val changeOrder: (PlaylistOrder) -> Unit,
    val toggleFollowed: (SeriesRow) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryContent(
    state: LibraryState,
    order: PlaylistOrder,
    host: LibraryHost,
    layout: BrowseLayout,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    Surface(modifier.fillMaxSize()) {
        PullToRefreshBox(state.isLoading, actions.reload) {
            LazyVerticalGrid(
                RowColumns(layout.columns),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = PaddingValues(bottom = layout.bottomPadding + 16.dp),
            ) {
                links(host, layout.hasDownloadsTab)
                fullWidth("playlists") {
                    PlaylistsHeading(
                        order.takeIf { state.playlists.isNotEmpty() },
                        actions.changeOrder,
                        host::createPlaylist,
                    )
                }
                playlists(state, host, layout, actions.reload)
                series(state, host, layout, actions.toggleFollowed)
            }
        }
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

private fun LazyGridScope.series(
    state: LibraryState,
    host: LibraryHost,
    layout: BrowseLayout,
    onToggleFollow: (SeriesRow) -> Unit,
) {
    fullWidth("seriesTitle") { SectionHeading(stringResource(Res.string.series)) }
    if (state.series.isEmpty() && !state.isLoading) {
        fullWidth("seriesHint") { Hint(stringResource(Res.string.series_empty_hint)) }
    }
    items(state.series, { "series ${it.series.playlistId}" }, contentType = { "row" }) { row ->
        MediaRow(
            seriesContent(row),
            layout.images,
            { host.openSeries(row.series) },
            { host.showSeriesOptions(row.series) },
            trailing = {
                IconButton({ onToggleFollow(row) }) {
                    Icon(
                        painterResource(
                            if (row.isFollowed) Res.drawable.ic_bookmark
                            else Res.drawable.ic_bookmark_outlined,
                        ),
                        stringResource(
                            if (row.isFollowed) Res.string.unfollow_series
                            else Res.string.follow_series,
                        ),
                    )
                }
            },
        )
    }
}

@Composable
private fun seriesContent(row: SeriesRow): MediaRowContent {
    val unwatched = row.summary?.unwatched ?: 0
    val count =
        if (unwatched > 0) {
            pluralStringResource(Res.plurals.series_unwatched_count, unwatched, unwatched)
        } else null
    val formatter = remember { NumberFormat.getIntegerInstance() }
    return MediaRowContent(
        title = row.series.playlistName.orEmpty(),
        details = listOf(listOfNotNull(row.series.uploader, count).joinToString(" · ")),
        thumbnailUrl = row.series.thumbnailUrl,
        badge = formatter.format(row.series.videos),
        hasDot = row.summary?.hasNewEpisode == true,
    )
}

private fun LazyGridScope.playlists(
    state: LibraryState,
    host: LibraryHost,
    layout: BrowseLayout,
    onReload: () -> Unit,
) {
    if (state.failed) {
        fullWidth("failed") {
            ListEnd(ListStatus(false, hasFailed = true, false), onReload, NoPlaylists)
        }
    } else if (state.playlists.isEmpty() && !state.isLoading) {
        fullWidth("empty") { Hint(stringResource(NoPlaylists.title)) }
    }
    items(state.playlists, { "playlist ${it.id}" }, contentType = { "row" }) { playlist ->
        val formatter = remember { NumberFormat.getIntegerInstance() }
        MediaRow(
            MediaRowContent(
                title = playlist.name.orEmpty(),
                details = listOfNotNull(playlist.shortDescription),
                thumbnailUrl = playlist.thumbnail,
                badge = formatter.format(playlist.videos),
            ),
            layout.images,
            { host.openPlaylist(playlist) },
            { host.showPlaylistOptions(playlist) },
        )
    }
}

private fun LazyGridScope.links(host: LibraryHost, hasDownloadsTab: Boolean) {
    if (!hasDownloadsTab) {
        fullWidth("downloads") {
            Link(Res.string.downloads, Res.drawable.ic_download, host::openDownloads)
        }
    }
    if (host.showsWatchHistory) {
        fullWidth("history") {
            Link(Res.string.watch_history, Res.drawable.ic_history, host::openWatchHistory)
        }
    }
}

/** Leads to another list. */
@Composable
private fun Link(title: StringResource, icon: DrawableResource, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = TubikSpacing.Page, vertical = TubikSpacing.Sm),
        Arrangement.spacedBy(TubikSpacing.Lg),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color)
        Text(
            stringResource(title),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Icon(painterResource(Res.drawable.ic_arrow_right), contentDescription = null, tint = color)
    }
}

private val NoPlaylists = EmptyText(Res.string.playlists_empty)

@Composable
private fun PlaylistsHeading(
    order: PlaylistOrder?,
    onChangeOrder: (PlaylistOrder) -> Unit,
    onCreatePlaylist: () -> Unit,
) {
    SectionHeading(stringResource(Res.string.playlists)) {
        if (order != null) OrderMenu(PlaylistOrder.entries, order, { it.title }, onChangeOrder)
        IconButton(onCreatePlaylist) {
            Icon(painterResource(Res.drawable.ic_add), stringResource(Res.string.createPlaylist))
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
