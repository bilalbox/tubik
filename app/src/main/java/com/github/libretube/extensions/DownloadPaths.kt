package com.github.libretube.extensions

import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.shared.ui.downloads.DownloadTab
import com.github.libretube.shared.ui.downloads.tab
import java.nio.file.Path
import kotlin.io.path.Path

val Download.thumbnailNioPath: Path?
    get() = thumbnailPath?.let(::Path)

val DownloadPlaylist.thumbnailNioPath: Path?
    get() = thumbnailPath?.let(::Path)

fun List<DownloadWithItems>.filterByTab(tab: DownloadTab) = filter { it.tab == tab }
