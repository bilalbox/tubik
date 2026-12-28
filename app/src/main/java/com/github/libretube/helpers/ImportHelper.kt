package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.github.libretube.R
import com.github.libretube.domain.backup.TransferOutcome
import com.github.libretube.domain.backup.UserDataTransfer
import com.github.libretube.enums.ImportFormat
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.util.TextUtils

/** Thin Android URI I/O adapter delegating import/export workflows to [UserDataTransfer]. */
object ImportHelper {
    private fun transfer() = UserDataTransfer(settings = PreferenceHelper.settingsStore)

    /** Import subscriptions by a file uri */
    suspend fun importSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        try {
            when (
                val outcome =
                    transfer().importSubscriptions(DocumentText.read(context, uri), importFormat)
            ) {
                is TransferOutcome.Imported,
                TransferOutcome.Empty -> context.toastFromMainDispatcher(R.string.importsuccess)
                is TransferOutcome.UnsupportedFormat -> {
                    Log.e(TAG(), outcome.cause.toString())
                    val type = context.contentResolver.getType(uri)
                    val message = context.getString(R.string.unsupported_file_format, type)
                    context.toastFromMainDispatcher(message)
                }
            }
        } catch (e: Exception) {
            DocumentText.reportFailure(context, uri, e)
        }
    }

    /** Write the text to the document */
    suspend fun exportSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        export(context, uri) { transfer().exportSubscriptions(importFormat) }
    }

    /** Import Playlists */
    suspend fun importPlaylists(context: Context, uri: Uri, importFormat: ImportFormat) {
        try {
            val content = DocumentText.read(context, uri)
            val fallbackName =
                if (importFormat == ImportFormat.YOUTUBECSV) {
                    val fileName = DocumentFile.fromSingleUri(context, uri)?.name
                    UserDataTransfer.extractYouTubeCsvPlaylistName(fileName)
                        ?: TextUtils.getFileSafeTimeStampNow()
                } else {
                    TextUtils.getFileSafeTimeStampNow()
                }
            val outcome =
                transfer()
                    .importPlaylists(
                        content = content,
                        format = importFormat,
                        fallbackName = fallbackName,
                        extractVideoId = { url -> TextUtils.getVideoIdFromUri(url.toUri()) },
                    )
            when (outcome) {
                TransferOutcome.Empty -> context.toastFromMainDispatcher(R.string.emptyList)
                is TransferOutcome.Imported -> context.toastFromMainDispatcher(R.string.success)
                is TransferOutcome.UnsupportedFormat -> {
                    Log.e(TAG(), outcome.cause.toString())
                    outcome.cause.localizedMessage?.let { context.toastFromMainDispatcher(it) }
                }
            }
        } catch (e: Exception) {
            DocumentText.reportFailure(context, uri, e)
        }
    }

    /** Export Playlists */
    suspend fun exportPlaylists(
        context: Context,
        uri: Uri,
        importFormat: ImportFormat,
        selectedPlaylistIds: List<String>? = null,
    ) {
        export(context, uri) { transfer().exportPlaylists(importFormat, selectedPlaylistIds) }
    }

    suspend fun importWatchHistory(context: Context, uri: Uri, importFormat: ImportFormat) {
        try {
            when (transfer().importWatchHistory(DocumentText.read(context, uri), importFormat)) {
                TransferOutcome.Empty -> context.toastFromMainDispatcher(R.string.emptyList)
                is TransferOutcome.Imported -> context.toastFromMainDispatcher(R.string.success)
                is TransferOutcome.UnsupportedFormat ->
                    context.toastFromMainDispatcher(R.string.emptyList)
            }
        } catch (e: Exception) {
            DocumentText.reportFailure(context, uri, e)
        }
    }

    private suspend fun export(context: Context, uri: Uri, encode: suspend () -> String) {
        try {
            DocumentText.write(context, uri, encode())
            context.toastFromMainDispatcher(R.string.exportsuccess)
        } catch (e: Exception) {
            DocumentText.reportFailure(context, uri, e)
        }
    }
}
