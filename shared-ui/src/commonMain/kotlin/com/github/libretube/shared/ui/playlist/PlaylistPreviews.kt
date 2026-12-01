// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.playlist

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private const val ShortVideo = 754L
private const val Halfway = 300_000L
private const val ManyVideos = 42

private object PreviewPlaylistHost : PlaylistHost {
    override fun play(row: PlaylistRow?) = Unit

    override fun shuffle() = Unit

    override fun openChannel(url: String) = Unit

    override fun showOptions(row: PlaylistRow) = Unit

    override fun showPlaylistOptions() = Unit

    override fun copy(text: String) = Unit

    override fun openLink(url: String) = Unit

    override fun details(item: StreamItem) = "1.2K views · 3 days ago"

    override fun plainText(html: String) = html
}

private val PreviewRows =
    listOf(
            "How planets form, and a title that needs more than two lines of text",
            "Volcanoes",
        )
        .mapIndexed { index, title ->
            PlaylistRow(
                index,
                StreamItem(title, title = title, uploaderName = "Kids", duration = ShortVideo),
                positionMillis = Halfway.takeIf { index == 0 },
                isDownloaded = index == 0,
            )
        }

private val PreviewState =
    PlaylistState(
        PlaylistType.PUBLIC,
        Playlist(
            "Science for kids, the complete collection",
            "All about planets, volcanoes and much more that curious children want to know.",
            uploader = "Science Kids",
            uploaderUrl = "kids",
            videos = ManyVideos,
        ),
        isOwnerAllowed = true,
        rows = PreviewRows,
        canFollow = true,
        hasMore = true,
    )

@Composable
private fun PreviewPlaylist(state: PlaylistState) {
    TubikTheme(isSystemInDarkTheme()) {
        PlaylistContent(
            state,
            PreviewPlaylistHost,
            BrowseLayout(),
            PlaylistUiActions({}, {}, {}, {}, {}),
        )
    }
}

@PreviewScreens @Composable private fun PlaylistPreview() = PreviewPlaylist(PreviewState)

@PreviewScreens
@Composable
private fun PlaylistSeriesPreview() = PreviewPlaylist(PreviewState.copy(series = Series("PL")))

@PreviewScreens
@Composable
private fun PlaylistOwnPreview() =
    PreviewPlaylist(
        PlaylistState(
            PlaylistType.PRIVATE,
            Playlist("Bedtime"),
            isOwnerAllowed = true,
            rows = PreviewRows,
        ),
    )

/** With the Allowlist on, another channel's playlist has no name and can't be followed. */
@PreviewScreens
@Composable
private fun PlaylistAllowlistPreview() =
    PreviewPlaylist(PreviewState.copy(isOwnerAllowed = false, canFollow = false))
