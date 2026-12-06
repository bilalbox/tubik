package com.github.libretube.desktop.player

import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import okhttp3.Call
import okhttp3.Response

/**
 * One byte range of a media stream, downloaded at full network speed on its own thread.
 *
 * The player consumes a range at playback speed; draining the connection that slowly keeps it open
 * for minutes, and servers reset it. Here the connection is done in seconds, and [read] waits only
 * until the byte it needs has arrived. Only the download thread touches the response; [cancel]
 * aborts it through the [Call].
 */
internal class RangeDownload(
    val start: Long,
    val endExclusive: Long,
    private val call: Call,
    private val response: Response,
    private val onBytes: (Int) -> Unit,
) {
    private val bytes = ByteArray((endExclusive - start).toInt())
    private val lock = ReentrantLock()
    private val arrived = lock.newCondition()
    private var filled = 0
    private var finished = false
    private var cancelled = false
    private var failure: IOException? = null

    val downloaded: Int
        get() = lock.withLock { filled }

    fun start() {
        thread(isDaemon = true, name = THREAD_NAME) { download() }
    }

    /** Whether [position] is in this range and close enough to what has arrived to wait for. */
    fun covers(position: Long): Boolean =
        position in start until endExclusive &&
            position - start <= downloaded + RangedHttpInputStream.MAX_FORWARD_SKIP

    /**
     * Copies bytes from [position] into [b] once at least one has arrived. Throws the download's
     * failure, or a cancellation, when the byte at [position] will never arrive.
     */
    fun read(position: Long, b: ByteArray, off: Int, len: Int): Int = lock.withLock {
        val at = (position - start).toInt()
        while (filled <= at && !finished && !cancelled) {
            arrived.await()
        }
        if (filled <= at) {
            throw failure
                ?: IOException(if (cancelled) "range cancelled" else "range ended at $filled")
        }
        val n = minOf(len, filled - at)
        System.arraycopy(bytes, at, b, off, n)
        n
    }

    fun cancel() {
        lock.withLock {
            cancelled = true
            arrived.signalAll()
        }
        call.cancel()
    }

    private fun download() {
        try {
            val source = response.body.byteStream()
            var at = 0
            while (at < bytes.size) {
                val n = source.read(bytes, at, minOf(bytes.size - at, READ_STEP))
                if (n < 0) throw IOException("range ended early at ${start + at} of $endExclusive")
                at += n
                onBytes(n)
                lock.withLock {
                    filled = at
                    arrived.signalAll()
                }
            }
        } catch (e: IOException) {
            lock.withLock { failure = e }
        } finally {
            response.close()
            lock.withLock {
                finished = true
                arrived.signalAll()
            }
        }
    }

    private companion object {
        const val THREAD_NAME = "tubik-range-download"
        const val READ_STEP = 64 * 1024
    }
}
