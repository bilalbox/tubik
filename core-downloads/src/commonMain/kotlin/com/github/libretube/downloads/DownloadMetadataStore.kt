package com.github.libretube.downloads

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.SegmentData
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toDownloadSegment
import com.github.libretube.db.dao.DownloadDao
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadChapter
import com.github.libretube.extensions.toLocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Hooks for background metadata fetches (thumbnail + SponsorBlock) in [DownloadMetadataStore]. */
data class DownloadMetadataCallbacks(
    val downloadThumbnail: suspend (url: String, targetPath: String) -> Unit,
    val fetchSegments: suspend (videoId: String, categories: List<String>) -> SegmentData =
        { id, categories ->
            MediaServiceRepository.instance.getSegments(id, categories)
        },
    val onSponsorBlockError: (Throwable) -> Unit = {},
    val onThumbnailError: (Throwable) -> Unit = {},
)

/**
 * Shared download metadata persistence used by Android `DownloadService` and Desktop
 * `DesktopDownloadStarter`: inserts [Download] and [DownloadChapter] rows immediately, then fetches
 * SponsorBlock segments and the thumbnail asynchronously.
 */
object DownloadMetadataStore {
    @Suppress(
        "LongParameterList",
    ) // Dao/video/streams/path/scope/categories/callbacks stay discrete.
    suspend fun persistVideoMetadata(
        dao: DownloadDao,
        videoId: String,
        streams: Streams,
        thumbnailPath: String,
        backgroundScope: CoroutineScope,
        sponsorBlockCategories: List<String>,
        callbacks: DownloadMetadataCallbacks,
        io: CoroutineDispatcher = Dispatchers.IO,
    ) {
        dao.insertDownload(
            Download(
                videoId,
                streams.title,
                streams.description,
                streams.uploader,
                streams.duration,
                streams.uploadTimestamp?.toLocalDate(),
                thumbnailPath,
                streams.uploaderUrl,
                streams.views,
                streams.likes,
                streams.dislikes,
            ),
        )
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
        backgroundScope.launch(io) {
            fetchExtraMetadata(
                dao = dao,
                videoId = videoId,
                thumbnailUrl = streams.thumbnailUrl,
                thumbnailPath = thumbnailPath,
                sponsorBlockCategories = sponsorBlockCategories,
                callbacks = callbacks,
            )
        }
    }

    private suspend fun fetchExtraMetadata(
        dao: DownloadDao,
        videoId: String,
        thumbnailUrl: String,
        thumbnailPath: String,
        sponsorBlockCategories: List<String>,
        callbacks: DownloadMetadataCallbacks,
    ) {
        coroutineScope {
            launch {
                runCatching { callbacks.fetchSegments(videoId, sponsorBlockCategories) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        callbacks.onSponsorBlockError(it)
                    }
                    .onSuccess { segmentData ->
                        dao.insertSponsorBlockSegments(
                            segmentData.segments.map { it.toDownloadSegment(videoId) },
                        )
                    }
            }
            launch {
                if (thumbnailUrl.isBlank()) return@launch
                runCatching { callbacks.downloadThumbnail(thumbnailUrl, thumbnailPath) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        callbacks.onThumbnailError(it)
                    }
            }
        }
    }
}
