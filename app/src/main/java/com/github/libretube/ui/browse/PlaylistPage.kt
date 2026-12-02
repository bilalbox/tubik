package com.github.libretube.ui.browse

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.core.text.parseAsHtml
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.enums.PlaylistType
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
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.sheets.VideoActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.launch

class PlaylistPage(
    activity: AbstractPlayerHostActivity,
    private val id: String,
    private val type: PlaylistType,
) : BrowsePage(activity) {
    private val controller by lazy {
        PlaylistController(
            scope,
            PlaylistSource(
                id,
                type,
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
            ),
            PlaylistFollowing(id, type, SeriesRepository.instance),
            PreferenceHelper.settingsStore,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        PlaylistScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    override fun search(query: String) = controller.search(query)

    override fun onPlaylistEdited(result: Bundle) {
        val isDeleted = result.getBoolean(IntentData.playlistTask)
        when {
            // another playlist may have been deleted, or created
            result.getString(IntentData.playlistId).let { it != null && it != id } -> Unit
            isDeleted -> activity.browse.navigator.back()
            else ->
                controller.onEdited(
                    result.getString(IntentData.playlistName),
                    result.getString(IntentData.playlistDescription),
                )
        }
    }

    private val host =
        object : PlaylistHost {
            override fun play(row: PlaylistRow?) {
                shownScope.launch {
                    val queue = controller.queue(row)
                    // a Series starts with what the queue starts with
                    play(queue, row?.item ?: queue.firstOrNull())
                }
            }

            override fun shuffle() {
                shownScope.launch {
                    val queue = controller.shuffledQueue()
                    play(queue, queue.firstOrNull())
                }
            }

            private fun play(queue: List<StreamItem>, first: StreamItem?) {
                val videoId = first?.url?.toID()
                if (videoId == null || first !in queue) return
                PlayingQueue.setStreams(queue)
                NavigationHelper.navigateVideo(
                    activity,
                    PlayerData(videoId, playlistId = id, keepQueue = true),
                    ownerChannelId = first.uploaderUrl,
                )
            }

            override fun openChannel(url: String) = NavigationHelper.navigateChannel(activity, url)

            override fun showOptions(row: PlaylistRow) {
                val actions = VideoActions(activity, row.item, id)
                shownScope.launch {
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
                        activity,
                        id,
                        name,
                        type,
                        state.thumbnailUrl,
                        playlist.description?.takeIf { state.isOwnerAllowed }.orEmpty(),
                    )
                shownScope.launch {
                    val items = playlistItems(actions, type, controller::onFollowedChanged)
                    showSheet(Sheet(name, items))
                }
            }

            override fun copy(text: String) = ClipboardHelper.save(activity, text = text)

            override fun details(item: StreamItem) =
                TextUtils.formatViewsString(activity, item.views ?: -1, item.uploaded)

            override fun openLink(url: String) = LinkOpener.open(activity, url)

            override fun plainText(html: String) = html.parseAsHtml().toString()
        }
}
