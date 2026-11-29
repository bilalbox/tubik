package com.github.libretube.ui.dialogs

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.data.backup.BackupSerializer
import com.github.libretube.data.settings.AndroidSettingsStore
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.PreferenceHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BackupDialog : DialogFragment() {
    private data class BackupOption(
        @StringRes val name: Int,
        val section: BackupSection,
    )

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val backupOptions =
            listOf(
                BackupOption(R.string.watch_history, BackupSection.WATCH_HISTORY),
                BackupOption(R.string.watch_positions, BackupSection.WATCH_POSITIONS),
                BackupOption(R.string.search_history, BackupSection.SEARCH_HISTORY),
                BackupOption(R.string.local_subscriptions, BackupSection.LOCAL_SUBSCRIPTIONS),
                BackupOption(R.string.series, BackupSection.SERIES),
                BackupOption(R.string.local_playlists, BackupSection.LOCAL_PLAYLISTS),
                BackupOption(R.string.channel_groups, BackupSection.SUBSCRIPTION_GROUPS),
                BackupOption(R.string.preferences, BackupSection.PREFERENCES),
            )

        val backupItems = backupOptions.map { context?.getString(it.name)!! }.toTypedArray()
        val selected = BooleanArray(backupOptions.size) { true }

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.backup)
            .setMultiChoiceItems(backupItems, selected) { _, index, newValue ->
                selected[index] = newValue
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.backup, null)
            .show()
            .apply {
                getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                    requireDialog().hide()

                    lifecycleScope.launch(Dispatchers.IO) {
                        val chosenSections =
                            backupOptions
                                .filterIndexed { index, _ -> selected[index] }
                                .mapTo(mutableSetOf()) { it.section }
                        val backupFile =
                            BackupSerializer.createBackup(
                                database = Database,
                                settings = AndroidSettingsStore(PreferenceHelper.settings),
                                sections = chosenSections,
                            )
                        val encodedBackupFile = BackupSerializer.encode(backupFile)
                        setFragmentResult(
                            BACKUP_DIALOG_REQUEST_KEY,
                            legacyBundleOf(IntentData.backupFile to encodedBackupFile),
                        )

                        dialog?.dismiss()
                    }
                }
            }
    }

    companion object {
        const val BACKUP_DIALOG_REQUEST_KEY = "backup_dialog_request_key"
    }
}
