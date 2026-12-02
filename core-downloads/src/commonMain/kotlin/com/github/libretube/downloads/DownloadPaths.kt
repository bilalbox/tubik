package com.github.libretube.downloads

import com.github.libretube.db.obj.DownloadItem
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.fileSize

val DownloadItem.nioPath: Path
    get() = Path(path)

val DownloadItem.isFinished: Boolean
    get() = downloadSize > 0L && runCatching { nioPath.fileSize() }.getOrDefault(0L) >= downloadSize

object DownloadLimits {
    const val DOWNLOAD_CHUNK_SIZE = 8L * 1024
    const val DEFAULT_TIMEOUT_MS = 15_000
    const val MAX_CONCURRENT_DOWNLOADS = 6
    const val BYTES_PER_REQUEST = 512 * 1024L
}
