// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.library

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.Playlists
import com.github.libretube.db.obj.Series
import com.github.libretube.repo.SeriesSummary
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private object PreviewHost : LibraryHost {
    override val showsWatchHistory = true
    override val showsDownloads = true

    override fun openWatchHistory() = Unit

    override fun openDownloads() = Unit

    override fun openPlaylist(playlist: Playlists) = Unit

    override fun openSeries(series: Series) = Unit

    override fun showPlaylistOptions(playlist: Playlists) = Unit

    override fun showSeriesOptions(series: Series) = Unit

    override fun createPlaylist() = Unit
}

private val PreviewState =
    LibraryState(
        isLoading = false,
        playlists =
            listOf(
                Playlists("1", "Bedtime stories", "Quiet ones for the evening", videos = 12),
                Playlists("2", "A playlist with a name that needs more than one line", videos = 1),
            ),
        series =
            listOf(
                SeriesRow(
                    Series("a", "Space lectures", uploader = "Science Kids", videos = 1204),
                    SeriesSummary(unwatched = 3, hasNewEpisode = true),
                ),
                SeriesRow(
                    Series("b", "Audiobook", uploader = "Story Time", videos = 40),
                    SeriesSummary(unwatched = 0, hasNewEpisode = false),
                    isFollowed = false,
                ),
            ),
    )

@Composable
private fun PreviewLibrary(state: LibraryState, columns: Int = 1) {
    TubikTheme(isSystemInDarkTheme()) {
        LibraryContent(
            state,
            PlaylistOrder.OLDEST,
            PreviewHost,
            BrowseLayout(columns),
            LibraryActions({}, {}, {}),
        )
    }
}

@PreviewScreens @Composable private fun LibraryPreview() = PreviewLibrary(PreviewState)

@PreviewScreens
@Composable
private fun LibraryTwoColumnsPreview() = PreviewLibrary(PreviewState, columns = 2)

/** What the Allowlist leaves when no playlist or Series belongs to an Allowed Channel. */
@PreviewScreens
@Composable
private fun LibraryEmptyPreview() = PreviewLibrary(LibraryState(isLoading = false))
