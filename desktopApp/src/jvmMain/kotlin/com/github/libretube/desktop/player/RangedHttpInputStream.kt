package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.player.HttpFailure
import com.github.libretube.player.StreamRecovery
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Absolute URL + User-Agent for a playable media stream. */
data class StreamEndpoint(
    val url: String,
    val userAgent: String,
    /** The file behind [url], or null if it can't be found again under another link. */
    val file: PipedStream? = null,
)

/**
 * Supplies a fresh [StreamEndpoint] after HTTP 403/410 so the next range can reopen at the same
 * byte position. Return null to fail closed.
 */
fun interface StreamUrlRecovery {
    fun recover(failure: HttpFailure, position: Long): StreamEndpoint?

    /** What [recover] returned could be read. */
    fun onReadAgain() = Unit
}

/**
 * Random-access reads over HTTP in bounded byte ranges, for FFmpeg's custom I/O.
 *
 * YouTube throttles one long open-ended request (FFmpeg's own HTTP client), while bounded ranges
 * download at full speed. JavaCV seeks with `reset()` + `skip()`, so both only move a cursor; the
 * next [read] opens a range at the cursor. Each range downloads in the background
 * ([RangeDownload]), so no connection is held open at playback speed.
 *
 * On 403/410, [recovery] can refresh the URL and retry once at the same position. Any other failed
 * read reopens the range at the same byte, up to [MAX_READ_RETRIES] times in a row; past that the
 * error is kept in [failure], so the player can tell a lost connection from the end of the media.
 */
