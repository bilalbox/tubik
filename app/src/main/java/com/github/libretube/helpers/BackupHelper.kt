package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.work.ExistingPeriodicWorkPolicy
import com.github.libretube.R
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.settings.AndroidSettingsStore
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.domain.backup.UserDataTransfer
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.obj.BackupFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Backup and restore the preferences via [UserDataTransfer]. */
object BackupHelper {
    /**
     * Write a [BackupFile] with the selected [sections]. A null selection means it was lost, which
     * fails instead of writing an empty backup.
     */
    suspend fun createAdvancedBackup(context: Context, uri: Uri, sections: Set<BackupSection>?) {
        try {
            requireNotNull(sections) { "The backup selection was lost" }
            val encoded =
                UserDataTransfer(settings = PreferenceHelper.settingsStore, database = { Database })
                    .createBackup(sections)
            DocumentText.write(context, uri, encoded)
            context.toastFromMainDispatcher(R.string.backup_creation_success)
        } catch (e: Exception) {
            Log.e(TAG(), "Error while writing backup: $e")
            context.toastFromMainDispatcher(R.string.backup_creation_failed)
        }
    }

    /** Restore data from a [BackupFile]. Returns whether it worked; a failure is shown. */
    suspend fun restoreAdvancedBackup(context: Context, uri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val json = DocumentText.read(context, uri)
                val settingsStore =
                    AndroidSettingsStore(PreferenceManager.getDefaultSharedPreferences(context))
                UserDataTransfer(settings = settingsStore, database = { Database })
                    .restoreBackup(json)
                // Re-schedule the notification worker, whose settings might have changed
                NotificationHelper.enqueueWork(context, ExistingPeriodicWorkPolicy.UPDATE)
                true
            } catch (e: Exception) {
                DocumentText.reportFailure(context, uri, e)
                false
            }
        }
}
