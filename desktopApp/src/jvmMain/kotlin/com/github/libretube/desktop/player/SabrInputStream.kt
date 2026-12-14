package com.github.libretube.desktop.player

import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.player.parser.CompositeBuffer
import com.github.libretube.player.parser.PlaybackRequest
import com.github.libretube.player.parser.SabrClient
import java.io.IOException
import java.io.InputStream

/**
 * Sequential [InputStream] over a single track in a [SabrClient] session for FFmpeg's custom I/O.
 *
 * Fetches the initialization segment on the first read, then advances segment-by-segment until
 * [SabrClient.getEndSegmentNumber] is reached or the server stops returning segments.
 */
internal class SabrInputStream(
    private val sabrClient: SabrClient,
    private val representation: SabrRepresentation,
    private val playbackSpeed: () -> Float = { 1.0f },
) : InputStream(), ManagedMediaStream {
    @Volatile private var closed = false
    private var initFetched = false
    private var nextSegmentNumber = 1L
    private var currentPositionMs = 0L
    private var currentBuffer: CompositeBuffer? = null
    private val bufferedSegments = ArrayDeque<Long>()

    @Volatile
    override var failure: IOException? = null
        private set

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n == 1) one[0].toInt() and BYTE_MASK else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("SABR stream closed")
        val buf = if (len == 0) null else ensureBuffer()
        return when {
            len == 0 -> 0
            buf == null -> -1
            else -> {
                val toRead = minOf(len, buf.remaining())
                buf.read(b, off, toRead)
                toRead
            }
        }
    }

    private fun ensureBuffer(): CompositeBuffer? {
        while (currentBuffer?.hasRemaining() != true) {
            if (closed) throw IOException("SABR stream closed")
            val next = fetchNextSegmentBuffer() ?: return null
            currentBuffer = next
        }
        return currentBuffer
    }

    private fun fetchNextSegmentBuffer(): CompositeBuffer? {
        val formatId = representation.formatId()
        return try {
            sabrClient.selectFormat(representation)
            val request =
                if (!initFetched) {
                    initFetched = true
                    PlaybackRequest.initRequest(formatId, currentPositionMs, playbackSpeed())
                } else {
                    val endSeg = sabrClient.getEndSegmentNumber(formatId)
                    if (endSeg != null && nextSegmentNumber > endSeg) {
                        null
                    } else {
                        val segNum = nextSegmentNumber++
                        PlaybackRequest(
                            format = formatId,
                            playerPosition = currentPositionMs,
                            playbackSpeed = playbackSpeed(),
                            segment = segNum,
                            segmentStartTimeMs = currentPositionMs,
                            bufferedSegments = bufferedSegments.toList(),
                        )
                    }
                }
            request
                ?.let { sabrClient.getNextSegment(it) }
                ?.let { segment ->
                    if (request.segment > 0L) {
                        bufferedSegments.addLast(request.segment)
                        while (bufferedSegments.size > MAX_BUFFERED_HISTORY) {
                            bufferedSegments.removeFirst()
                        }
                    }
                    currentPositionMs += segment.duration
                    CompositeBuffer.fromSlices(segment.data)
                }
        } catch (e: IOException) {
            if (!closed) failure = e
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            val wrapped = IOException(e.message ?: "SABR read failed", e)
            if (!closed) failure = wrapped
            throw wrapped
        }
    }

    override fun close() {
        closed = true
        currentBuffer = null
    }

    private companion object {
        const val BYTE_MASK = 0xff
        const val MAX_BUFFERED_HISTORY = 8
    }
}
