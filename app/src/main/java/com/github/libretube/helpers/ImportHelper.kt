package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.github.libretube.R
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.data.backup.ImportParser
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.enums.ImportFormat
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.util.TextUtils

object ImportHelper {
    // format: playlistName-videos.csv, where "videos" could also be i18ned to a different language
    private val csvPlaylistNameRegex = Regex("""(.*)-(\w+)\.csv""")

    /** Import subscriptions by a file uri */
    suspend fun importSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        try {
            val content =
                context.contentResolver
                    .openInputStream(uri)
                    ?.use {
                        it.bufferedReader().readText()
                    }
                    .orEmpty()
            val channelIds = ImportParser.parseSubscriptions(content, importFormat)
            SubscriptionHelper.importSubscriptions(channelIds)
            context.toastFromMainDispatcher(R.string.importsuccess)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG(), e.toString())
            val type = context.contentResolver.getType(uri)
            val message = context.getString(R.string.unsupported_file_format, type)
            context.toastFromMainDispatcher(message)
        } catch (e: Exception) {
            Log.e(TAG(), e.toString())
            e.localizedMessage?.let { context.toastFromMainDispatcher(it) }
        }
    }

    /** Write the text to the document */
    suspend fun exportSubscriptions(context: Context, uri: Uri, importFormat: ImportFormat) {
        val subs = SubscriptionHelper.getSubscriptions()
        val encoded = ImportParser.formatSubscriptions(subs, importFormat)
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(encoded.encodeToByteArray())
        }
        context.toastFromMainDispatcher(R.string.exportsuccess)
    }

    /** Import Playlists */
    suspend fun importPlaylists(context: Context, uri: Uri, importFormat: ImportFormat) {
        val content =
            context.contentResolver
                .openInputStream(uri)
                ?.use {
                    it.bufferedReader().readText()
                }
                .orEmpty()
        val fallbackName =
            if (importFormat == ImportFormat.YOUTUBECSV) {
                extractYTPlaylistName(context, uri) ?: TextUtils.getFileSafeTimeStampNow()
            } else {
                TextUtils.getFileSafeTimeStampNow()
            }
        val importPlaylists =
            ImportParser.parsePlaylists(
                content = content,
                format = importFormat,
                fallbackName = fallbackName,
                extractVideoIdFromUrl = { url -> TextUtils.getVideoIdFromUri(url.toUri()) },
            )

        if (importPlaylists.isEmpty()) {
            context.toastFromMainDispatcher(R.string.emptyList)
            return
        }

        try {
            PlaylistsHelper.importPlaylists(importPlaylists)
            context.toastFromMainDispatcher(R.string.success)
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
        val playlists = PlaylistsHelper.getAllPlaylistsWithVideos(selectedPlaylistIds)
        val encoded =
            runCatching { ImportParser.formatPlaylists(playlists, importFormat) }.getOrNull()
                ?: return
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(encoded.encodeToByteArray())
        }
        context.toastFromMainDispatcher(R.string.exportsuccess)
    }

    suspend fun importWatchHistory(context: Context, uri: Uri, importFormat: ImportFormat) {
        val content =
            context.contentResolver
                .openInputStream(uri)
                ?.use {
                    it.bufferedReader().readText()
                }
                .orEmpty()
        val videos = ImportParser.parseWatchHistory(content, importFormat)

        DatabaseHolder.Database.watchHistoryDao().insertAll(videos)

        if (videos.isEmpty()) {
            context.toastFromMainDispatcher(R.string.emptyList)
        } else {
            context.toastFromMainDispatcher(R.string.success)
        }
    }

    private fun extractYTPlaylistName(context: Context, uri: Uri): String? {
        val fileName = DocumentFile.fromSingleUri(context, uri)?.name

        return csvPlaylistNameRegex.find(fileName.orEmpty())?.groupValues?.getOrNull(1)
            ?: fileName?.removeSuffix(".csv")
    }
}
