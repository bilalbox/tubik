package com.github.libretube.ui.sheets

import android.content.Context
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.toSeries
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.ImportFormat
import com.github.libretube.enums.PlaylistType
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.ContextHelper
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.obj.ShareData
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.playlistOptions
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.dialogs.DeletePlaylistDialog
import com.github.libretube.ui.dialogs.ImportFormatDialog
import com.github.libretube.ui.dialogs.PlaylistDescriptionDialog
import com.github.libretube.ui.dialogs.RenamePlaylistDialog
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the options of a playlist or Series do, for the View and the Compose sheet alike. Changes
 * are reported to [PLAYLIST_OPTIONS_REQUEST_KEY][PlaylistOptionsBottomSheet.Companion].
 */
class PlaylistActions(
    private val activity: BaseActivity,
    private val playlistId: String,
    private val playlistName: String,
    private val playlistType: PlaylistType,
    private val playlistThumbnail: String?,
) {
    private val context: Context
        get() = activity

    private val fragmentManager
        get() = activity.supportFragmentManager

    /** Whether the playlist is followed, or null if it can't be. */
    suspend fun isFollowed(): Boolean? =
        withContext(Dispatchers.IO) {
            val series = SeriesRepository.instance
            val isFollowed = runCatching { series.store.get(playlistId) }.getOrNull() != null
            val canFollow =
                isFollowed ||
                    runCatching { series.canFollowPlaylist(playlistId) }.getOrDefault(false)
            isFollowed.takeIf { canFollow }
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

            PlaylistOption.DELETE -> {
                val newDeletePlaylistDialog = DeletePlaylistDialog()
                newDeletePlaylistDialog.arguments =
                    legacyBundleOf(
                        IntentData.playlistId to playlistId,
                    )
                newDeletePlaylistDialog.show(fragmentManager, null)
            }

            PlaylistOption.RENAME -> {
                val newRenamePlaylistDialog = RenamePlaylistDialog()
                newRenamePlaylistDialog.arguments =
                    legacyBundleOf(
                        IntentData.playlistId to playlistId,
                        IntentData.playlistName to playlistName,
                    )
                newRenamePlaylistDialog.show(fragmentManager, null)
            }

            PlaylistOption.CHANGE_DESCRIPTION -> {
                val newPlaylistDescriptionDialog = PlaylistDescriptionDialog()
                newPlaylistDescriptionDialog.arguments =
                    legacyBundleOf(
                        IntentData.playlistId to playlistId,
                        IntentData.playlistDescription to "",
                    )
                newPlaylistDescriptionDialog.show(fragmentManager, null)
            }

            PlaylistOption.DOWNLOAD -> {
                DownloadHelper.startDownloadPlaylistDialog(
                    context,
                    fragmentManager,
                    playlistId,
                    playlistName,
                    playlistType,
                )
            }

            PlaylistOption.EXPORT -> {
                ImportFormatDialog.show(
                    context,
                    R.string.export_playlist,
                    BackupAction.EXPORT_PLAYLISTS.formats + listOf(ImportFormat.URLSORIDS),
                ) { format, includeTimestamp ->
                    ContextHelper.unwrapActivity<MainActivity>(context)
                        .playlistExport
                        .start(
                            playlistId,
                            playlistName,
                            format,
                            includeTimestamp,
                        )
                }
            }

            PlaylistOption.UNFOLLOW ->
                withContext(Dispatchers.IO) {
                    SeriesRepository.instance.store.delete(playlistId)
                }

            PlaylistOption.FOLLOW ->
                withContext(Dispatchers.IO) {
                    runCatching { MediaServiceRepository.instance.getPlaylist(playlistId) }
                        .onSuccess { SeriesRepository.instance.follow(it.toSeries(playlistId)) }
                }
        }
    }
}
