package com.github.libretube.ui.sheets

import android.content.Context
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.toSeries
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.obj.ShareData
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.isFollowed
import com.github.libretube.repo.unfollow
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.playlistOptions
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the options of a playlist or Series do. Changes are reported to
 * [PLAYLIST_OPTIONS_REQUEST_KEY].
 */
class PlaylistActions(
    private val activity: BaseActivity,
    private val playlistId: String,
    private val playlistName: String,
    private val playlistType: PlaylistType,
    private val playlistThumbnail: String?,
    private val playlistDescription: String = "",
) {
    private val context: Context
        get() = activity

    private val fragmentManager
        get() = activity.supportFragmentManager

    /** Whether the playlist is followed, or null if it can't be. */
    suspend fun isFollowed(): Boolean? =
        withContext(Dispatchers.IO) {
            runCatching { SeriesRepository.instance.isFollowed(playlistId) }.getOrNull()
        }

    fun options(isFollowed: Boolean?): List<PlaylistOption> =
        playlistOptions(playlistType, isFollowed, PlayingQueue.isNotEmpty())

    // One branch per option; splitting them up wouldn't make any of them simpler.
    @Suppress("LongMethod", "CyclomaticComplexMethod")
    suspend fun run(option: PlaylistOption) {
        when (option) {
            // play the playlist in the background
            PlaylistOption.PLAY_ON_BACKGROUND -> {
                val playlist =
                    withContext(Dispatchers.IO) {
                            runCatching { PlaylistsHelper.getPlaylist(playlistId, playlistType) }
                        }
                        .getOrElse {
                            context.toastFromMainDispatcher(R.string.error)
                            return
                        }

                playlist.relatedStreams.firstOrNull()?.let {
                    BackgroundHelper.playOnBackground(
                        context,
                        PlayerData(it.url!!.toID(), playlistId = playlistId),
                    )
                }
            }

            PlaylistOption.ADD_TO_QUEUE -> {
                PlayingQueue.insertPlaylist(playlistId, playlistType, null)
            }
            // Clone the playlist to the users Piped account
            PlaylistOption.CLONE -> {
                val playlistId =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            PlaylistsHelper.clonePlaylist(playlistId)
                        }
                            .getOrNull()
                    }
                context.toastFromMainDispatcher(
                    if (playlistId != null) R.string.playlistCloned else R.string.server_error,
                )
            }
            // share the playlist
            PlaylistOption.SHARE -> {
                val newShareDialog = ShareDialog()
                newShareDialog.arguments =
                    legacyBundleOf(
                        IntentData.id to playlistId,
                        IntentData.shareObjectType to ShareObjectType.PLAYLIST,
                        IntentData.shareData to
                            ShareData(
                                title = playlistName,
                                previewImageUrl = playlistThumbnail,
                            ),
                    )
                // using fragmentManager, childFragmentManager doesn't work here
                newShareDialog.show(fragmentManager, ShareDialog::class.java.name)
            }

            PlaylistOption.DELETE -> activity.showPlaylistDialog(PlaylistDialog.Delete(playlistId))

            PlaylistOption.RENAME ->
                activity.showPlaylistDialog(PlaylistDialog.Rename(playlistId, playlistName))

            PlaylistOption.CHANGE_DESCRIPTION ->
                activity.showPlaylistDialog(
                    PlaylistDialog.Describe(playlistId, playlistDescription),
                )

            PlaylistOption.DOWNLOAD -> {
                DownloadHelper.startDownloadPlaylistDialog(
                    fragmentManager,
                    playlistId,
                    playlistName,
                    playlistType,
                )
            }

            PlaylistOption.EXPORT ->
                activity.showPlaylistDialog(PlaylistDialog.Export(playlistId, playlistName))

            PlaylistOption.UNFOLLOW ->
                withContext(Dispatchers.IO) {
                    SeriesRepository.instance.unfollow(playlistId)
                }

            PlaylistOption.FOLLOW ->
                withContext(Dispatchers.IO) {
                    runCatching { MediaServiceRepository.instance.getPlaylist(playlistId) }
                        .onSuccess { SeriesRepository.instance.follow(it.toSeries(playlistId)) }
                }
        }
    }

    companion object {
        const val PLAYLIST_OPTIONS_REQUEST_KEY = "playlist_options_request_key"
    }
}
