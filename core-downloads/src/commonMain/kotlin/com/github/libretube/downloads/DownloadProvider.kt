package com.github.libretube.downloads

import com.github.libretube.db.obj.DownloadItem
import okio.BufferedSink

sealed interface DownloadProgressResult {
    /** Failed to download an additional chunk of data. */
    data object Failed : DownloadProgressResult

    /** Successfully downloaded an additional chunk of data of size [bytes]. */
    class Progressed(val bytes: Long) : DownloadProgressResult

    /** Full [DownloadItem] is downloaded, the download can be stopped. */
    data object DownloadComplete : DownloadProgressResult
}

interface DownloadProvider {
    /** Start or continue downloading from the item's current byte / SABR position. */
    suspend fun downloadNextChunk(
        item: DownloadItem,
        sink: BufferedSink,
    ): DownloadProgressResult
}
