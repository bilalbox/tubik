package com.github.libretube.ui.compose

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.appcompat.app.AppCompatActivity
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.enums.ImportFormat
import com.github.libretube.helpers.BackupHelper
import com.github.libretube.helpers.ImportHelper
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.shared.ui.settings.BackupRequest
import com.github.libretube.ui.dialogs.ImportFormatDialog
import com.github.libretube.ui.dialogs.RequireRestartDialog
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * File pickers behind the Backup page. Construct after [activity] has restored its saved state and
 * before it is started. The pending choices are saved because Android may kill the app while a
 * picker is open.
 */
internal class BackupActions(
    private val activity: AppCompatActivity,
    private val writeBackup: suspend (Context, Uri, Set<BackupSection>?) -> Unit =
        BackupHelper::createAdvancedBackup,
) {
    private val context = activity.applicationContext
    private val restored = activity.savedStateRegistry.consumeRestoredStateForKey(STATE)
    private var sections: Set<BackupSection>? =
        restored
            ?.getStringArrayList(STATE_SECTIONS)
            ?.mapNotNull { name -> BackupSection.entries.find { it.name == name } }
            ?.toSet()
    var format =
        ImportFormat.entries.find { it.name == restored?.getString(STATE_FORMAT) }
            ?: ImportFormat.NEWPIPE

    init {
        activity.savedStateRegistry.registerSavedStateProvider(STATE) {
            Bundle().apply {
                putString(STATE_FORMAT, format.name)
                sections?.let {
                    putStringArrayList(STATE_SECTIONS, ArrayList(it.map { s -> s.name }))
                }
            }
        }
    }

    private val restore =
        activity.registerForActivityResult(GetContent()) { uri ->
            if (uri != null)
                inBackground {
                    BackupHelper.restoreAdvancedBackup(context, uri)
                    withContext(Dispatchers.Main) {
                        // Fails if the activity is already gone.
                        runCatching {
                            RequireRestartDialog().show(activity.supportFragmentManager, null)
                        }
                    }
                }
        }
    private val createBackup = creator {
        writeBackup(context, it, sections)
    }
    private val importSubscriptions =
        activity.registerForActivityResult(GetContent()) { uri ->
            if (uri != null) inBackground { ImportHelper.importSubscriptions(context, uri, format) }
        }
    private val exportSubscriptions = creator {
        ImportHelper.exportSubscriptions(context, it, format)
    }
    private val importPlaylists = picker { ImportHelper.importPlaylists(context, it, format) }
    private val exportPlaylists = creator { ImportHelper.exportPlaylists(context, it, format) }
    private val importHistory = picker { ImportHelper.importWatchHistory(context, it, format) }

    fun run(request: BackupRequest) {
        request.format?.let { format = it }
        when (request.action) {
            BackupAction.IMPORT_SUBSCRIPTIONS -> importSubscriptions.launch(ANY)
            BackupAction.EXPORT_SUBSCRIPTIONS ->
                exportSubscriptions.launch(fileName("subscriptions", request))
            BackupAction.IMPORT_PLAYLISTS -> importPlaylists.launch(arrayOf(ANY))
            BackupAction.EXPORT_PLAYLISTS -> exportPlaylists.launch(fileName("playlists", request))
            BackupAction.IMPORT_WATCH_HISTORY -> importHistory.launch(arrayOf(ANY))
            BackupAction.BACKUP -> {
                sections = request.sections
                createBackup.launch("tubik-backup-${TextUtils.getFileSafeTimeStampNow()}.json")
            }
            BackupAction.RESTORE -> restore.launch(JSON)
        }
    }

    private fun fileName(type: String, request: BackupRequest) =
        ImportFormatDialog.getExportFileName(activity, format, type, request.includeTimestamp)

    private fun creator(write: suspend (Uri) -> Unit) =
        activity.registerForActivityResult(CreateDocument(ImportFormatDialog.FILETYPE_ANY)) { uri ->
            if (uri != null) inBackground { write(uri) }
        }

    private fun picker(read: suspend (Uri) -> Unit) =
        activity.registerForActivityResult(OpenMultipleDocuments()) { files ->
            files.forEach { inBackground { read(it) } }
        }

    // Imports and exports outlive the screen, so leaving it never truncates a file.
    private fun inBackground(block: suspend CoroutineScope.() -> Unit) {
        CoroutineScope(Dispatchers.IO).launch(block = block)
    }

    private companion object {
        const val ANY = "*/*"
        const val JSON = "application/json"
        const val STATE = "backup_actions"
        const val STATE_FORMAT = "format"
        const val STATE_SECTIONS = "sections"
    }
}
