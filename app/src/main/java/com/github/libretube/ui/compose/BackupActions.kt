package com.github.libretube.ui.compose

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.ImportFormat
import com.github.libretube.helpers.BackupHelper
import com.github.libretube.helpers.ImportHelper
import com.github.libretube.obj.BackupFile
import com.github.libretube.ui.dialogs.BackupDialog
import com.github.libretube.ui.dialogs.RequireRestartDialog
import com.github.libretube.ui.preferences.BackupRestoreSettings as Formats
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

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

    init {
        activity.supportFragmentManager.setFragmentResultListener(
            BackupDialog.BACKUP_DIALOG_REQUEST_KEY,
            activity,
        ) { _, result ->
            result.getString(IntentData.backupFile)?.let {
                backupFile = Json.decodeFromString(it)
                createBackup.launch("tubik-backup-${TextUtils.getFileSafeTimeStampNow()}.json")
            }
        }
    }

    /** Returns false when [key] is not a backup action. */
    fun run(key: String): Boolean {
        when (key) {
            "import_subscriptions" ->
                choose(R.string.import_subscriptions_from, Formats.importSubscriptionFormatList) {
                    importSubscriptions.launch(ANY)
                }
            "export_subscriptions" ->
                export(
                    R.string.export_subscriptions_to,
                    Formats.exportSubscriptionFormatList,
                    "subscriptions",
                    exportSubscriptions::launch,
                )
            "import_playlists" ->
                choose(R.string.import_playlists_from, Formats.importPlaylistFormatList) {
                    importPlaylists.launch(arrayOf(ANY))
                }
            "export_playlists" ->
                export(
                    R.string.export_playlists_to,
                    Formats.exportPlaylistFormatList,
                    "playlists",
                    exportPlaylists::launch,
                )
            "import_watch_history" ->
                choose(R.string.import_watch_history, Formats.importWatchHistoryFormatList) {
                    importHistory.launch(arrayOf(ANY))
                }
            "backup" -> BackupDialog().show(activity.supportFragmentManager, null)
            "restore" -> restore.launch(Formats.JSON)
            else -> return false
        }
        return true
    }

    private fun choose(
        @StringRes title: Int,
        formats: List<ImportFormat>,
        onChosen: () -> Unit,
    ) =
        Formats.createImportFormatDialog(activity, title, formats) { chosen, _ ->
            format = chosen
            onChosen()
        }

    private fun export(
        @StringRes title: Int,
        formats: List<ImportFormat>,
        type: String,
        launch: (String) -> Unit,
    ) =
        Formats.createImportFormatDialog(activity, title, formats, isExport = true) {
            chosen,
            timestamp ->
            format = chosen
            launch(Formats.getExportFileName(activity, chosen, type, timestamp))
        }

    private fun creator(write: suspend (Uri) -> Unit) =
        activity.registerForActivityResult(CreateDocument(Formats.FILETYPE_ANY)) { uri ->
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
    }
}
