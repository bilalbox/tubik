package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.work.ExistingPeriodicWorkPolicy
import com.github.libretube.R
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.backup.BackupSerializer
import com.github.libretube.data.settings.AndroidSettingsStore
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.obj.BackupFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Backup and restore the preferences */
object BackupHelper {
    /**
     * Write a [BackupFile] with the selected [sections]. A null selection means it was lost, which
     * fails instead of writing an empty backup.
     */
    suspend fun createAdvancedBackup(context: Context, uri: Uri, sections: Set<BackupSection>?) {
        try {
            requireNotNull(sections) { "The backup selection was lost" }
            val backupFile =
                BackupSerializer.createBackup(
                    database = Database,
                    settings = PreferenceHelper.settingsStore,
                    sections = sections,
                )
            val encoded = BackupSerializer.encode(backupFile)
            checkNotNull(context.contentResolver.openOutputStream(uri)) { "Cannot open $uri" }
                .use { outputStream -> outputStream.write(encoded.encodeToByteArray()) }
            context.toastFromMainDispatcher(R.string.backup_creation_success)
        } catch (e: Exception) {
            Log.e(TAG(), "Error while writing backup: $e")
            context.toastFromMainDispatcher(R.string.backup_creation_failed)
        }
    }

    /** Restore data from a [BackupFile] */
    suspend fun restoreAdvancedBackup(context: Context, uri: Uri) =
        withContext(Dispatchers.IO) {
            val json =
                context.contentResolver.openInputStream(uri)?.use {
                    it.bufferedReader().readText()
                } ?: return@withContext
            val backupFile = BackupSerializer.decode(json)
            val settingsStore =
                AndroidSettingsStore(PreferenceManager.getDefaultSharedPreferences(context))
            BackupSerializer.restoreBackup(Database, settingsStore, backupFile)
            // Re-schedule the notification worker as some settings related to it might have changed
            NotificationHelper.enqueueWork(context, ExistingPeriodicWorkPolicy.UPDATE)
        }
}
