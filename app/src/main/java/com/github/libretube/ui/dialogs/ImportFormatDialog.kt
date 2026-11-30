package com.github.libretube.ui.dialogs

import android.content.Context
import android.view.LayoutInflater
import androidx.annotation.StringRes
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.databinding.DialogImportExportFormatChooserBinding
import com.github.libretube.enums.ImportFormat
import com.github.libretube.enums.value
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.util.TextUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Format chooser for playlist exports outside Settings, until Plan 027 migrates them. */
object ImportFormatDialog {
    /** Mimetype to use to create new files when setting extension manually */
    const val FILETYPE_ANY = "application/octet-stream"

    fun show(
        context: Context,
        @StringRes titleStringId: Int,
        formats: List<ImportFormat>,
        isExport: Boolean = false,
        onConfirm: (ImportFormat, Boolean) -> Unit,
    ) {
        var selectedIndex = 0

        val dialog =
            MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(titleStringId))
                .setSingleChoiceItems(
                    formats.map { context.getString(it.value) }.toTypedArray(),
                    selectedIndex,
                ) { _, i ->
                    selectedIndex = i
                }

        val layoutInflater = LayoutInflater.from(context)
        val binding = DialogImportExportFormatChooserBinding.inflate(layoutInflater)
        binding.includeTimestamp.isChecked =
            PreferenceHelper.getBoolean(
                PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME,
                false,
            )
        if (isExport) {
            dialog.setView(binding.root)
        }

        dialog
            .setPositiveButton(R.string.okay) { _, _ ->
                if (isExport)
                    PreferenceHelper.putBoolean(
                        PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME,
                        binding.includeTimestamp.isChecked,
                    )

                onConfirm(formats[selectedIndex], binding.includeTimestamp.isChecked)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun getExportFileName(
        context: Context,
        format: ImportFormat,
        type: String,
        includeTimestamp: Boolean,
    ): String {
        var baseString = context.getString(format.value).lowercase()
        baseString += "-${type}"

        if (includeTimestamp) {
            baseString += "-${TextUtils.getFileSafeTimeStampNow()}"
        }

        return "${baseString}.${format.fileExtension}"
    }
}
