package com.github.libretube.shared.ui.downloads

import com.github.libretube.shared.ui.navigation.ScreenAction
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.delete_all_downloads
import com.github.libretube.shared.ui.resources.ic_delete

/** What is about to be deleted, which has to be confirmed. */
internal sealed interface Deletion {
    data class Video(val row: DownloadRow) : Deletion

    data class Playlist(val row: DownloadPlaylistRow) : Deletion
}

internal class DownloadsOrder(
    val changeSort: (DownloadSort) -> Unit,
    val sortPlaylists: (newestFirst: Boolean) -> Unit,
)

internal class DownloadsResume(val toggle: (DownloadRow) -> Unit, val all: () -> Unit)

internal class DownloadsActions(
    val selectTab: (DownloadTab) -> Unit,
    val order: DownloadsOrder,
    val openPlaylist: (DownloadPlaylistRow) -> Unit,
    val resume: DownloadsResume,
    val retry: () -> Unit,
    val confirmDeletion: (Deletion) -> Unit,
)

/** What the top bar offers. */
val DownloadsController.screenActions: List<ScreenAction>
    get() =
        if (state.showsPlaylists || state.shown.isEmpty()) emptyList()
        else
            listOf(
                ScreenAction(
                    Res.string.delete_all_downloads,
                    Res.drawable.ic_delete,
                    isInMenu = true,
                ) {
                    confirmsDeleteAll = true
                },
            )
