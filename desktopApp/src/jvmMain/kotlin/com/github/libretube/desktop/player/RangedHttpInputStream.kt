package com.github.libretube.desktop.player

import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.player.HttpFailure
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Absolute URL + User-Agent for a playable media stream. */
data class StreamEndpoint(val url: String, val userAgent: String)

/**
 * Supplies a fresh [StreamEndpoint] after HTTP 403/410 so the next range can reopen at the same
 * byte position. Return null to fail closed.
 */
fun interface StreamUrlRecovery {
    fun recover(failure: HttpFailure, position: Long): StreamEndpoint?
}

/**
 * Random-access reads over HTTP in bounded byte ranges, for FFmpeg's custom I/O.
 *
 * YouTube throttles one long open-ended request (FFmpeg's own HTTP client), while bounded ranges
 * download at full speed. JavaCV seeks with `reset()` + `skip()`, so both only move a cursor; the
 * next [read] opens a range at the cursor. On 403/410, [recovery] can refresh the URL and retry
 * once at the same position. A range is drained at playback speed, so servers may drop it partway;
 * a failed read reopens the range at the same byte, up to [MAX_READ_RETRIES] times in a row.
 */
@Suppress("TooManyFunctions") // InputStream overrides plus ranged open/reuse/recover stay together.
class RangedHttpInputStream(
    initialEndpoint: StreamEndpoint,
    private val client: OkHttpClient = defaultClient,
    private val recovery: StreamUrlRecovery? = null,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
) : InputStream() {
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
    private var response: Response? = null
    private var body: InputStream? = null
    private var bodyEnd = 0L // exclusive end of the open range
    private var bodyPos = 0L // where the open range's next byte is

    @Volatile
    var bytesFetched = 0L
        private set

    @Volatile
    var requests = 0
        private set

    /** Current stream URL after any recovery refreshes. */
    val url: String
        get() = endpoint.url

    private fun probeLength(): Long {
        Regex("""[?&]clen=(\d+)""").find(endpoint.url)?.let {
            return it.groupValues[1].toLong()
        }
        val req =
            Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=0-0")
                .header("User-Agent", endpoint.userAgent)
                .build()
        client.newCall(req).execute().use { r ->
            val total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
            return total ?: throw IOException("no length for ${endpoint.url} (HTTP ${r.code})")
        }
    }

    private fun openAtPosition(allowRecovery: Boolean) {
        closeBody()
        val end = minOf(position + chunkBytes, length) - 1
        val req =
            Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=$position-$end")
                .header("User-Agent", endpoint.userAgent)
                .build()
        val r = client.newCall(req).execute()
        requests++
        if (r.code == HTTP_PARTIAL) {
            response = r
            body = r.body.byteStream()
            bodyPos = position
            bodyEnd = end + 1
            return
        }
        val code = r.code
        r.close()
        if (allowRecovery && (code == HTTP_FORBIDDEN || code == HTTP_GONE)) {
            val refreshed = recovery?.recover(HttpFailure(code), position)
            if (refreshed != null) {
                endpoint = refreshed
                openAtPosition(allowRecovery = false)
                return
            }
        }
        throw IOException("HTTP $code for range $position-$end")
    }

    /** Reuses the open range when the cursor is at, or a little ahead of, where it stands. */
    private fun ensureBody() {
        val open = body
        if (open != null && canReuseOpenBody()) {
            if (position > bodyPos) {
                open.skipNBytes(position - bodyPos)
                bodyPos = position
            }
            return
        }
        openAtPosition(allowRecovery = true)
    }

    private fun canReuseOpenBody(): Boolean =
        position >= bodyPos && position < bodyEnd && position - bodyPos <= MAX_FORWARD_SKIP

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
                return readOpenRange(b, off, len)
            } catch (e: IOException) {
                closeBody()
                failures++
                if (closed || failures > MAX_READ_RETRIES) throw e
                System.err.println("media range read failed at $position, retry $failures: $e")
                Thread.sleep(RETRY_BACKOFF_MS * failures)
            }
        }
    }

    /** Reads from the range at the cursor; -1 from a short body just reopens the next range. */
    private fun readOpenRange(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("stream closed")
        ensureBody()
        val open = body ?: return -1
        val want = minOf(len.toLong(), bodyEnd - position).toInt()
        val n = open.read(b, off, want)
        return if (n < 0) {
            closeBody()
            read(b, off, len)
        } else {
            position += n
            bodyPos += n
            bytesFetched += n
            n
        }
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

    private fun closeBody() {
        response?.close()
        response = null
        body = null
    }

    override fun close() {
        closed = true
        closeBody()
    }

    companion object {
        const val DEFAULT_CHUNK_BYTES = 2L * 1024 * 1024
        const val MAX_FORWARD_SKIP = 256L * 1024
        private const val MAX_READ_RETRIES = 3
        private const val RETRY_BACKOFF_MS = 250L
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
