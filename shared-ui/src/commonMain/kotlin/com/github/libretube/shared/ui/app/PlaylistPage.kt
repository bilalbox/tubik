package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.playlist.PlaylistController
import com.github.libretube.shared.ui.playlist.PlaylistFollowing
import com.github.libretube.shared.ui.playlist.PlaylistHost
import com.github.libretube.shared.ui.playlist.PlaylistRow
import com.github.libretube.shared.ui.playlist.PlaylistScreen
import com.github.libretube.shared.ui.playlist.PlaylistSource
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.remove_from_playlist
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class PlaylistPage(env: PageEnv, private val id: String, private val type: PlaylistType) :
    BrowsePage(env) {
    private val controller by lazy {
        PlaylistController(
            scope,
            PlaylistSource(
                id,
                type,
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = {
                    DomainRuntime.databaseProvider().downloadDao().areVideosDownloaded(it)
                },
            ),
            PlaylistFollowing(id, type, SeriesRepository.instance),
            platform.settings,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        PlaylistScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    override fun search(query: String) = controller.search(query)

    override fun onPlaylistEdited(edit: PlaylistEdit) {
        when {
            // another playlist may have been deleted, or created
            edit.playlistId.let { it != null && it != id } -> Unit
            edit.isDeleted -> browse.navigator.back()
            else -> controller.onEdited(edit.name, edit.description)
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
                PlaybackQueue.instance.replace(queue)
                platform.play(
                    PlayRequest(
                        videoId,
                        ownerChannelId = first.uploaderUrl,
                        playlistId = id,
                        keepQueue = true,
                    ),
                )
            }

            override fun openChannel(url: String) = browse.openChannel(url)

            override fun showOptions(row: PlaylistRow) {
                val actions = platform.actions.video(row.item, id)
                shownScope.launch {
                    val items = videoItems(actions, controller::onWatchedChanged)
                    val all = withRemove(items, controller.state.isOwn) { controller.remove(row) }
                    showSheet(Sheet(row.item.title.orEmpty(), all))
                }
            }

            override fun showPlaylistOptions() {
                val state = controller.state
                val playlist = state.playlist ?: return
                // the Allowlist also hides the name of another channel's playlist
                val name = playlist.name.takeIf { state.isOwnerAllowed }.orEmpty()
                val ref =
                    PlaylistRef(
                        id,
                        name,
                        type,
                        state.thumbnailUrl,
                        playlist.description?.takeIf { state.isOwnerAllowed }.orEmpty(),
                    )
                shownScope.launch {
                    val items = playlistItems(ref, controller::onFollowedChanged)
                    showSheet(Sheet(name, items))
                }
            }

            override fun copy(text: String) = platform.outside.copy(text)

            override fun details(item: StreamItem) =
                platform.text.viewsAndAge(item.views ?: -1, item.uploaded)

            override fun openLink(url: String) = platform.outside.openLink(url)

            override fun plainText(html: String) = platform.text.plainText(html)
        }
}

/**
 * A video's options in a playlist; in an own playlist, they end with removing it from there.
 *
 * Swiping the row away does the same, but that isn't discoverable, least of all with a mouse.
 */
internal fun withRemove(
    items: List<SheetItem>,
    isOwn: Boolean,
    onRemove: () -> Unit,
): List<SheetItem> =
    if (isOwn)
        items +
            SheetItem(Res.string.remove_from_playlist, Res.drawable.ic_delete, onSelect = onRemove)
    else items
