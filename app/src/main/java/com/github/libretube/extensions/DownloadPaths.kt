package com.github.libretube.extensions

import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import com.github.libretube.ui.fragments.DownloadTab
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.fileSize

val DownloadItem.nioPath: Path
    get() = Path(path)

val DownloadItem.isFinished: Boolean
    get() = downloadSize > 0L && runCatching { nioPath.fileSize() }.getOrDefault(0L) >= downloadSize

val Download.thumbnailNioPath: Path?
    get() = thumbnailPath?.let(::Path)

val DownloadPlaylist.thumbnailNioPath: Path?
    get() = thumbnailPath?.let(::Path)

fun List<DownloadWithItems>.filterByTab(tab: DownloadTab) = filter { dl ->
    when (tab) {
        DownloadTab.AUDIO -> {
            dl.downloadItems.any { it.type == FileType.AUDIO } &&
                dl.downloadItems.none { it.type == FileType.VIDEO }
        }

        DownloadTab.VIDEO -> {
            dl.downloadItems.any { it.type == FileType.VIDEO } || dl.downloadItems.isEmpty()
        }

        DownloadTab.PLAYLIST ->
            throw IllegalArgumentException(
                "not applicable for playlist tab, playlistId must be passed",
            )
    }
}
