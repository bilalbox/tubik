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

    private fun readText(context: Context, uri: Uri): String =
        context.contentResolver
            .openInputStream(uri)
            ?.use { it.bufferedReader().readText() }
            .orEmpty()

    private fun writeText(context: Context, uri: Uri, content: String) {
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(content.encodeToByteArray())
        }
    }

    /** Import subscriptions by a file uri */
    suspend fun importSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        try {
            when (
                val outcome = transfer().importSubscriptions(readText(context, uri), importFormat)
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
            Log.e(TAG(), e.toString())
            e.localizedMessage?.let { context.toastFromMainDispatcher(it) }
        }
    }

    /** Write the text to the document */
    suspend fun exportSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        val encoded = transfer().exportSubscriptions(importFormat)
        writeText(context, uri, encoded)
        context.toastFromMainDispatcher(R.string.exportsuccess)
    }

    /** Import Playlists */
    suspend fun importPlaylists(context: Context, uri: Uri, importFormat: ImportFormat) {
        val content = readText(context, uri)
        val fallbackName =
            if (importFormat == ImportFormat.YOUTUBECSV) {
                val fileName = DocumentFile.fromSingleUri(context, uri)?.name
                UserDataTransfer.extractYouTubeCsvPlaylistName(fileName)
                    ?: TextUtils.getFileSafeTimeStampNow()
            } else {
                TextUtils.getFileSafeTimeStampNow()
            }
        try {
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
            Log.e(TAG(), e.toString())
            e.localizedMessage?.let { context.toastFromMainDispatcher(it) }
        }
    }

    /** Export Playlists */
    suspend fun exportPlaylists(
        context: Context,
        uri: Uri,
        importFormat: ImportFormat,
        selectedPlaylistIds: List<String>? = null,
    ) {
        val encoded =
            runCatching { transfer().exportPlaylists(importFormat, selectedPlaylistIds) }
                .getOrNull() ?: return
        writeText(context, uri, encoded)
        context.toastFromMainDispatcher(R.string.exportsuccess)
    }

    suspend fun importWatchHistory(context: Context, uri: Uri, importFormat: ImportFormat) {
        when (transfer().importWatchHistory(readText(context, uri), importFormat)) {
            TransferOutcome.Empty -> context.toastFromMainDispatcher(R.string.emptyList)
            is TransferOutcome.Imported -> context.toastFromMainDispatcher(R.string.success)
            is TransferOutcome.UnsupportedFormat ->
                context.toastFromMainDispatcher(R.string.emptyList)
        }
    }
}
