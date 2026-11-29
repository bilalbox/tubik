package com.github.libretube.player.parser

import java.io.IOException
import misc.Common.FormatId
import video_streaming.BufferedRangeOuterClass.BufferedRange
import video_streaming.MediaHeaderOuterClass.MediaHeader

class PlaybackRequest(
    /* Format for which new media data is being requested */
    val format: FormatId,
    /* Position of the player in milliseconds */
    val playerPosition: Long,
    /* Multiplier applied to the speed at which content is played. */
    val playbackSpeed: Float,
    /* Sequence number of which segment is loaded */
    val segment: Long,
    /* List of segments which are buffered for the format */
    val segmentStartTimeMs: Long,
    /* List of segments which are buffered for the format */
    val bufferedSegments: List<Long>,
) {
    companion object {
        fun initRequest(
            format: FormatId,
            playerPosition: Long,
            playbackSpeed: Float,
        ): PlaybackRequest =
            PlaybackRequest(
                format,
                playerPosition,
                playbackSpeed,
                0,
                0,
                emptyList(),
            )
    }
}

/**
 * A segment of a media stream.
 *
 * Contains metadata, such as the position in the stream, its own duration, as well the raw media
 * data.
 */
data class Segment(
    /** Header of the media segment containing metadata. */
    val header: MediaHeader,
    /** Sequence number indicating the position of the segment in the media stream. */
    val sequenceNumber: Long,
    /** Raw media data for the segment. */
    val data: MutableList<ByteSlice>,
    /** Duration of the segment in milliseconds. */
    val duration: Long,
) {
    /** Length of the media data. */
    fun length(): Int = data.sumOf { it.length }
}

/** An initialized format within a video stream. */
internal data class InitializedFormat(
    /** Identifier of the format. */
    val id: FormatId,
    /** Segments that have been downloaded for this format. */
    val downloadedSegments: MutableMap<Long, Segment> = mutableMapOf(),
    /** Segments that have been downloaded for this format. */
    val bufferedSegments: MutableMap<Long, Segment> = mutableMapOf(),
    /** Sequence number of the last segment in the format. */
    val endSegmentNumber: Long,
    /**
     * Initial segment containing metadata about the stream, such as the position of the other
     * segments.
     */
    var initSegment: Segment? = null,
    /** Duration of the format in milliseconds. */
    val duration: Long,
) {
    /** Returns a list of all downloaded segments for the format. */
    fun getSegment(sequenceNumber: Long): Segment? {
        val segment =
            downloadedSegments.remove(sequenceNumber)
                ?: initSegment?.takeIf { it.sequenceNumber == sequenceNumber }
                ?: return null
        // mark retrieved segment as buffered
        bufferedSegments[sequenceNumber] = segment.copy(data = mutableListOf())
        return segment
    }

    /** Returns a list of all downloaded segments for the format. */
    fun buildBufferedRanges(): List<BufferedRange> =
        bufferedSegments.entries
            .union(downloadedSegments.entries)
            .sortedBy { it.key }
            .fold(mutableListOf<MutableList<Pair<Long, Segment>>>()) { acc, (id, segment) ->
                val previousId = acc.lastOrNull()?.lastOrNull()?.first
                if (previousId?.plus(1) != id) {
                    // we found a discontinuity, create a new partition
                    acc.add(mutableListOf())
                }
                acc.lastOrNull()?.add(Pair(id, segment))
                acc
            }
            .map { partition ->
                val duration = partition.sumOf { it.second.duration }
                val (firstId, firstSegment) = partition.first()
                BufferedRange.newBuilder()
                    .setFormatId(id)
                    .setStartTimeMs(firstSegment.header.startMs)
                    .setDurationMs(duration)
                    .setStartSegmentIndex(firstId.toInt())
                    .setEndSegmentIndex(partition.last().first.toInt())
                    .build()
            }

    /** Whether the format has non-retrieved data. */
    fun hasSegment(segmentNumber: Long): Boolean =
        downloadedSegments.containsKey(segmentNumber) ||
            initSegment?.sequenceNumber == segmentNumber
}

class SabrStreamException(
    message: String,
    val httpStatusCode: Int? = null,
    val isReloadRequired: Boolean = false,
    cause: Throwable? = null,
) : IOException(message, cause)
