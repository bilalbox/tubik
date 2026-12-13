package com.github.libretube.downloads

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import kotlinx.coroutines.CancellationException

/** Outcome of enqueueing one video from a playlist for download. */
enum class PlaylistVideoEnqueueStatus {
    STARTED,
    ALREADY_DOWNLOADED,
    FAILED,
}

/** Counts of videos started vs skipped while enqueueing a playlist download. */
data class PlaylistEnqueueSummary(val started: Int, val skipped: Int)

/** Platform hooks supplied to [PlaylistDownloadCoordinator]. */
data class PlaylistDownloadHooks(
    val fetchPlaylist: suspend (playlistId: String, type: PlaylistType) -> Playlist,
    val fetchNextPage: suspend (playlistId: String, nextPage: String) -> Playlist,
    val insertPlaylist: suspend (DownloadPlaylist) -> Unit,
    val insertCrossRef: suspend (DownloadPlaylistVideosCrossRef) -> Unit,
    val prepareThumbnailPath: (playlistId: String) -> String,
    val downloadThumbnail: suspend (url: String, thumbnailPath: String) -> Unit,
    val enqueueVideo: suspend (videoId: String) -> PlaylistVideoEnqueueStatus,
    val onPlaylistLoaded: (totalVideos: Int) -> Unit = {},
    val onVideoProcessed: (processedCount: Int) -> Unit = {},
    val onPageFailure: suspend () -> Unit = {},
)

/**
 * Shared playlist-download enqueue coordinator: fetches playlist pages (with single-retry
 * pagination for public playlists), persists [DownloadPlaylist] and cross-ref rows, and enqueues
 * each video via [PlaylistDownloadHooks.enqueueVideo].
 */
class PlaylistDownloadCoordinator(private val hooks: PlaylistDownloadHooks) {
    suspend fun enqueue(playlistId: String, playlistType: PlaylistType): PlaylistEnqueueSummary {
        val playlist = hooks.fetchPlaylist(playlistId, playlistType)
        if (playlistType != PlaylistType.PRIVATE) {
            persistPlaylistMetadata(playlistId, playlist)
        }
        hooks.onPlaylistLoaded(playlist.videos)

        var started = 0
        var skipped = 0
        var processed = 0

        val first = enqueueStreams(playlistId, playlist.relatedStreams, processed)
        started += first.started
        skipped += first.skipped
        processed = first.processed

        if (playlistType != PlaylistType.PRIVATE) {
            val rest = enqueuePublicPages(playlistId, playlist.nextpage, processed)
            started += rest.started
            skipped += rest.skipped
        }

        return PlaylistEnqueueSummary(started = started, skipped = skipped)
    }

    private suspend fun persistPlaylistMetadata(playlistId: String, playlist: Playlist) {
        val thumbnailPath = hooks.prepareThumbnailPath(playlistId)
        hooks.insertPlaylist(
            DownloadPlaylist(
                playlistId = playlistId,
                title = playlist.name.orEmpty(),
                description = playlist.description,
                thumbnailPath = thumbnailPath,
            ),
        )
        val thumbnailUrl = playlist.thumbnailUrl
        if (!thumbnailUrl.isNullOrBlank()) {
            runCatching { hooks.downloadThumbnail(thumbnailUrl, thumbnailPath) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    private suspend fun enqueuePublicPages(
        playlistId: String,
        firstNextPage: String?,
        initialProcessed: Int,
    ): BatchResult {
        var started = 0
        var skipped = 0
        var processed = initialProcessed
        var pageToken = firstNextPage
        var alreadyRetriedOnce = false

        while (pageToken != null) {
            val page = runCatching {
                hooks.fetchNextPage(playlistId, pageToken)
            }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            when {
                page != null -> {
                    alreadyRetriedOnce = false
                    val counts = enqueueStreams(playlistId, page.relatedStreams, processed)
                    started += counts.started
                    skipped += counts.skipped
                    processed = counts.processed
                    pageToken = page.nextpage
                }
                alreadyRetriedOnce -> {
                    hooks.onPageFailure()
                    pageToken = null
                }
                else -> alreadyRetriedOnce = true
            }
        }
        return BatchResult(started, skipped, processed)
    }

    private suspend fun enqueueStreams(
        playlistId: String,
        streams: List<StreamItem>,
        initialProcessed: Int,
    ): BatchResult {
        var started = 0
        var skipped = 0
        var processed = initialProcessed
        for (stream in streams) {
            val videoId = stream.url?.toID().orEmpty()
            if (videoId.isBlank()) continue
            hooks.insertCrossRef(
                DownloadPlaylistVideosCrossRef(videoId = videoId, playlistId = playlistId),
            )
            when (hooks.enqueueVideo(videoId)) {
                PlaylistVideoEnqueueStatus.STARTED -> started++
                PlaylistVideoEnqueueStatus.ALREADY_DOWNLOADED -> skipped++
                PlaylistVideoEnqueueStatus.FAILED -> Unit
            }
            processed++
            hooks.onVideoProcessed(processed)
        }
        return BatchResult(started, skipped, processed)
    }

    private data class BatchResult(val started: Int, val skipped: Int, val processed: Int)
}
