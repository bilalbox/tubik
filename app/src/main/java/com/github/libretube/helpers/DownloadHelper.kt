package com.github.libretube.helpers

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.downloads.DownloadLimits
import com.github.libretube.downloads.nioPath
import com.github.libretube.enums.FileType
import com.github.libretube.extensions.thumbnailNioPath
import com.github.libretube.parcelable.DownloadData
import com.github.libretube.services.DownloadService
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DownloadHelper {
    const val VIDEO_DIR = "video"
    const val AUDIO_DIR = "audio"
    const val SUBTITLE_DIR = "subtitle"
    const val THUMBNAIL_DIR = "thumbnail"
    const val PLAYLIST_THUMBNAIL_DIR = "playlist_thumbnail"
    const val DOWNLOAD_CHUNK_SIZE = DownloadLimits.DOWNLOAD_CHUNK_SIZE
    const val DEFAULT_TIMEOUT = DownloadLimits.DEFAULT_TIMEOUT_MS
    const val MAX_CONCURRENT_DOWNLOADS = DownloadLimits.MAX_CONCURRENT_DOWNLOADS

    fun getDownloadDir(context: Context, path: String): Path {
        val storageDir =
            try {
                context.getExternalFilesDir(null)!!
            } catch (e: Exception) {
                context.filesDir
            }
        return (storageDir.toPath() / path).createDirectories()
    }

    fun startDownloadService(context: Context, downloadData: DownloadData? = null) {
        val intent =
            Intent(context, DownloadService::class.java)
                .putExtra(IntentData.downloadData, downloadData)

        ContextCompat.startForegroundService(context, intent)
    }

    fun DownloadItem.getNotificationId(): Int {
        return Int.MAX_VALUE - id
    }

    fun extractDownloadInfoText(context: Context, download: DownloadWithItems): List<String> {
        val downloadInfo = mutableListOf<String>()
        download.downloadItems
            .firstOrNull { it.type == FileType.VIDEO }
            ?.let { videoItem ->
                downloadInfo.add(
                    context.getString(R.string.video) +
                        ": ${videoItem.format} ${videoItem.quality}",
                )
            }
        download.downloadItems
            .firstOrNull { it.type == FileType.AUDIO }
            ?.let { audioItem ->
                var infoString = ": ${audioItem.quality} ${audioItem.format})"
                if (audioItem.language != null) infoString += " ${audioItem.language}"
                downloadInfo.add(context.getString(R.string.audio) + infoString)
            }
        download.downloadItems
            .firstOrNull { it.type == FileType.SUBTITLE }
            ?.let {
                downloadInfo.add(context.getString(R.string.captions) + ": ${it.language}")
            }
        return downloadInfo
    }

    suspend fun deleteDownloadIncludingFiles(downloadWithItems: DownloadWithItems) {
        val download = downloadWithItems.download
        val items = downloadWithItems.downloadItems

        items.forEach {
            it.nioPath.deleteIfExists()
        }
        val _ = runCatching {
            download.thumbnailNioPath?.deleteIfExists()
        }

        withContext(Dispatchers.IO) {
            DatabaseHolder.Database.downloadDao().deleteDownload(download)
        }
    }
}
