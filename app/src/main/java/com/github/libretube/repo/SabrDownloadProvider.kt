package com.github.libretube.repo

import android.annotation.SuppressLint
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.extensions.nioPath
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.Representation
import com.github.libretube.player.manifest.SabrManifest
import com.github.libretube.player.parser.PlaybackRequest
import com.github.libretube.player.parser.SabrClient
import com.github.libretube.player.parser.Segment
import kotlin.io.path.fileSize
import okio.BufferedSink

data class SabrDownloaderHandle(
    val sabrClient: SabrClient,
    @SuppressLint("UnsafeOptInUsageError") val streamRepresentation: Representation,
    var initSegment: Segment? = null,
    var nextSegmentNumber: Long = 0L,
)

@OptIn(UnstableApi::class)
class SabrDownloadProvider
internal constructor(
    sabrClient: SabrClient,
    streamRepresentation: Representation,
    private val hasPartialBytes: (DownloadItem) -> Boolean = { item ->
        runCatching { item.nioPath.fileSize() > 0L }.getOrDefault(false)
    },
    private val persistProgress: suspend (DownloadItem) -> Unit = { item ->
        DatabaseHolder.Database.downloadDao().updateDownloadItem(item)
    },
) : DownloadProvider {
    private val downloadHandle: SabrDownloaderHandle =
        SabrDownloaderHandle(sabrClient, streamRepresentation)

    constructor(
        downloadItem: DownloadItem,
        streams: Streams,
        stream: PipedStream,
        transportContext: StreamTransportContext =
            StreamTransportContext(videoId = downloadItem.videoId),
    ) : this(
        sabrClient =
            SabrClient(SabrManifest(downloadItem.videoId, streams).streamManifest, transportContext)
                .also { it.selectFormat(Representation(stream).toSabrRepresentation()) },
        streamRepresentation = Representation(stream),
    )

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

        downloadHandle.nextSegmentNumber = segment.sequenceNumber + 1
        currentPositionMillis += segment.duration

        // persist current download position and next segment number in the database
        // so pause/resume continues at the exact next segment without rewriting init bytes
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
            val downloadedBytesLength = segment.length()
            DownloadProgressResult.Progressed(downloadedBytesLength.toLong())
        } else {
            DownloadProgressResult.DownloadComplete
        }
    }
}
