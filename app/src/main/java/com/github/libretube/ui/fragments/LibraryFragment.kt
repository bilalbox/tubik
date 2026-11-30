package com.github.libretube.ui.fragments

import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.widget.Toast
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.libretube.R
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.Playlists
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.databinding.FragmentLibraryBinding
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.menuoption.PlayListSortModeBottomSheetItem
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.ceilHalf
import com.github.libretube.extensions.dpToPx
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.ui.adapters.PlaylistsAdapter
import com.github.libretube.ui.adapters.SeriesAdapter
import com.github.libretube.ui.base.DynamicLayoutManagerFragment
import com.github.libretube.ui.dialogs.CreatePlaylistDialog
import com.github.libretube.ui.dialogs.CreatePlaylistDialog.Companion.CREATE_PLAYLIST_DIALOG_REQUEST_KEY
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.sheets.BaseBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryFragment : DynamicLayoutManagerFragment(R.layout.fragment_library) {
    private var _binding: FragmentLibraryBinding? = null
    private val binding
        get() = _binding!!

    private val commonPlayerViewModel: CommonPlayerViewModel by activityViewModels()

    private val playlistsAdapter = PlaylistsAdapter(PlaylistType.PRIVATE)
    private val playlistBookmarkAdapter = SeriesAdapter()

    private val playlistsObserver =
        object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                _binding?.nothingHere?.isVisible = playlistsAdapter.itemCount == 0
                _binding?.sortTV?.isVisible = playlistsAdapter.itemCount > 0
                super.onItemRangeRemoved(positionStart, itemCount)
            }
        }

    override fun setLayoutManagers(gridItems: Int) {
        _binding?.bookmarksRecView?.layoutManager = GridLayoutManager(context, gridItems.ceilHalf())
        _binding?.playlistRecView?.layoutManager = GridLayoutManager(context, gridItems.ceilHalf())
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentLibraryBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        binding.bookmarksRecView.adapter = playlistBookmarkAdapter
        // listen for playlists to become deleted
        playlistsAdapter.registerAdapterDataObserver(playlistsObserver)
        binding.playlistRecView.adapter = playlistsAdapter

        // listen for the mini player state changing
        commonPlayerViewModel.isMiniPlayerVisible.observe(viewLifecycleOwner) {
            updateFABMargin(it)
        }

        // hide watch history button of history disabled
        val watchHistoryEnabled =
            PreferenceHelper.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)
        if (!watchHistoryEnabled) {
            binding.watchHistory.isGone = true
        } else {
            binding.watchHistory.setOnClickListener {
                findNavController().navigate(R.id.action_libraryFragment_to_watchHistoryFragment)
            }
        }

        binding.downloads.setOnClickListener {
            findNavController().navigate(R.id.action_libraryFragment_to_downloadsFragment)
        }

        val navBarItems = NavBarHelper.getNavBarItemPreference(requireContext())
        if (
            navBarItems.any { (itemId, isVisible) -> isVisible && itemId == R.id.downloadsFragment }
        ) {
            binding.downloads.isGone = true
        }

        fetchPlaylists()
        initBookmarks()

        binding.playlistRefresh.isEnabled = true
        binding.playlistRefresh.setOnRefreshListener {
            fetchPlaylists()
            initBookmarks()
        }

        childFragmentManager.setFragmentResultListener(
            CREATE_PLAYLIST_DIALOG_REQUEST_KEY,
            this,
        ) { _, resultBundle ->
            val isPlaylistCreated = resultBundle.getBoolean(IntentData.playlistTask)
            if (isPlaylistCreated) {
                fetchPlaylists()
            }
        }
        binding.createPlaylist.setOnClickListener {
            CreatePlaylistDialog().show(childFragmentManager, CreatePlaylistDialog::class.java.name)
        }

        // in the order of playlistSortingOptionsValues; creation_date is oldest first
        val sortOptions =
            listOf(
                PlayListSortModeBottomSheetItem.LeastRecent,
                PlayListSortModeBottomSheetItem.MostRecent,
                PlayListSortModeBottomSheetItem.Alphabetic,
                PlayListSortModeBottomSheetItem.AlphabeticReversed,
            )

        val sortOptionValues = resources.getStringArray(R.array.playlistSortingOptionsValues)
        val order =
            PreferenceHelper.getString(
                PreferenceKeys.PLAYLISTS_ORDER,
                sortOptionValues.first(),
            )
        val orderIndex = sortOptionValues.indexOf(order)
        binding.sortTV.text = sortOptions.getOrNull(orderIndex)?.title?.getText(requireContext())

        binding.sortTV.setOnClickListener {
            BaseBottomSheet()
                .apply {
                    setItems(sortOptions) { index ->
                        binding.sortTV.text = sortOptions[index].title.getText(requireContext())
                        val value = sortOptionValues[index]
                        PreferenceHelper.putString(PreferenceKeys.PLAYLISTS_ORDER, value)
                        fetchPlaylists()
                    }
                }
                .show(childFragmentManager)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        playlistsAdapter.unregisterAdapterDataObserver(playlistsObserver)
        _binding = null
    }

    private fun initBookmarks() {
        lifecycleScope.launch {
            val bookmarks =
                try {
                    withContext(Dispatchers.IO) {
                        UserDataRepository.instance.getSeriesList()
                    }
                } catch (e: Exception) {
                    context?.toastFromMainDispatcher(e.message.orEmpty())
                    return@launch
                }

            val summaries =
                withContext(Dispatchers.IO) {
                    runCatching {
                            SeriesRepository.instance.summaries(
                                getWatchPositions = DatabaseHelper::getWatchPositions,
                                isWatched = DatabaseHelper::isVideoWatched,
                            )
                        }
                        .getOrDefault(emptyMap())
                }

            val binding = _binding ?: return@launch

            // with no Series, the section explains what following a playlist does
            binding.seriesEmptyHint.isVisible = bookmarks.isEmpty()
            binding.bookmarksRecView.isVisible = bookmarks.isNotEmpty()
            playlistBookmarkAdapter.summaries = summaries
            playlistBookmarkAdapter.submitList(bookmarks)
        }
    }

    private fun updateFABMargin(isMiniPlayerVisible: Boolean) {
        // optimize CreatePlaylistFab bottom margin if miniPlayer active
        binding.createPlaylist.updateLayoutParams<MarginLayoutParams> {
            bottomMargin = (if (isMiniPlayerVisible) 64f else 16f).dpToPx()
        }
    }

    private fun fetchPlaylists() {
        _binding?.playlistRefresh?.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            val playlists =
                try {
                    withContext(Dispatchers.IO) {
                        PlaylistsHelper.getPlaylists()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG(), e.toString())
                    Toast.makeText(context, R.string.unknown_error, Toast.LENGTH_SHORT).show()
                    return@launch
                }

            val binding = _binding ?: return@launch
            binding.playlistRefresh.isRefreshing = false

            // also update playlists recycler when the playlists are empty in order to remove
            // playlists that were removed by the user
            showPlaylists(playlists)
            if (playlists.isEmpty()) {
                binding.sortTV.isVisible = false
                binding.nothingHere.isVisible = true
            }
        }
    }

    private fun showPlaylists(playlists: List<Playlists>) {
        val binding = _binding ?: return

        binding.nothingHere.isGone = true
        binding.sortTV.isVisible = true
        playlistsAdapter.submitList(playlists)
    }
}
