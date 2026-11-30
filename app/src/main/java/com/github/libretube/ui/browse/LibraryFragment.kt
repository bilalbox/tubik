package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.github.libretube.R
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
import com.github.libretube.ui.dialogs.CreatePlaylistDialog
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.sheets.PlaylistOptionsBottomSheet
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class LibraryFragment : ComposeBrowseFragment() {
    private val controller by lazy {
        LibraryController(
            lifecycleScope,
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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // renaming, describing and deleting a playlist
        browseActivity.supportFragmentManager.setFragmentResultListener(
            PlaylistOptionsBottomSheet.PLAYLIST_OPTIONS_REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, _ ->
            controller.reload()
        }
        childFragmentManager.setFragmentResultListener(
            CreatePlaylistDialog.CREATE_PLAYLIST_DIALOG_REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, _ ->
            controller.reload()
        }
    }

    private fun showOptions(id: String, name: String, type: PlaylistType, thumbnail: String?) {
        val actions = PlaylistActions(browseActivity, id, name, type, thumbnail)
        viewLifecycleOwner.lifecycleScope.launch {
            // the Series in this list are followed, and only public playlists can be
            val isFollowed = if (type == PlaylistType.PUBLIC) actions.isFollowed() else null
            val items =
                actions.options(isFollowed).map { option ->
                    option.toSheetItem {
                        lifecycleScope.launch {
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
                get() =
                    NavBarHelper.getNavBarItemPreference(requireContext()).none { (id, isVisible) ->
                        isVisible && id == R.id.downloadsFragment
                    }

            override fun openWatchHistory() =
                findNavController().navigate(R.id.action_libraryFragment_to_watchHistoryFragment)

            override fun openDownloads() =
                findNavController().navigate(R.id.action_libraryFragment_to_downloadsFragment)

            override fun openPlaylist(playlist: Playlists) =
                NavigationHelper.navigatePlaylist(
                    requireContext(),
                    playlist.id,
                    PlaylistType.PRIVATE,
                )

            override fun openSeries(series: Series) =
                NavigationHelper.navigatePlaylist(
                    requireContext(),
                    series.playlistId,
                    PlaylistType.PUBLIC,
                )

            override fun showPlaylistOptions(playlist: Playlists) =
                showOptions(
                    playlist.id.orEmpty(),
                    playlist.name.orEmpty(),
                    PlaylistType.PRIVATE,
                    playlist.thumbnail,
                )

            override fun showSeriesOptions(series: Series) =
                showOptions(
                    series.playlistId,
                    series.playlistName.orEmpty(),
                    PlaylistType.PUBLIC,
                    series.thumbnailUrl,
                )

            override fun createPlaylist() =
                CreatePlaylistDialog()
                    .show(childFragmentManager, CreatePlaylistDialog::class.java.name)
        }
}
