package com.github.libretube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.backup.ImportParser
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.enums.ImportFormat
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.PlaylistEdit
import com.github.libretube.shared.ui.library.PlaylistOrder
import com.github.libretube.shared.ui.playlist.PlaylistChange
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.shared.ui.playlist.PlaylistDialogContent
import com.github.libretube.shared.ui.playlist.PlaylistDialogHost
import com.github.libretube.shared.ui.playlist.PlaylistEditHost
import com.github.libretube.shared.ui.playlist.PlaylistEditor
import com.github.libretube.shared.ui.playlist.PlaylistNotice
import com.github.libretube.shared.ui.playlist.PlaylistStore
import com.github.libretube.util.AccessControl
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FileTimestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH_mm_ss")

internal class DesktopPlaylistStore(
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher,
) : PlaylistStore {
    private val repo
        get() = UserDataRepository.instance

    private suspend fun <T> io(block: suspend () -> T) = withContext(io) { block() }

    override suspend fun playlists() = io {
        val order = settings.getString(PreferenceKeys.PLAYLISTS_ORDER, PlaylistOrder.OLDEST.key)
        PlaylistOrder.of(order).sort(repo.getPlaylists())
    }

    override suspend fun create(name: String) = io { repo.createPlaylist(name) }

    override suspend fun clone(id: String) = io { repo.clonePlaylist(id) }

    override suspend fun rename(id: String, name: String) = io { repo.renamePlaylist(id, name) }

    override suspend fun describe(id: String, description: String) = io {
        repo.changePlaylistDescription(id, description)
    }

    override suspend fun delete(id: String) = io { repo.deletePlaylist(id) }

    @Suppress("SpreadOperator") // UserDataRepository.addToPlaylist only takes a vararg.
    override suspend fun add(id: String, videos: List<StreamItem>) {
        io { repo.addToPlaylist(id, *videos.toTypedArray()) }
    }

    override suspend fun import(name: String, videoIds: List<String>) = io {
        repo.importPlaylists(listOf(PipedImportPlaylist(name, videos = videoIds)))
    }
}

/** Shows the dialogs about playlists over the browse screens, and tells what they changed. */
@Suppress("LongParameterList") // Scope/io/settings/notices/edits and test seams stay discrete.
class DesktopPlaylistDialogs(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val settings: SettingsStore,
    private val notices: DesktopOutside,
    private val onEdited: (PlaylistEdit) -> Unit,
    store: PlaylistStore = DesktopPlaylistStore(settings, io),
    private val chooseFile: (String) -> File? = ::chooseExportFile,
    private val loadPlaylist: suspend (String) -> Playlist = ::loadPlaylist,
    accessControl: AccessControl = AccessControl.instance,
) : PlaylistDialogHost {
    var dialog by mutableStateOf<PlaylistDialog?>(null)
        private set

    val editor = PlaylistEditor(scope, store, accessControl, Edits())

    override fun show(dialog: PlaylistDialog?) {
        this.dialog = dialog
    }

    /** Clones the playlist shown at [id] into the user's own playlists. */
    fun clone(id: String) {
        editor.clone("https://www.youtube.com/playlist?list=$id")
    }

    override val includesTime
        get() = settings.getBoolean(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, false)

    override fun export(id: String, name: String, format: ImportFormat, includesTime: Boolean) {
        settings.putBoolean(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, includesTime)
        val file = chooseFile(exportFileName(format, name, includesTime)) ?: return
        scope.launch {
            runCatching {
                withContext(io) {
                    file.writeText(ImportParser.formatPlaylists(listOf(loadPlaylist(id)), format))
                }
            }
                .onSuccess { notices.notify("Exported to ${file.name}") }
                .onFailure { notices.notify(it.message ?: "Could not export playlist") }
        }
    }

    @Composable
    fun Content() {
        dialog?.let { PlaylistDialogContent(it, editor, this) }
    }

    private inner class Edits : PlaylistEditHost {
        override fun tell(notice: PlaylistNotice) = notices.notify(notice.text)

        override fun tell(error: String) = notices.notify(error)

        override fun tellAdded(playlistName: String) = notices.notify("Added to $playlistName")

        override fun onChanged(change: PlaylistChange) = onEdited(change.toPlaylistEdit())
    }
}

internal fun exportFileName(
    format: ImportFormat,
    playlistName: String,
    includesTime: Boolean,
    now: LocalDateTime = LocalDateTime.now(),
): String {
    val time = if (includesTime) "-" + FileTimestamp.format(now) else ""
    return "${format.name.lowercase()}-$playlistName$time.${format.fileExtension}"
}

/** Edits are told as Android tells them: a null id means the playlist that may be shown. */
internal fun PlaylistChange.toPlaylistEdit() =
    when (this) {
        is PlaylistChange.Created -> PlaylistEdit(id, isDeleted = false, null, null)
        is PlaylistChange.Renamed -> PlaylistEdit(null, isDeleted = false, name, null)
        is PlaylistChange.Described -> PlaylistEdit(null, isDeleted = false, null, description)
        is PlaylistChange.Deleted -> PlaylistEdit(id, isDeleted = true, null, null)
    }

private val PlaylistNotice.text
    get() =
        when (this) {
            PlaylistNotice.CREATED -> "Playlist created"
            PlaylistNotice.CLONED -> "Playlist cloned"
            PlaylistNotice.SUCCESS -> "Done"
            PlaylistNotice.FAIL -> "Failed"
            PlaylistNotice.SERVER_ERROR -> "Server error"
            PlaylistNotice.UNKNOWN_ERROR -> "Unknown error"
        }

private fun chooseExportFile(suggested: String): File? {
    val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
    val dialog = FileDialog(owner, "Export playlist", FileDialog.SAVE)
    dialog.file = suggested
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}

private suspend fun loadPlaylist(id: String): Playlist =
    if (isYoutubePlaylistId(id)) {
        MediaServiceRepository.instance.getPlaylist(id)
    } else {
        UserDataRepository.instance.getPlaylist(id)
    }
