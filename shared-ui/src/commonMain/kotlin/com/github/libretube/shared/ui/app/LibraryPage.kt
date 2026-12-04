package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.Playlists
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.library.LibraryController
import com.github.libretube.shared.ui.library.LibraryHost
import com.github.libretube.shared.ui.library.LibraryScreen
import com.github.libretube.shared.ui.library.LibrarySource
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class LibraryPage(env: PageEnv) : BrowsePage(env) {
    private val controller by lazy {
        LibraryController(
            scope,
            LibrarySource(UserDataRepository.instance, SeriesRepository.instance),
            platform.settings,
        ) {
            AccessControl.instance.policy.allowlistEnabled
        }
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        LibraryScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.reload()

    override fun onPlaylistEdited(edit: PlaylistEdit) = controller.reload()

    private fun showOptions(playlist: PlaylistRef) {
        shownScope.launch {
            // the Series in this list are followed, and only public playlists can be
            val items = playlistItems(playlist) { controller.reload() }
            showSheet(Sheet(playlist.name, items))
        }
    }

    private val host =
        object : LibraryHost {
            override val showsWatchHistory
                get() = platform.settings.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)

            override val showsDownloads
                get() = !platform.showsDownloadsTab

            override fun openWatchHistory() = browse.open(Destination.WatchHistory)

            override fun openDownloads() = browse.open(Destination.Downloads)

            override fun openPlaylist(playlist: Playlists) =
                browse.openPlaylist(playlist.id, PlaylistType.PRIVATE)

            override fun openSeries(series: Series) =
                browse.openPlaylist(series.playlistId, PlaylistType.PUBLIC)

            override fun showPlaylistOptions(playlist: Playlists) =
                showOptions(
                    PlaylistRef(
                        playlist.id.orEmpty(),
                        playlist.name.orEmpty(),
                        PlaylistType.PRIVATE,
                        playlist.thumbnail,
                        playlist.shortDescription.orEmpty(),
                    ),
                )

            override fun showSeriesOptions(series: Series) =
                showOptions(
                    PlaylistRef(
                        series.playlistId,
                        series.playlistName.orEmpty(),
                        PlaylistType.PUBLIC,
                        series.thumbnailUrl,
                    ),
                )

            override fun createPlaylist() = platform.actions.createPlaylist()
        }
}
