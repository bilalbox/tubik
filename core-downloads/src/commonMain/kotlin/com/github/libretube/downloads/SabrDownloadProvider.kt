package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.player.manifest.SabrStreamManifest
import com.github.libretube.player.parser.PlaybackRequest
import com.github.libretube.player.parser.SabrClient
import com.github.libretube.player.parser.Segment
import kotlin.io.path.fileSize
import okio.BufferedSink

data class SabrDownloaderHandle(
    val sabrClient: SabrClient,
    val streamRepresentation: SabrRepresentation,
    var initSegment: Segment? = null,
    var nextSegmentNumber: Long = 0L,
)

/** SABR/UMP download provider with resume via [DownloadItem.sabrNextSegmentNumber]. */
class SabrDownloadProvider(
    sabrClient: SabrClient,
    streamRepresentation: SabrRepresentation,
    private val hasPartialBytes: (DownloadItem) -> Boolean = { item ->
        runCatching { item.nioPath.fileSize() > 0L }.getOrDefault(false)
    },
    private val persistProgress: suspend (DownloadItem) -> Unit = {},
) : DownloadProvider {
    private val downloadHandle: SabrDownloaderHandle =
        SabrDownloaderHandle(sabrClient, streamRepresentation)

    constructor(
        downloadItem: DownloadItem,
        streams: Streams,
        stream: PipedStream,
        transportContext: StreamTransportContext =
            StreamTransportContext(videoId = downloadItem.videoId),
        persistProgress: suspend (DownloadItem) -> Unit = {},
    ) : this(
        sabrClient =
            SabrClient(SabrStreamManifest(downloadItem.videoId, streams), transportContext).also {
                it.selectFormat(SabrRepresentation(stream))
            },
        streamRepresentation = SabrRepresentation(stream),
        persistProgress = persistProgress,
    )

    @Suppress("ReturnCount") // Init/segment failure paths match the prior Android provider.
    override suspend fun downloadNextChunk(
        item: DownloadItem,
        sink: BufferedSink,
    ): DownloadProgressResult {
        var currentPositionMillis = item.currentDownloadPositionMillis ?: 0L

        if (downloadHandle.initSegment == null) {
            val initRequest =
                PlaybackRequest.initRequest(
                    format = downloadHandle.streamRepresentation.formatId(),
                    playerPosition = currentPositionMillis,
                    playbackSpeed = 1f,
                )
            val initSegment =
                downloadHandle.sabrClient.getNextSegment(initRequest)
                    ?: return DownloadProgressResult.Failed
            downloadHandle.initSegment = initSegment

            val resumeNextSegment =
                item.sabrNextSegmentNumber?.takeIf {
                    hasPartialBytes(item) && it > initSegment.sequenceNumber
                }
            if (resumeNextSegment != null) {
                downloadHandle.nextSegmentNumber = resumeNextSegment
            } else {
                for (chunk in initSegment.data) {
                    sink.write(chunk.array, chunk.offset, chunk.length)
                }
                downloadHandle.nextSegmentNumber = initSegment.sequenceNumber + 1
            }
        }

        val request =
            PlaybackRequest(
                format = downloadHandle.streamRepresentation.formatId(),
                playerPosition = currentPositionMillis,
                segment = downloadHandle.nextSegmentNumber,
                segmentStartTimeMs = currentPositionMillis,
                playbackSpeed = 1f,
                bufferedSegments = emptyList(),
            )
        val segment =
            downloadHandle.sabrClient.getNextSegment(request)
                ?: return DownloadProgressResult.Failed

        for (chunk in segment.data) {
            sink.write(chunk.array, chunk.offset, chunk.length)
        }
        sink.emit()

        downloadHandle.nextSegmentNumber = segment.sequenceNumber + 1
        currentPositionMillis += segment.duration

        item.currentDownloadPositionMillis = currentPositionMillis
        item.sabrNextSegmentNumber = downloadHandle.nextSegmentNumber
        persistProgress(item)

        val endSegmentNumber =
            downloadHandle.sabrClient.getEndSegmentNumber(
                downloadHandle.streamRepresentation.formatId(),
            )
        return if (
            endSegmentNumber != null && downloadHandle.nextSegmentNumber <= endSegmentNumber
        ) {
            DownloadProgressResult.Progressed(segment.length().toLong())
        } else {
            DownloadProgressResult.DownloadComplete
        }
    }
}
