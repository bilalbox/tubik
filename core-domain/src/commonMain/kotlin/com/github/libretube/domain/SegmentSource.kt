package com.github.libretube.domain

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Segment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the segments of a video come from. A video without them plays just as well. */
class SegmentSource(
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val saved: suspend (videoId: String) -> List<Segment> = { videoId ->
        val download = DomainRuntime.database().downloadDao().findById(videoId)
        download?.downloadSponsorBlockSegments.orEmpty().map { it.toSegment() }
    },
    private val fetch: suspend (videoId: String) -> List<Segment> = { videoId ->
        MediaServiceRepository.instance.getSegments(videoId)
    },
) {
    /** A download uses those saved with it. The server is only asked if there are none. */
    suspend fun load(videoId: String, isDownload: Boolean): List<Segment> =
        withContext(io) {
            val known = if (isDownload) orNone { saved(videoId) } else emptyList()
            known.ifEmpty { orNone { fetch(videoId) } }
        }

    private suspend fun orNone(load: suspend () -> List<Segment>): List<Segment> =
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
}
