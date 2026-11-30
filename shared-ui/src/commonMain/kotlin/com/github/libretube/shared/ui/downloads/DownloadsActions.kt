package com.github.libretube.shared.ui.downloads

/** What is about to be deleted, which has to be confirmed. */
internal sealed interface Deletion {
    data class Video(val row: DownloadRow) : Deletion

    data class Playlist(val row: DownloadPlaylistRow) : Deletion

    data object All : Deletion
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
