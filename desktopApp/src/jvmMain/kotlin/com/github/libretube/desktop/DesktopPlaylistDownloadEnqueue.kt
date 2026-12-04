package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.downloads.DownloadLayout
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.app.PlaylistRef
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * In-process playlist download enqueue (no FGS). Mirrors Android `PlaylistDownloadEnqueueService`:
 * fetch playlist pages, insert [DownloadPlaylist] + cross-refs, enqueue each missing video via
 * [DesktopDownloadStarter] with default qualities.
 */
@Suppress("LongParameterList") // Ports for scope/io/root/starter/store/fetch/http/notice.
class DesktopPlaylistDownloadEnqueue(
    private val scope: CoroutineScope,
    private val downloadRoot: () -> Path,
    private val enqueueVideo: suspend (String) -> DesktopEnqueueResult,
    private val onNotice: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val insertPlaylist: suspend (DownloadPlaylist) -> Unit = {
        DomainRuntime.database().downloadDao().insertPlaylist(it)
    },
    private val insertCrossRef: suspend (DownloadPlaylistVideosCrossRef) -> Unit = {
        DomainRuntime.database().downloadDao().insertPlaylistVideoConnection(it)
    },
    private val fetchPlaylist: suspend (String, PlaylistType) -> Playlist = { id, type ->
        DomainRuntime.playlistFetcher(id, type)
    },
    private val fetchNextPage: suspend (String, String) -> Playlist = { id, page ->
        MediaServiceRepository.instance.getPlaylistNextPage(id, page)
    },
    private val http: OkHttpClient = OkHttpClient(),
) {
    fun enqueue(playlist: PlaylistRef) {
        scope.launch(io) {
            runCatching { enqueueNow(playlist) }
                .onFailure { error ->
                    onNotice(error.localizedMessage ?: "Could not enqueue playlist")
                }
        }
    }

    /** Testable body: returns (started, skipped) counts. */
    suspend fun enqueueNow(playlist: PlaylistRef): Pair<Int, Int> {
        onNotice("Enqueueing playlist “${playlist.name}”…")
        val remote = fetchPlaylist(playlist.id, playlist.type)
        if (playlist.type != PlaylistType.PRIVATE) {
            insertPlaylistMetadata(playlist.id, remote)
        }
        var started = 0
        var skipped = 0
        val first = enqueueStreams(playlist.id, remote.relatedStreams)
        started += first.first
        skipped += first.second

        if (playlist.type != PlaylistType.PRIVATE) {
            val more = enqueuePublicPages(playlist.id, remote.nextpage)
            started += more.first
            skipped += more.second
        }
        onNotice(progressNotice(playlist.name, started, skipped))
        return started to skipped
    }

    private suspend fun enqueuePublicPages(
        playlistId: String,
        firstNextPage: String?,
    ): Pair<Int, Int> {
        var started = 0
        var skipped = 0
        var pageToken = firstNextPage
        var alreadyRetriedOnce = false
        while (true) {
            val token = pageToken ?: break
            val page = runCatching { fetchNextPage(playlistId, token) }.getOrNull()
            when {
                page != null -> {
                    alreadyRetriedOnce = false
                    val counts = enqueueStreams(playlistId, page.relatedStreams)
                    started += counts.first
                    skipped += counts.second
                    pageToken = page.nextpage
                }
                alreadyRetriedOnce -> {
                    onNotice("Could not load the rest of the playlist")
                    pageToken = null
                }
                else -> alreadyRetriedOnce = true
            }
        }
        return started to skipped
    }

    private suspend fun insertPlaylistMetadata(playlistId: String, playlist: Playlist) {
        val root = downloadRoot()
        Files.createDirectories(root)
        val thumbnailPath =
            root.resolve(DownloadLayout.PLAYLIST_THUMBNAIL_DIR).resolve(playlistId).also {
                Files.createDirectories(it.parent)
            }
        insertPlaylist(
            DownloadPlaylist(
                playlistId = playlistId,
                title = playlist.name.orEmpty(),
                description = playlist.description,
                thumbnailPath = thumbnailPath.toString(),
            ),
        )
        val url = playlist.thumbnailUrl
        if (!url.isNullOrBlank()) {
            runCatching { downloadThumbnail(url, thumbnailPath) }
        }
    }

    private suspend fun enqueueStreams(
        playlistId: String,
        streams: List<StreamItem>,
    ): Pair<Int, Int> {
        var started = 0
        var skipped = 0
        for (stream in streams) {
            val videoId = stream.url?.toID().orEmpty()
            if (videoId.isBlank()) continue
            insertCrossRef(
                DownloadPlaylistVideosCrossRef(videoId = videoId, playlistId = playlistId),
            )
            when (enqueueVideo(videoId)) {
                DesktopEnqueueResult.Started -> started++
                DesktopEnqueueResult.AlreadyDownloaded -> skipped++
                is DesktopEnqueueResult.Failed -> Unit
            }
        }
        return started to skipped
    }

    private fun downloadThumbnail(url: String, target: Path) {
        val request = Request.Builder().url(url).get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return
            Files.copy(response.body.byteStream(), target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun progressNotice(name: String, started: Int, skipped: Int): String = buildString {
        append("Playlist “$name”: started $started")
        if (skipped > 0) append(", skipped $skipped already downloaded")
    }
}

/** Binds playlist enqueue to [DesktopBootstrap] + [DesktopDownloadStarter]. */
fun DesktopPlaylistDownloadEnqueue(
    bootstrap: DesktopBootstrap,
    starter: DesktopDownloadStarter,
    scope: CoroutineScope,
    onNotice: (String) -> Unit,
): DesktopPlaylistDownloadEnqueue =
    DesktopPlaylistDownloadEnqueue(
        scope = scope,
        downloadRoot = { bootstrap.downloadRoot },
        enqueueVideo = starter::enqueueVideoNow,
        onNotice = onNotice,
    )
