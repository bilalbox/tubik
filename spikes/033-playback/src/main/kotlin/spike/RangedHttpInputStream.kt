package spike

import java.io.IOException
import java.io.InputStream
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Random-access reads over HTTP in bounded byte ranges, for FFmpeg's custom I/O.
 *
 * YouTube throttles one long open-ended request (FFmpeg's own HTTP client), while bounded ranges
 * download at full speed. JavaCV seeks with `reset()` + `skip()`, so both only move a cursor; the
 * next [read] opens a range at the cursor.
 */
class RangedHttpInputStream(
    private val url: String,
    private val userAgent: String,
    private val client: OkHttpClient = http,
    private val chunkBytes: Long = 2L * 1024 * 1024,
) : InputStream() {
    val length: Long = probeLength()
    private var position = 0L
    private var response: Response? = null
    private var body: InputStream? = null
    private var bodyEnd = 0L // exclusive end of the open range

    @Volatile
    var bytesFetched = 0L
        private set

    @Volatile
    var requests = 0
        private set

    private fun probeLength(): Long {
        Regex("[?&]clen=(\\d+)").find(url)?.let {
            return it.groupValues[1].toLong()
        }
        val req =
            Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .header("User-Agent", userAgent)
                .build()
        client.newCall(req).execute().use { r ->
            val total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
            return total ?: throw IOException("no length for $url (HTTP ${r.code})")
        }
    }

    private var bodyPos = 0L // where the open range's next byte is

    private fun openAtPosition() {
        closeBody()
        val end = minOf(position + chunkBytes, length) - 1
        val req =
            Request.Builder()
                .url(url)
                .header("Range", "bytes=$position-$end")
                .header("User-Agent", userAgent)
                .build()
        val r = client.newCall(req).execute()
        requests++
        if (r.code != 206) {
            r.close()
            // A 403/410 here is where stream recovery (fresh URLs) would plug in.
            throw IOException("HTTP ${r.code} for range $position-$end")
        }
        response = r
        body = r.body.byteStream()
        bodyPos = position
        bodyEnd = end + 1
    }

    /** Reuses the open range when the cursor is at, or a little ahead of, where it stands. */
    private fun ensureBody() {
        val open = body
        if (
            open != null &&
                position >= bodyPos &&
                position < bodyEnd &&
                position - bodyPos <= MAX_FORWARD_SKIP
        ) {
            if (position > bodyPos) {
                open.skipNBytes(position - bodyPos)
                bodyPos = position
            }
            return
        }
        openAtPosition()
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == 1) one[0].toInt() and 0xff else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (position >= length) return -1
        ensureBody()
        val want = minOf(len.toLong(), bodyEnd - position).toInt()
        val n = body!!.read(b, off, want)
        if (n < 0) {
            closeBody()
            return read(b, off, len)
        }
        position += n
        bodyPos += n
        bytesFetched += n
        return n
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

    override fun close() = closeBody()

    private companion object {
        const val MAX_FORWARD_SKIP = 256L * 1024
    }
}
