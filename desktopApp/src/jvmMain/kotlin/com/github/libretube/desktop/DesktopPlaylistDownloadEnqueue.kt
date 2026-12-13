package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.downloads.DownloadLayout
import com.github.libretube.downloads.PlaylistDownloadCoordinator
import com.github.libretube.downloads.PlaylistDownloadHooks
import com.github.libretube.downloads.PlaylistVideoEnqueueStatus
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.app.PlaylistRef
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * In-process playlist download enqueue (no FGS). Delegates pagination, persistence, and retry to
 * [PlaylistDownloadCoordinator], then enqueues each missing video via [DesktopDownloadStarter].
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
    private val coordinator =
        PlaylistDownloadCoordinator(
            PlaylistDownloadHooks(
                fetchPlaylist = fetchPlaylist,
                fetchNextPage = fetchNextPage,
                insertPlaylist = insertPlaylist,
                insertCrossRef = insertCrossRef,
                prepareThumbnailPath = { playlistId ->
                    val root = downloadRoot()
                    Files.createDirectories(root)
                    root
                        .resolve(DownloadLayout.PLAYLIST_THUMBNAIL_DIR)
                        .resolve(playlistId)
                        .also { Files.createDirectories(it.parent) }
                        .toString()
                },
                downloadThumbnail = { url, targetPath -> downloadThumbnail(url, Path(targetPath)) },
                enqueueVideo = { videoId ->
                    when (enqueueVideo(videoId)) {
                        DesktopEnqueueResult.Started -> PlaylistVideoEnqueueStatus.STARTED
                        DesktopEnqueueResult.AlreadyDownloaded ->
                            PlaylistVideoEnqueueStatus.ALREADY_DOWNLOADED
                        is DesktopEnqueueResult.Failed -> PlaylistVideoEnqueueStatus.FAILED
                    }
                },
                onPageFailure = { onNotice("Could not load the rest of the playlist") },
            ),
        )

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
        val summary = coordinator.enqueue(playlist.id, playlist.type)
        onNotice(progressNotice(playlist.name, summary.started, summary.skipped))
        return summary.started to summary.skipped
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
