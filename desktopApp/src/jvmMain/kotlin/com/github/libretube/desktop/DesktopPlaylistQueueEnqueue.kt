package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.app.PlaylistRef
import com.github.libretube.util.PlayingQueue

/**
 * Fetches a playlist (and public next pages) and appends streams to [PlayingQueue].
 *
 * Mirrors Android `PlayingQueue.insertPlaylist` for the ADD_TO_QUEUE case (`newCurrentStream =
 * null`), with injectable ports for hermetic tests — same paging shape as
 * [DesktopPlaylistDownloadEnqueue].
 */
class DesktopPlaylistQueueEnqueue(
    private val fetchPlaylist: suspend (String, PlaylistType) -> Playlist = { id, type ->
        DomainRuntime.playlistFetcher(id, type)
    },
    private val fetchNextPage: suspend (String, String) -> Playlist = { id, page ->
        MediaServiceRepository.instance.getPlaylistNextPage(id, page)
    },
    private val addStreams: (List<StreamItem>) -> Unit = { streams ->
        for (stream in streams) PlayingQueue.add(stream)
    },
) {
    /**
     * Appends playlist videos to the queue. Returns the first stream (if any) so callers can start
     * playback without a second fetch.
     */
    suspend fun enqueueNow(playlist: PlaylistRef): StreamItem? {
        val remote = fetchPlaylist(playlist.id, playlist.type)
        addStreams(remote.relatedStreams)
        if (playlist.type != PlaylistType.PRIVATE) {
            enqueuePublicPages(playlist.id, remote.nextpage)
        }
        return remote.relatedStreams.firstOrNull()
    }

    private suspend fun enqueuePublicPages(playlistId: String, firstNextPage: String?) {
        var pageToken = firstNextPage
        var alreadyRetriedOnce = false
        while (true) {
            val token = pageToken ?: break
            val page = runCatching { fetchNextPage(playlistId, token) }.getOrNull()
            when {
                page != null -> {
                    alreadyRetriedOnce = false
                    addStreams(page.relatedStreams)
                    pageToken = page.nextpage
                }
                alreadyRetriedOnce -> pageToken = null
                else -> alreadyRetriedOnce = true
            }
        }
    }
}
