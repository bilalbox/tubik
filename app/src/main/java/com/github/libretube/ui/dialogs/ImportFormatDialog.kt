package com.github.libretube.ui.dialogs

import android.content.Context
import com.github.libretube.enums.ImportFormat
import com.github.libretube.enums.value
import com.github.libretube.util.TextUtils

/** The names of exported files. */
object ImportFormatDialog {
    /** Mimetype to use to create new files when setting extension manually */
    const val FILETYPE_ANY = "application/octet-stream"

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
