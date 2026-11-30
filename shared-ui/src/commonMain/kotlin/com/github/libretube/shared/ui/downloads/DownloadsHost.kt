package com.github.libretube.shared.ui.downloads

import com.github.libretube.db.obj.Download
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.add_to_queue
import com.github.libretube.shared.ui.resources.delete
import com.github.libretube.shared.ui.resources.export
import com.github.libretube.shared.ui.resources.go_to_video
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_export
import com.github.libretube.shared.ui.resources.ic_headphones
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_playlist
import com.github.libretube.shared.ui.resources.ic_queue
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.playOnBackground
import com.github.libretube.shared.ui.resources.play_next
import com.github.libretube.shared.ui.resources.share

/** Where downloads lead to. */
interface DownloadsHost {
    fun play(row: DownloadRow, state: DownloadsState)

    fun shuffle(state: DownloadsState)

    fun showOptions(row: DownloadRow, state: DownloadsState, onDelete: () -> Unit)

    /** The day it was uploaded. */
    fun details(download: Download): String

    fun formatSize(bytes: Long): String
}

/** What can be done with a download. */
enum class DownloadOption {
    PLAY_ON_BACKGROUND,
    SHARE,
    DELETE,
    EXPORT,
    GO_TO_VIDEO,
    PLAY_NEXT,
    ADD_TO_QUEUE,
}

/** @param canQueue whether another download is playing */
fun downloadOptions(isOnline: Boolean, canQueue: Boolean): List<DownloadOption> =
    DownloadOption.entries.filter {
        when (it) {
            DownloadOption.GO_TO_VIDEO -> isOnline
            DownloadOption.PLAY_NEXT,
            DownloadOption.ADD_TO_QUEUE -> canQueue
            else -> true
        }
    }

fun DownloadOption.toSheetItem(onSelect: () -> Unit): SheetItem {
    val (title, icon) =
        when (this) {
            DownloadOption.PLAY_ON_BACKGROUND ->
                Res.string.playOnBackground to Res.drawable.ic_headphones
            DownloadOption.SHARE -> Res.string.share to Res.drawable.ic_share
            DownloadOption.DELETE -> Res.string.delete to Res.drawable.ic_delete
            DownloadOption.EXPORT -> Res.string.export to Res.drawable.ic_export
            DownloadOption.GO_TO_VIDEO -> Res.string.go_to_video to Res.drawable.ic_play
            DownloadOption.PLAY_NEXT -> Res.string.play_next to Res.drawable.ic_playlist
            DownloadOption.ADD_TO_QUEUE -> Res.string.add_to_queue to Res.drawable.ic_queue
        }
    return SheetItem(title, icon, onSelect = onSelect)
}
