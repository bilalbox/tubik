package com.github.libretube.ui.activities

import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.github.libretube.enums.ImportFormat
import com.github.libretube.helpers.ImportHelper
import com.github.libretube.ui.dialogs.ImportFormatDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Exports one playlist to a file the user picks. Belongs to an activity because only those may
 * register for results; construct it together with [activity]. The pending choice is saved because
 * Android may kill the app while the picker is open.
 */
internal class PlaylistExportPicker(
    private val activity: AppCompatActivity,
    private val export: suspend (Uri, ImportFormat, String) -> Unit = { uri, format, playlistId ->
        ImportHelper.exportPlaylists(
            activity,
            uri,
            format,
            selectedPlaylistIds = listOf(playlistId),
        )
    },
) {
    private var pending: Bundle? = null

    private val createFile =
        activity.registerForActivityResult(CreateDocument(ImportFormatDialog.FILETYPE_ANY)) { uri ->
            val choice = choice()
            pending = Bundle.EMPTY
            val playlistId = choice.getString(STATE_PLAYLIST_ID)
            val format = ImportFormat.entries.find { it.name == choice.getString(STATE_FORMAT) }
            if (uri == null || playlistId == null || format == null)
                return@registerForActivityResult

            activity.lifecycleScope.launch(Dispatchers.IO) { export(uri, format, playlistId) }
        }

    init {
        activity.savedStateRegistry.registerSavedStateProvider(STATE) {
            choice()
        }
    }

    /**
     * Reads the restored state lazily: it isn't available yet while the activity is constructed.
     */
    private fun choice(): Bundle =
        pending
            ?: (activity.savedStateRegistry.consumeRestoredStateForKey(STATE) ?: Bundle.EMPTY)
                .also { pending = it }

    fun start(
        playlistId: String,
        playlistName: String,
        format: ImportFormat,
        includeTimestamp: Boolean,
    ) {
        pending =
            Bundle().apply {
                putString(STATE_PLAYLIST_ID, playlistId)
                putString(STATE_FORMAT, format.name)
            }
        createFile.launch(
            ImportFormatDialog.getExportFileName(activity, format, playlistName, includeTimestamp),
        )
    }

    private companion object {
        const val STATE = "playlist_export"
        const val STATE_PLAYLIST_ID = "playlist_id"
        const val STATE_FORMAT = "format"
    }
}
