package com.github.libretube.ui.browse

import android.os.Bundle
import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.Playlists
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.library.LibraryController
import com.github.libretube.shared.ui.library.LibraryHost
import com.github.libretube.shared.ui.library.LibraryScreen
import com.github.libretube.shared.ui.library.LibrarySource
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class LibraryPage(activity: AbstractPlayerHostActivity) : BrowsePage(activity) {
    private val controller by lazy {
        LibraryController(
            scope,
            LibrarySource(UserDataRepository.instance, SeriesRepository.instance),
            PreferenceHelper.settingsStore,
        ) {
            AccessControl.instance.policy.allowlistEnabled
        }
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        LibraryScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.reload()

    override fun onPlaylistEdited(result: Bundle) = controller.reload()

    private fun showOptions(
        id: String,
        name: String,
        type: PlaylistType,
        thumbnail: String?,
        description: String = "",
    ) {
        val actions = PlaylistActions(activity, id, name, type, thumbnail, description)
        shownScope.launch {
            // the Series in this list are followed, and only public playlists can be
            val isFollowed = if (type == PlaylistType.PUBLIC) actions.isFollowed() else null
            val items =
                actions.options(isFollowed).map { option ->
                    option.toSheetItem {
                        scope.launch {
                            actions.run(option)
                            controller.reload()
                        }
                    }
                }
            showSheet(Sheet(name, items))
        }
    }

    private val host =
        object : LibraryHost {
            override val showsWatchHistory
                get() = PreferenceHelper.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)

            override val showsDownloads
                get() = TubikTab.DOWNLOADS !in NavBarHelper.tabs().visible

            override fun openWatchHistory() = activity.browse.open(Destination.WatchHistory)

            override fun openDownloads() = activity.browse.open(Destination.Downloads)

            override fun openPlaylist(playlist: Playlists) =
                NavigationHelper.navigatePlaylist(
                    activity,
                    playlist.id,
                    PlaylistType.PRIVATE,
                )

            override fun openSeries(series: Series) =
                NavigationHelper.navigatePlaylist(
                    activity,
                    series.playlistId,
                    PlaylistType.PUBLIC,
                )

            override fun showPlaylistOptions(playlist: Playlists) =
                showOptions(
                    playlist.id.orEmpty(),
                    playlist.name.orEmpty(),
                    PlaylistType.PRIVATE,
                    playlist.thumbnail,
                    playlist.shortDescription.orEmpty(),
                )

            override fun showSeriesOptions(series: Series) =
                showOptions(
                    series.playlistId,
                    series.playlistName.orEmpty(),
                    PlaylistType.PUBLIC,
                    series.thumbnailUrl,
                )

            override fun createPlaylist() = activity.showPlaylistDialog(PlaylistDialog.Create())
        }
}
