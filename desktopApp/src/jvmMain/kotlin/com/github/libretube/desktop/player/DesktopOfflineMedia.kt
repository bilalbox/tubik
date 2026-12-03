package com.github.libretube.desktop.player

import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.downloads.nioPath
import com.github.libretube.enums.FileType
import java.io.File
import kotlin.io.path.exists
import kotlin.io.path.fileSize

/**
 * Builds a [DesktopMediaItem] from on-disk download files. Desktop downloads store separate
 * video-only and audio-only files under the Videos/`Tubik/` layout; a lone video file is treated as
 * muxed. Incomplete or missing files fail closed (no silent network fallback).
 *
 * When [audioOnly] is true (Downloads AUDIO tab), a ready audio file is preferred and video is
 * omitted so the player runs without a video surface. A muxed video-only download can still supply
 * audio in that mode.
 */
object DesktopOfflineMedia {
    const val INCOMPLETE_MESSAGE = "Download files are incomplete or missing"
    const val NOT_FOUND_MESSAGE = "No download found"

    fun mediaItem(
        entry: DownloadWithItems,
        channelOptOut: Boolean = false,
        audioOnly: Boolean = false,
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

        if (audioOnly) {
            val file = audioOnlyFile(audioReady, videoReady, audioItem)
            return DesktopMediaItem.localAudio(
                file = file,
                id = id,
                title = title,
                channelOptOut = channelOptOut,
                durationMs = durationMs,
            )
        }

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
            audioReady != null && videoItem == null ->
                DesktopMediaItem.localAudio(
                    file = audioReady.nioPath.toFile(),
                    id = id,
                    title = title,
                    channelOptOut = channelOptOut,
                    durationMs = durationMs,
                )
            else -> error(INCOMPLETE_MESSAGE)
        }
    }

    /** Ready audio file, or muxed video when there is no separate audio track. */
    private fun audioOnlyFile(
        audioReady: DownloadItem?,
        videoReady: DownloadItem?,
        audioItem: DownloadItem?,
    ): File =
        when {
            audioReady != null -> audioReady.nioPath.toFile()
            videoReady != null && audioItem == null -> videoReady.nioPath.toFile()
            else -> error(INCOMPLETE_MESSAGE)
        }
}

internal fun DownloadItem.isReadyOnDisk(): Boolean {
    val size = runCatching { if (nioPath.exists()) nioPath.fileSize() else 0L }.getOrDefault(0L)
    return size > 0L && (downloadSize <= 0L || size >= downloadSize)
}
