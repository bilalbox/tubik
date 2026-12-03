package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toDownloadSegment
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadChapter
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.SponsorBlock
import com.github.libretube.downloads.DownloadLayout
import com.github.libretube.downloads.DownloadQualityDefaults
import com.github.libretube.downloads.toDownloadItems
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toLocalDate
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/** Outcome of attempting to enqueue one video for download. */
sealed interface DesktopEnqueueResult {
    data object AlreadyDownloaded : DesktopEnqueueResult

    data object Started : DesktopEnqueueResult

    data class Failed(val message: String) : DesktopEnqueueResult
}

/**
 * Enqueues a video download with Android's default quality prefs (no Material dialog). Persists
 * [Download] / chapter rows then calls [DesktopDownloadHost.engine] `startItem` for each stream.
 */
@Suppress("LongParameterList") // Host/settings/scope/root/io/notice/http are independent ports.
class DesktopDownloadStarter(
    private val host: DesktopDownloadHost,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val downloadRoot: () -> Path,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onNotice: (String) -> Unit = {},
    private val http: OkHttpClient = OkHttpClient(),
) {
    fun enqueueVideo(videoId: String) {
        scope.launch(io) {
            when (val result = enqueueVideoNow(videoId)) {
                DesktopEnqueueResult.AlreadyDownloaded -> onNotice("Already downloaded")
                DesktopEnqueueResult.Started -> onNotice("Download started")
                is DesktopEnqueueResult.Failed -> onNotice(result.message)
            }
        }
    }

    /**
     * Suspend enqueue used by playlist download. Skips videos that already have a [Download] row.
     * Quiet on [DesktopEnqueueResult.AlreadyDownloaded] so playlist progress can count skips.
     */
    suspend fun enqueueVideoNow(videoId: String): DesktopEnqueueResult {
        val id = videoId.toID()
        return if (id.isBlank()) DesktopEnqueueResult.Failed("Missing video id")
        else enqueuePrepared(id)
    }

    private suspend fun enqueuePrepared(id: String): DesktopEnqueueResult {
        val dao = DomainRuntime.database().downloadDao()
        return if (dao.exists(id) || dao.getDownloadById(id) != null) {
            DesktopEnqueueResult.AlreadyDownloaded
        } else {
            startFresh(id)
        }
    }

    private suspend fun startFresh(id: String): DesktopEnqueueResult {
        val loaded = runCatching { MediaServiceRepository.instance.getStreams(id) }
        val streams = loaded.getOrNull()
        return if (streams == null) {
            DesktopEnqueueResult.Failed(
                loaded.exceptionOrNull()?.localizedMessage ?: "Could not load streams",
            )
        } else {
            startWithStreams(id, streams)
        }
    }

    private suspend fun startWithStreams(id: String, streams: Streams): DesktopEnqueueResult {
        val request =
            DownloadQualityDefaults.requestFor(
                videoId = id,
                streams = streams,
                videoQualityPref =
                    settings.getString(
                        PreferenceKeys.DEFAULT_VIDEO_DOWNLOAD_QUALITY,
                        DownloadQualityDefaults.DEFAULT_VIDEO_QUALITY,
                    ),
                audioQualityPref =
                    settings.getString(
                        PreferenceKeys.DEFAULT_AUDIO_DOWNLOAD_QUALITY,
                        DownloadQualityDefaults.DEFAULT_AUDIO_QUALITY,
                    ),
            )
        val items = streams.toDownloadItems(request)
        return if (items.isEmpty()) {
            DesktopEnqueueResult.Failed("Nothing to download for the current quality defaults")
        } else {
            storeMetadata(id, streams)
            items.forEach(host.engine::startItem)
            DesktopEnqueueResult.Started
        }
    }

    private suspend fun storeMetadata(videoId: String, streams: Streams) {
        val root = downloadRoot()
        Files.createDirectories(root)
        val thumbnailPath =
            root.resolve(DownloadLayout.THUMBNAIL_DIR).resolve(videoId).also {
                Files.createDirectories(it.parent)
            }
        val download =
            Download(
                videoId,
                streams.title,
                streams.description,
                streams.uploader,
                streams.duration,
                streams.uploadTimestamp?.toLocalDate(),
                thumbnailPath.toString(),
                streams.uploaderUrl,
                streams.views,
                streams.likes,
                streams.dislikes,
            )
        val dao = DomainRuntime.database().downloadDao()
        dao.insertDownload(download)
        for (chapter in streams.chapters) {
            dao.insertDownloadChapter(
                DownloadChapter(
                    videoId = videoId,
                    name = chapter.title,
                    start = chapter.start,
                    thumbnailUrl = chapter.image,
                ),
            )
        }
        scope.launch(io) {
            runCatching { downloadThumbnail(streams.thumbnailUrl, thumbnailPath) }
            runCatching {
                val segments =
                    MediaServiceRepository.instance.getSegments(videoId, SponsorBlock.CATEGORIES)
                dao.insertSponsorBlockSegments(
                    segments.segments.map { it.toDownloadSegment(videoId) },
                )
            }
        }
    }

    private fun downloadThumbnail(url: String, target: Path) {
        if (url.isBlank()) return
        val request = Request.Builder().url(url).get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return
            Files.copy(response.body.byteStream(), target, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/** Binds a [DesktopDownloadStarter] to [DesktopBootstrap]'s host and download root. */
fun DesktopDownloadStarter(
    bootstrap: DesktopBootstrap,
    scope: CoroutineScope,
    onNotice: (String) -> Unit,
): DesktopDownloadStarter =
    DesktopDownloadStarter(
        host = bootstrap.downloadHost,
        settings = bootstrap.settings,
        scope = scope,
        downloadRoot = { bootstrap.downloadRoot },
        onNotice = onNotice,
    )
