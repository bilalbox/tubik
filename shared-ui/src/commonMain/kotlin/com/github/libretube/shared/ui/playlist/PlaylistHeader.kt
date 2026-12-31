package com.github.libretube.shared.ui.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Playlist
import com.github.libretube.db.obj.SeriesOrder
import com.github.libretube.shared.ui.browse.ExpandableText
import com.github.libretube.shared.ui.browse.IconAndText
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OrderMenu
import com.github.libretube.shared.ui.browse.Thumbnail
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alphabetic
import com.github.libretube.shared.ui.resources.alphabetic_reversed
import com.github.libretube.shared.ui.resources.duration
import com.github.libretube.shared.ui.resources.duration_reversed
import com.github.libretube.shared.ui.resources.follow_series
import com.github.libretube.shared.ui.resources.following_series
import com.github.libretube.shared.ui.resources.ic_bookmark
import com.github.libretube.shared.ui.resources.ic_bookmark_outlined
import com.github.libretube.shared.ui.resources.ic_empty_playlist
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_shuffle
import com.github.libretube.shared.ui.resources.ic_three_dots
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.most_recent
import com.github.libretube.shared.ui.resources.play_all
import com.github.libretube.shared.ui.resources.series_order_newest
import com.github.libretube.shared.ui.resources.series_order_oldest
import com.github.libretube.shared.ui.resources.series_order_playlist
import com.github.libretube.shared.ui.resources.shuffle
import com.github.libretube.shared.ui.resources.tooltip_options
import com.github.libretube.shared.ui.resources.uploaderAndVideoCount
import com.github.libretube.shared.ui.resources.videoCount
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val WidePlaylistHeaderWidth = 720.dp
private val WidePlaylistCoverWidth = 280.dp

@Composable
internal fun PlaylistHeader(
    state: PlaylistState,
    playlist: Playlist,
    host: PlaylistHost,
    actions: PlaylistUiActions,
    images: MediaImages?,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= WidePlaylistHeaderWidth) {
            Row(
                Modifier.fillMaxWidth().padding(TubikSpacing.Page),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Cover(state, images, Modifier.width(WidePlaylistCoverWidth))
                HeaderDetails(state, playlist, host, actions, Modifier.weight(1f))
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Cover(state, images, Modifier.align(Alignment.CenterHorizontally))
                HeaderDetails(state, playlist, host, actions)
            }
        }
    }
}

@Composable
private fun HeaderDetails(
    state: PlaylistState,
    playlist: Playlist,
    host: PlaylistHost,
    actions: PlaylistUiActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (state.isOwnerAllowed) {
                    ExpandableText(
                        playlist.name.orEmpty(),
                        host::copy,
                        host::openLink,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Info(state, playlist, host)
            }
            IconButton(host::showPlaylistOptions) {
                Icon(
                    painterResource(Res.drawable.ic_three_dots),
                    stringResource(Res.string.tooltip_options),
                )
            }
        }
        val description = playlist.description.orEmpty()
        if (state.isOwnerAllowed && description.isNotBlank()) {
            ExpandableText(
                host.plainText(description).trim(),
                host::copy,
                host::openLink,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Buttons(state, host, actions)
    }
}

@Composable
private fun Cover(state: PlaylistState, images: MediaImages?, modifier: Modifier = Modifier) {
    val shown = state.shown
    val seconds = remember(shown) { shown.sumOf { (it.item.duration ?: 0).coerceAtLeast(0) } }
    val badge = formatDuration(seconds) + if (state.hasMore) "+" else ""
    Thumbnail(
        MediaRowContent("", thumbnailUrl = state.thumbnailUrl, badge = badge),
        images,
        modifier.widthIn(max = 400.dp).fillMaxWidth(),
    ) {
        if (state.thumbnailUrl.isNullOrEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Icon(
                    painterResource(Res.drawable.ic_empty_playlist),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp),
                )
            }
        }
    }
}

@Composable
private fun Info(state: PlaylistState, playlist: Playlist, host: PlaylistHost) {
    val uploader = playlist.uploader.takeIf { state.isOwnerAllowed }
    val count = state.videoCount
    val text =
        when {
            !state.isOwnerAllowed -> ""
            count < 0 -> uploader.orEmpty()
            uploader == null -> stringResource(Res.string.videoCount, count)
            else -> stringResource(Res.string.uploaderAndVideoCount, uploader, count)
        }
    if (text.isEmpty()) return
    val url = playlist.uploaderUrl
    Text(
        text,
        if (url.isNullOrEmpty()) Modifier
        else Modifier.clickable { host.openChannel(url) }.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Buttons(state: PlaylistState, host: PlaylistHost, actions: PlaylistUiActions) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (state.rows.isNotEmpty()) {
            Button({ host.play(null) }) {
                IconAndText(Res.drawable.ic_play, stringResource(Res.string.play_all))
            }
        }
        if (state.isOwn) {
            if (state.rows.isNotEmpty()) {
                FilledTonalButton(host::shuffle) {
                    IconAndText(Res.drawable.ic_shuffle, stringResource(Res.string.shuffle))
                }
                OrderMenu(PlaylistSort.entries, state.sort, { it.title }, actions.changeSort)
            }
        } else {
            val series = state.series
            if (series != null) {
                FilledTonalButton(actions.toggleFollowed) {
                    IconAndText(
                        Res.drawable.ic_bookmark,
                        stringResource(Res.string.following_series),
                    )
                }
                OrderMenu(SeriesOrder.entries, series.order, { it.title }, actions.changeOrder)
            } else if (state.canFollow) {
                FilledTonalButton(actions.toggleFollowed) {
                    IconAndText(
                        Res.drawable.ic_bookmark_outlined,
                        stringResource(Res.string.follow_series),
                    )
                }
            }
        }
    }
}

private val SeriesOrder.title: StringResource
    get() =
        when (this) {
            SeriesOrder.PLAYLIST -> Res.string.series_order_playlist
            SeriesOrder.NEWEST_FIRST -> Res.string.series_order_newest
            SeriesOrder.OLDEST_FIRST -> Res.string.series_order_oldest
        }

private val PlaylistSort.title: StringResource
    get() =
        when (this) {
            PlaylistSort.LEAST_RECENT -> Res.string.least_recent
            PlaylistSort.MOST_RECENT -> Res.string.most_recent
            PlaylistSort.DURATION -> Res.string.duration
            PlaylistSort.DURATION_REVERSED -> Res.string.duration_reversed
            PlaylistSort.ALPHABETIC -> Res.string.alphabetic
            PlaylistSort.ALPHABETIC_REVERSED -> Res.string.alphabetic_reversed
        }
