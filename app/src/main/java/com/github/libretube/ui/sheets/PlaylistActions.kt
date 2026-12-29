package com.github.libretube.ui.sheets

import com.github.libretube.R
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.app.DefaultPlaylistActions
import com.github.libretube.shared.ui.app.PlaylistActionCallbacks
import com.github.libretube.shared.ui.app.PlaylistActionsPort
import com.github.libretube.shared.ui.app.PlaylistRef
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the options of a playlist or Series do. Changes are reported to
 * [PLAYLIST_OPTIONS_REQUEST_KEY].
 */
class PlaylistActions(
    activity: BaseActivity,
    playlistId: String,
    playlistName: String,
    playlistType: PlaylistType,
    playlistThumbnail: String?,
    playlistDescription: String = "",
) :
    PlaylistActionsPort by DefaultPlaylistActions(
        playlist =
            PlaylistRef(
                id = playlistId,
                name = playlistName,
                type = playlistType,
                thumbnailUrl = playlistThumbnail,
                description = playlistDescription,
            ),
        callbacks =
            PlaylistActionCallbacks(
                onPlayBackground = { ref ->
                    val playlist =
                        withContext(Dispatchers.IO) {
                                runCatching { PlaylistsHelper.getPlaylist(ref.id, ref.type) }
                            }
                            .getOrElse {
                                activity.toastFromMainDispatcher(R.string.error)
                                return@PlaylistActionCallbacks
                            }
                    playlist.relatedStreams.firstOrNull()?.let { stream ->
                        BackgroundHelper.playOnBackground(
                            activity,
                            PlayerData(stream.url!!.toID(), playlistId = ref.id),
                        )
                    }
                },
                onAddToQueue = { ref -> PlaybackQueue.instance.addPlaylist(ref.id, ref.type) },
                onClone = { id ->
                    val clonedId =
                        withContext(Dispatchers.IO) {
                            runCatching { PlaylistsHelper.clonePlaylist(id) }.getOrNull()
                        }
                    activity.toastFromMainDispatcher(
                        if (clonedId != null) R.string.playlistCloned else R.string.server_error,
                    )
                },
                onShare = { ref ->
                    activity.dialogs.show(
                        ActivityDialog.Share(
                            ShareTarget(ShareObjectType.PLAYLIST, ref.id),
                            ref.name,
                            ref.thumbnailUrl,
                        ),
                    )
                },
                onDownload = { ref ->
                    activity.dialogs.show(
                        ActivityDialog.DownloadPlaylist(ref.id, ref.name, ref.type),
                    )
                },
                onPlaylistDialog = activity::showPlaylistDialog,
            ),
    ) {
    companion object {
        const val PLAYLIST_OPTIONS_REQUEST_KEY = "playlist_options_request_key"
    }
}
