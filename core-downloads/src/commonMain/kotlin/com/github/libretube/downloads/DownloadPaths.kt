package com.github.libretube.downloads

import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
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

/** Subdirectories under the download root; mirrors Android `DownloadHelper` layout. */
object DownloadLayout {
    const val VIDEO_DIR = "video"
    const val AUDIO_DIR = "audio"
    const val SUBTITLE_DIR = "subtitle"
    const val THUMBNAIL_DIR = "thumbnail"
    const val PLAYLIST_THUMBNAIL_DIR = "playlist_thumbnail"

    fun subdirectory(type: FileType): String =
        when (type) {
            FileType.AUDIO -> AUDIO_DIR
            FileType.VIDEO -> VIDEO_DIR
            FileType.SUBTITLE -> SUBTITLE_DIR
        }
}

/** Resolves `[root]/[type]/[fileName]`, creating the type directory as needed. */
class RootDownloadPathResolver(private val root: Path) : DownloadPathResolver {
    override fun path(type: FileType, fileName: String): Path =
        root.resolve(DownloadLayout.subdirectory(type)).createDirectories().resolve(fileName)
}
