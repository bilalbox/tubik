package com.github.libretube.ui.base

import android.widget.Toast
import com.github.libretube.R
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.ImportFormat
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.shared.ui.playlist.PlaylistChange
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.shared.ui.playlist.PlaylistDialogHost
import com.github.libretube.shared.ui.playlist.PlaylistEditHost
import com.github.libretube.shared.ui.playlist.PlaylistEditor
import com.github.libretube.shared.ui.playlist.PlaylistNotice
import com.github.libretube.shared.ui.playlist.PlaylistStore
import com.github.libretube.ui.dialogs.CreatePlaylistResult
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Writes outlive the dialog and the activity, so that nothing is lost by closing either. */
private val writes = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

internal object AppPlaylistStore : PlaylistStore {
    private suspend fun <T> io(block: suspend () -> T) = withContext(Dispatchers.IO) { block() }

    override suspend fun playlists() = io { PlaylistsHelper.getPlaylists() }

    override suspend fun create(name: String) = io { PlaylistsHelper.createPlaylist(name) }

    override suspend fun clone(id: String) = io { PlaylistsHelper.clonePlaylist(id) }

    override suspend fun rename(id: String, name: String) = io {
        PlaylistsHelper.renamePlaylist(id, name)
    }

    override suspend fun describe(id: String, description: String) = io {
        PlaylistsHelper.changePlaylistDescription(id, description)
    }

    override suspend fun delete(id: String) = io { PlaylistsHelper.deletePlaylist(id) }

    override suspend fun add(id: String, videos: List<StreamItem>) {
        io { PlaylistsHelper.addToPlaylist(id, *videos.toTypedArray()) }
    }

    override suspend fun import(name: String, videoIds: List<String>): Unit = io {
        PlaylistsHelper.importPlaylists(listOf(PipedImportPlaylist(name, videos = videoIds)))
    }
}

/** Shows the dialogs about playlists in [activity], and tells what they changed. */
internal class PlaylistDialogs(
    private val activity: BaseActivity,
    private val dialogs: ActivityDialogs,
    store: PlaylistStore = AppPlaylistStore,
    scope: CoroutineScope = writes,
) : PlaylistDialogHost {
    private val context = activity.applicationContext

    val editor = PlaylistEditor(scope, store, AccessControl.instance, edits)

    override fun show(dialog: PlaylistDialog?) =
        if (dialog == null) dialogs.dismiss() else dialogs.show(ActivityDialog.Playlist(dialog))

    override val includesTime
        get() =
            PreferenceHelper.getBoolean(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, false)

    override fun export(id: String, name: String, format: ImportFormat, includesTime: Boolean) {
        PreferenceHelper.putBoolean(
            PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME,
            includesTime,
        )
        activity.playlistExport?.start(id, name, format, includesTime)
    }

    private val edits
        get() =
            object : PlaylistEditHost {
                override fun tell(notice: PlaylistNotice) = toast(notice.text)

                override fun tell(error: String) =
                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()

                override fun tellAdded(playlistName: String) =
                    Toast.makeText(
                            context,
                            context.getString(R.string.added_to_playlist, playlistName),
                            Toast.LENGTH_SHORT,
                        )
                        .show()

                override fun onChanged(change: PlaylistChange) = report(change)
            }

    private fun toast(text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    /** What shows playlists listens for these. The activity may be gone by now. */
    private fun report(change: PlaylistChange) {
        if (activity.isDestroyed) return
        val fragments = activity.supportFragmentManager
        when (change) {
            is PlaylistChange.Created ->
                fragments.setFragmentResult(
                    CreatePlaylistResult.KEY,
                    // not about the playlist that may be shown
                    legacyBundleOf(IntentData.playlistId to change.id),
                )
            is PlaylistChange.Renamed ->
                fragments.setFragmentResult(
                    PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                    legacyBundleOf(IntentData.playlistName to change.name),
                )
            is PlaylistChange.Described ->
                fragments.setFragmentResult(
                    PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                    legacyBundleOf(IntentData.playlistDescription to change.description),
                )
            is PlaylistChange.Deleted ->
                fragments.setFragmentResult(
                    PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                    legacyBundleOf(
                        IntentData.playlistTask to true,
                        IntentData.playlistId to change.id,
                    ),
                )
        }
    }
}

private val PlaylistNotice.text: Int
    get() =
        when (this) {
            PlaylistNotice.CREATED -> R.string.playlistCreated
            PlaylistNotice.CLONED -> R.string.playlistCloned
            PlaylistNotice.SUCCESS -> R.string.success
            PlaylistNotice.FAIL -> R.string.fail
            PlaylistNotice.SERVER_ERROR -> R.string.server_error
            PlaylistNotice.UNKNOWN_ERROR -> R.string.unknown_error
        }
