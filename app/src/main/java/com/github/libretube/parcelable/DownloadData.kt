package com.github.libretube.parcelable

import android.os.Parcelable
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toDownloadItem
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import kotlinx.parcelize.Parcelize

@Parcelize
data class DownloadData(
    val videoId: String,
    val videoFormat: String?,
    val videoQuality: String?,
    val audioFormat: String?,
    val audioQuality: String?,
    val audioLanguage: String?,
    val subtitleCode: String?,
) : Parcelable

@Suppress("CyclomaticComplexMethod") // Matches legacy stream selection rules across video/audio/sub
fun Streams.toDownloadItems(downloadData: DownloadData): List<DownloadItem> {
    val id = downloadData.videoId
    val videoFormat = downloadData.videoFormat
    val videoQuality = downloadData.videoQuality
    val audioFormat = downloadData.audioFormat
    val audioQuality = downloadData.audioQuality
    val audioTrackLocale = downloadData.audioLanguage
    val subCode = downloadData.subtitleCode
    val items = mutableListOf<DownloadItem>()

    if (!videoQuality.isNullOrEmpty() && !videoFormat.isNullOrEmpty()) {
        val stream =
            videoStreams.find { it.quality == videoQuality && it.format == videoFormat }
                ?: videoStreams.find { it.quality == videoQuality }
                ?: videoStreams.firstOrNull()
        stream?.toDownloadItem(FileType.VIDEO, id)?.let(items::add)
    }

    if (!audioQuality.isNullOrEmpty() && !audioFormat.isNullOrEmpty()) {
        val stream =
            audioStreams.find {
                it.quality == audioQuality &&
                    it.format == audioFormat &&
                    (audioTrackLocale.isNullOrEmpty() || it.audioTrackLocale == audioTrackLocale)
            }
                ?: audioStreams.find { it.quality == audioQuality && it.format == audioFormat }
                ?: audioStreams.find { it.format == audioFormat }
                ?: audioStreams.firstOrNull()
        stream?.toDownloadItem(FileType.AUDIO, id)?.let(items::add)
    }

    if (!subCode.isNullOrEmpty()) {
        val subtitle = subtitles.find { it.code == subCode }
        subtitle?.toDownloadItem(id)?.let(items::add)
    }

    return items
}
