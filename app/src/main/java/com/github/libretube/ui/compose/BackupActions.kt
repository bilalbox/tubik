package com.github.libretube.ui.compose

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.backup.BackupSerializer
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.enums.ImportFormat
import com.github.libretube.helpers.BackupHelper
import com.github.libretube.helpers.ImportHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.obj.BackupFile
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.shared.ui.settings.BackupRequest
import com.github.libretube.ui.dialogs.ImportFormatDialog
import com.github.libretube.ui.dialogs.RequireRestartDialog
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** File pickers behind the Backup page. Construct before [activity] is started. */
internal class BackupActions(private val activity: AppCompatActivity) {
    private val context = activity.applicationContext
    private var backupFile = BackupFile()
    var format = ImportFormat.NEWPIPE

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
        BackupHelper.createAdvancedBackup(context, it, backupFile)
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
            BackupAction.BACKUP -> backUp(request.sections)
            BackupAction.RESTORE -> restore.launch(JSON)
        }
    }

    private fun backUp(sections: Set<BackupSection>) {
        activity.lifecycleScope.launch {
            backupFile =
                withContext(Dispatchers.IO) {
                    BackupSerializer.createBackup(
                        database = DatabaseHolder.Database,
                        settings = PreferenceHelper.settingsStore,
                        sections = sections,
                    )
                }
            createBackup.launch("tubik-backup-${TextUtils.getFileSafeTimeStampNow()}.json")
        }
    }

    private fun fileName(type: String, request: BackupRequest) =
        ImportFormatDialog.getExportFileName(activity, format, type, request.includeTimestamp)

    private fun creator(write: suspend (Uri) -> Unit) =
        activity.registerForActivityResult(CreateDocument(ImportFormatDialog.FILETYPE_ANY)) { uri ->
            if (uri != null) activity.lifecycleScope.launch(Dispatchers.IO) { write(uri) }
        }

    private fun picker(read: suspend (Uri) -> Unit) =
        activity.registerForActivityResult(OpenMultipleDocuments()) { files ->
            files.forEach { inBackground { read(it) } }
        }

    // Imports outlive the screen, as they always have.
    private fun inBackground(block: suspend CoroutineScope.() -> Unit) {
        CoroutineScope(Dispatchers.IO).launch(block = block)
    }

    private companion object {
        const val ANY = "*/*"
        const val JSON = "application/json"
    }
}