@Suppress("TooManyFunctions") // InputStream overrides plus ranged open/reuse/recover stay together.
class RangedHttpInputStream(
    initialEndpoint: StreamEndpoint,
    private val client: OkHttpClient = defaultClient,
    private val recovery: StreamUrlRecovery? = null,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
) : InputStream(), ManagedMediaStream {
    constructor(
        url: String,
        userAgent: String,
        client: OkHttpClient = defaultClient,
        recovery: StreamUrlRecovery? = null,
        chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    ) : this(StreamEndpoint(url, userAgent), client, recovery, chunkBytes)

    @Volatile private var endpoint = initialEndpoint

    /** Set by [close], possibly from another thread while a read is blocked. */
    @Volatile private var closed = false

    val length: Long = probeLength()
    private var position = 0L

    /** The range being downloaded; [close] cancels it from another thread. */
    @Volatile private var range: RangeDownload? = null

    @Volatile private var nextRange: RangeDownload? = null
    @Volatile private var prefetchCall: Call? = null
    private val prefetchInFlight = AtomicBoolean(false)

    private val fetched = AtomicLong()

    /** Bytes downloaded so far, including those not read yet. */
    val bytesFetched: Long
        get() = fetched.get()

    @Volatile
    var requests = 0
        private set

    /**
     * Why the last read failed for good (retries exhausted, not [close]), or null. A later
     * successful read clears it.
     */
    @Volatile
    override var failure: IOException? = null
        private set

    /** Current stream URL after any recovery refreshes. */
    val url: String
        get() = endpoint.url

    private fun probeLength(allowRecovery: Boolean = true): Long {
        val urlLength =
            Regex("""[?&]clen=(\d+)""").find(endpoint.url)?.groupValues?.get(1)?.toLong()
        if (urlLength != null) return urlLength
        val req =
            Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=0-0")
                .header("User-Agent", endpoint.userAgent)
                .build()
        return client.newCall(req).execute().use { r ->
            val total =
                r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                    ?: if (r.code == HTTP_OK) {
                        r.header("Content-Length")?.toLongOrNull()
                    } else {
                        null
                    }
            val code = r.code
            val refreshed =
                if (total == null && allowRecovery && code in StreamRecovery.ExpiredLinkCodes) {
                    recovery?.recover(HttpFailure(code), 0L)
                } else {
                    null
                }
            when {
                total != null -> {
                    if (!allowRecovery) recovery?.onReadAgain()
                    total
                }
                refreshed != null -> {
                    endpoint = refreshed
                    probeLength(allowRecovery = false)
                }
                else -> throw IOException("no length for ${endpoint.url} (HTTP $code)")
            }
        }
    }

    private fun openAtPosition(allowRecovery: Boolean): RangeDownload {
        cancelRange()
        val end = minOf(position + chunkBytes, length)
        val req =
            Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=$position-${end - 1}")
                .header("User-Agent", endpoint.userAgent)
                .build()
        val call = client.newCall(req)
        val r = call.execute()
        requests++
        if (r.code == HTTP_PARTIAL || (r.code == HTTP_OK && position == 0L)) {
            val download = RangeDownload(position, end, call, r) { fetched.addAndGet(it.toLong()) }
            range = download
            download.start()
            if (!allowRecovery) recovery?.onReadAgain()
            return download
        }
        val code = r.code
        r.close()
        val refreshed =
            if (allowRecovery && code in StreamRecovery.ExpiredLinkCodes) {
                recovery?.recover(HttpFailure(code), position)
            } else {
                null
            }
        if (refreshed == null) {
            val message = "HTTP $code for range $position-${end - 1}"
            throw if (code == HTTP_FORBIDDEN || code == HTTP_GONE) {
                ForbiddenRangeException(message)
            } else {
                IOException(message)
            }
        }
        endpoint = refreshed
        return openAtPosition(allowRecovery = false)
    }

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n == 1) one[0].toInt() and BYTE_MASK else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (position >= length) return -1
        var failures = 0
        while (true) {
            try {
                val n = readRange(b, off, len)
                failure = null
                return n
            } catch (e: ForbiddenRangeException) {
                giveUp(e)
            } catch (e: IOException) {
                failures++
                if (closed || failures > MAX_READ_RETRIES) giveUp(e)
                cancelRange()
                System.err.println("media range read failed at $position, retry $failures: $e")
                Thread.sleep(RETRY_BACKOFF_MS * failures)
            }
        }
    }

    private fun giveUp(e: IOException): Nothing {
        cancelRange()
        if (!closed) failure = e
        throw e
    }

    /** Reads from the range at the cursor, opening one if the cursor is outside it. */
    private fun readRange(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("stream closed")
        val open =
            range?.takeIf { it.covers(position) }
                ?: promotePrefetchedRange()
                ?: openAtPosition(allowRecovery = true)
        if (closed) throw IOException("stream closed")
        val want = minOf(len.toLong(), open.endExclusive - position).toInt()
        val n = open.read(position, b, off, want)
        position += n
        maybePrefetchNext(open)
        return n
    }

    private fun promotePrefetchedRange(): RangeDownload? {
        val prefetched = nextRange?.takeIf { it.covers(position) } ?: return null
        range?.cancel()
        range = prefetched
        nextRange = null
        return prefetched
    }

    private fun maybePrefetchNext(open: RangeDownload) {
        val nextStart = open.endExclusive
        val consumed = position - open.start
        val span = open.endExclusive - open.start
        val shouldPrefetch =
            !closed &&
                nextStart < length &&
                consumed >= span / 2 &&
                nextRange?.start != nextStart &&
                prefetchInFlight.compareAndSet(false, true)
        if (!shouldPrefetch) return

        val nextEnd = minOf(nextStart + chunkBytes, length)
        val req =
            Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=$nextStart-${nextEnd - 1}")
                .header("User-Agent", endpoint.userAgent)
                .build()
        val call = client.newCall(req)
        prefetchCall = call
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    prefetchCall = null
                    prefetchInFlight.set(false)
                }

                override fun onResponse(call: Call, response: Response) {
                    val keep =
                        !closed && response.code == HTTP_PARTIAL && range?.endExclusive == nextStart
                    if (keep) {
                        val download =
                            RangeDownload(nextStart, nextEnd, call, response) {
                                fetched.addAndGet(it.toLong())
                            }
                        nextRange = download
                        download.start()
                        requests++
                    } else {
                        response.close()
                    }
                    prefetchCall = null
                    prefetchInFlight.set(false)
                }
            },
        )
    }

    /** Only moves the cursor; the next [read] decides whether a new range is needed. */
    override fun skip(n: Long): Long {
        // JavaCV measures the size with skip(Long.MAX_VALUE); don't overflow.
        val target = if (n >= length - position) length else (position + n).coerceAtLeast(0)
        val moved = target - position
        position = target
        return moved
    }

    override fun available(): Int = (length - position).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    override fun markSupported() = true

    override fun mark(readlimit: Int) = Unit

    /** Back to the start; JavaCV seeks as reset() + skip(offset). */
    override fun reset() {
        position = 0
    }

    private fun cancelRange() {
        range?.cancel()
        range = null
        nextRange?.cancel()
        nextRange = null
        prefetchCall?.cancel()
        prefetchCall = null
        prefetchInFlight.set(false)
    }

    override fun close() {
        closed = true
        cancelRange()
    }

    /** 403/410 that [recovery] could not fix; retrying the same URL is pointless. */
    private class ForbiddenRangeException(message: String) : IOException(message)

    companion object {
        const val DEFAULT_CHUNK_BYTES = 2L * 1024 * 1024

        /** A forward skip this far past the downloaded bytes waits rather than reopening. */
        const val MAX_FORWARD_SKIP = 256L * 1024
        private const val MAX_READ_RETRIES = 3
        private const val RETRY_BACKOFF_MS = 250L
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_GONE = 410
        private const val BYTE_MASK = 0xff
        private const val READ_TIMEOUT_SECONDS = 30L

        val defaultClient: OkHttpClient =
            NewPipeExtractorInstance.httpClient
                .newBuilder()
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
    }
}
