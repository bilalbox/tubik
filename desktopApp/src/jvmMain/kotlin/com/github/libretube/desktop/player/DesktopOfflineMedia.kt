package com.github.libretube.desktop.player

import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.downloads.nioPath
import com.github.libretube.enums.FileType
import kotlin.io.path.exists
import kotlin.io.path.fileSize

/**
 * Builds a [DesktopMediaItem] from on-disk download files. Desktop downloads store separate
 * video-only and audio-only files under the Videos/`Tubik/` layout; a lone video file is treated as
 * muxed. Incomplete or missing files fail closed (no silent network fallback).
 */
object DesktopOfflineMedia {
    const val INCOMPLETE_MESSAGE = "Download files are incomplete or missing"
    const val AUDIO_ONLY_MESSAGE = "Audio-only offline playback arrives in a later build"
    const val NOT_FOUND_MESSAGE = "No download found"

    fun mediaItem(
        entry: DownloadWithItems,
        channelOptOut: Boolean = false,
    ): DesktopMediaItem {
        val items = entry.downloadItems
        val videoItem = items.firstOrNull { it.type == FileType.VIDEO }
        val audioItem = items.firstOrNull { it.type == FileType.AUDIO }
        val videoReady = videoItem?.takeIf { it.isReadyOnDisk() }
        val audioReady = audioItem?.takeIf { it.isReadyOnDisk() }
        val download = entry.download
        val id = download.videoId
        val title = download.title.ifBlank { id }
        val durationMs = (download.duration ?: 0L) * 1_000L

        return when {
            videoReady != null && audioReady != null ->
                DesktopMediaItem.local(
                    video = videoReady.nioPath.toFile(),
                    audio = audioReady.nioPath.toFile(),
                    id = id,
                    title = title,
                    channelOptOut = channelOptOut,
                    durationMs = durationMs,
                )
            videoReady != null && audioItem == null ->
                DesktopMediaItem.local(
                    file = videoReady.nioPath.toFile(),
                    id = id,
                    title = title,
                    channelOptOut = channelOptOut,
                    durationMs = durationMs,
                )
            audioReady != null && videoItem == null -> error(AUDIO_ONLY_MESSAGE)
            else -> error(INCOMPLETE_MESSAGE)
        }
    }
}

internal fun DownloadItem.isReadyOnDisk(): Boolean {
    val size = runCatching { if (nioPath.exists()) nioPath.fileSize() else 0L }.getOrDefault(0L)
    return size > 0L && (downloadSize <= 0L || size >= downloadSize)
}
