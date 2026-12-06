package com.github.libretube.shared.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.RowColumns
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alphabetic
import com.github.libretube.shared.ui.resources.alphabetic_reversed
import com.github.libretube.shared.ui.resources.createPlaylist
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.follow_series
import com.github.libretube.shared.ui.resources.ic_add
import com.github.libretube.shared.ui.resources.ic_bookmark
import com.github.libretube.shared.ui.resources.ic_bookmark_outlined
import com.github.libretube.shared.ui.resources.ic_download
import com.github.libretube.shared.ui.resources.ic_history
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.most_recent
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.series
import com.github.libretube.shared.ui.resources.series_empty_hint
import com.github.libretube.shared.ui.resources.series_unwatched_count
import com.github.libretube.shared.ui.resources.unfollow_series
import com.github.libretube.shared.ui.resources.unknown_error
import com.github.libretube.shared.ui.resources.watch_history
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
    var choosesOrder by remember { mutableStateOf(false) }

    LibraryContent(
        controller.state,
        controller.order,
        host,
        layout,
        LibraryActions(
            reload = controller::reload,
            chooseOrder = { choosesOrder = true },
            toggleFollowed = controller::toggleFollowed,
        ),
        modifier,
        gridState,
    )

    if (choosesOrder) {
        OptionsSheet(
            stringResource(Res.string.playlists),
            PlaylistOrder.entries.map { SheetItem(it.title) { controller.changeOrder(it) } },
            { choosesOrder = false },
        )
    }
}

internal class LibraryActions(
    val reload: () -> Unit,
    val chooseOrder: () -> Unit,
    val toggleFollowed: (SeriesRow) -> Unit,
)

private val WideLibraryWidth = 720.dp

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
        BoxWithConstraints {
            val isWide = maxWidth >= WideLibraryWidth
            val bottomClearance = if (isWide) 16.dp else FabClearance
            PullToRefreshBox(state.isLoading, actions.reload) {
                LazyVerticalGrid(
                    RowColumns(layout.columns),
                    Modifier.fillMaxSize(),
                    gridState,
                    contentPadding = PaddingValues(bottom = layout.bottomPadding + bottomClearance),
                ) {
                    fullWidth("shortcuts") { Shortcuts(host, isWide) }
                    fullWidth("playlists") {
                        PlaylistsHeader(
                            order.takeIf { state.playlists.isNotEmpty() },
                            actions.chooseOrder,
                            onCreatePlaylist = host::createPlaylist.takeIf { isWide },
                        )
                    }
                    playlists(state, host, layout)
                    series(state, host, layout, actions.toggleFollowed)
                }
                if (!isWide) {
                    FloatingActionButton(
                        host::createPlaylist,
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = layout.bottomPadding + 16.dp),
                    ) {
                        Icon(
                            painterResource(Res.drawable.ic_add),
                            stringResource(Res.string.createPlaylist),
                        )
                    }
                }
            }
        }
    }
}

private val FabClearance = 88.dp

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }
}

private fun LazyGridScope.series(
    state: LibraryState,
    host: LibraryHost,
    layout: BrowseLayout,
    onToggleFollow: (SeriesRow) -> Unit,
) {
    fullWidth("seriesTitle") { SectionTitle(stringResource(Res.string.series)) }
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

private fun LazyGridScope.playlists(state: LibraryState, host: LibraryHost, layout: BrowseLayout) {
    if (state.failed) fullWidth("failed") { Hint(stringResource(Res.string.unknown_error)) }
    if (state.playlists.isEmpty() && !state.isLoading && !state.failed) {
        fullWidth("empty") { Hint(stringResource(Res.string.emptyList)) }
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

@Composable
private fun Shortcuts(host: LibraryHost, isWide: Boolean) {
    // large text puts them below each other instead of breaking words
    val itemModifier = if (isWide) Modifier.widthIn(max = 220.dp) else Modifier
    FlowRow(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (host.showsWatchHistory) {
            Shortcut(
                Res.string.watch_history,
                Res.drawable.ic_history,
                host::openWatchHistory,
                if (isWide) itemModifier else Modifier.weight(1f),
            )
        }
        if (host.showsDownloads) {
            Shortcut(
                Res.string.downloads,
                Res.drawable.ic_download,
                host::openDownloads,
                if (isWide) itemModifier else Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Shortcut(
    title: StringResource,
    icon: DrawableResource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(onClick, modifier) {
        Icon(painterResource(icon), contentDescription = null)
        Text(
            stringResource(title),
            Modifier.padding(start = 8.dp),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlaylistsHeader(
    order: PlaylistOrder?,
    onChooseOrder: () -> Unit,
    onCreatePlaylist: (() -> Unit)? = null,
) {
    Row(
        Modifier.padding(end = if (onCreatePlaylist != null) 16.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(stringResource(Res.string.playlists), Modifier.weight(1f))
        if (order != null) {
            TextButton(onChooseOrder) { Text(stringResource(order.title)) }
        }
        onCreatePlaylist?.let { create ->
            FilledTonalButton(create) {
                Icon(
                    painterResource(Res.drawable.ic_add),
                    contentDescription = stringResource(Res.string.createPlaylist),
                    modifier = Modifier.size(18.dp),
                )
                Text(stringResource(Res.string.createPlaylist), Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
