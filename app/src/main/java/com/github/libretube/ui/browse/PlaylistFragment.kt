package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.core.text.parseAsHtml
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.LinkOpener
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.playlist.PlaylistController
import com.github.libretube.shared.ui.playlist.PlaylistFollowing
import com.github.libretube.shared.ui.playlist.PlaylistHost
import com.github.libretube.shared.ui.playlist.PlaylistRow
import com.github.libretube.shared.ui.playlist.PlaylistScreen
import com.github.libretube.shared.ui.playlist.PlaylistSource
import com.github.libretube.ui.models.PlaylistViewModel
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.sheets.VideoActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.launch

class PlaylistFragment : ComposeBrowseFragment() {
    private val args by navArgs<PlaylistFragmentArgs>()
    private val search: PlaylistViewModel by activityViewModels()

    private val controller by lazy {
        PlaylistController(
            lifecycleScope,
            PlaylistSource(
                args.playlistId,
                args.playlistType,
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
            ),
            PlaylistFollowing(args.playlistId, args.playlistType, SeriesRepository.instance),
            PreferenceHelper.settingsStore,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        PlaylistScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        search.searchQuery.observe(viewLifecycleOwner) { controller.search(it.orEmpty()) }
        browseActivity.supportFragmentManager.setFragmentResultListener(
            PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            if (result.getBoolean(IntentData.playlistTask)) findNavController().popBackStack()
            else
                controller.onEdited(
                    result.getString(IntentData.playlistName),
                    result.getString(IntentData.playlistDescription),
                )
        }
    }

    private val host =
        object : PlaylistHost {
            override fun play(row: PlaylistRow?) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val queue = controller.queue(row)
                    // a Series starts with what the queue starts with
                    play(queue, row?.item ?: queue.firstOrNull())
                }
            }

            override fun shuffle() {
                viewLifecycleOwner.lifecycleScope.launch {
                    val queue = controller.shuffledQueue()
                    play(queue, queue.firstOrNull())
                }
            }

            private fun play(queue: List<StreamItem>, first: StreamItem?) {
                val videoId = first?.url?.toID()
                if (videoId == null || first !in queue) return
                PlayingQueue.setStreams(queue)
                NavigationHelper.navigateVideo(
                    requireContext(),
                    PlayerData(videoId, playlistId = args.playlistId, keepQueue = true),
                    ownerChannelId = first.uploaderUrl,
                )
            }

            override fun openChannel(url: String) =
                NavigationHelper.navigateChannel(requireContext(), url)

            override fun showOptions(row: PlaylistRow) {
                val actions = VideoActions(browseActivity, row.item, args.playlistId)
                viewLifecycleOwner.lifecycleScope.launch {
                    val items = videoItems(actions, controller::onWatchedChanged)
                    showSheet(Sheet(row.item.title.orEmpty(), items))
                }
            }

            override fun showPlaylistOptions() {
                val state = controller.state
                val playlist = state.playlist ?: return
                // the Allowlist also hides the name of another channel's playlist
                val name = playlist.name.takeIf { state.isOwnerAllowed }.orEmpty()
                val actions =
                    PlaylistActions(
                        browseActivity,
                        args.playlistId,
                        name,
                        args.playlistType,
                        state.thumbnailUrl,
                    )
                viewLifecycleOwner.lifecycleScope.launch {
                    val type = args.playlistType
                    val items = playlistItems(actions, type, controller::onFollowedChanged)
                    showSheet(Sheet(name, items))
                }
            }

            override fun copy(text: String) = ClipboardHelper.save(requireContext(), text = text)

            override fun details(item: StreamItem) =
                TextUtils.formatViewsString(requireContext(), item.views ?: -1, item.uploaded)

            override fun openLink(url: String) = LinkOpener.open(requireContext(), url)

            override fun plainText(html: String) = html.parseAsHtml().toString()
        }
}
