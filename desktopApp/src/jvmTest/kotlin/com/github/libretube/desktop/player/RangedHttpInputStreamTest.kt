package com.github.libretube.desktop.player

import com.github.libretube.player.HttpFailure
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RangedHttpInputStreamTest {
    private lateinit var server: MockWebServer
    private val payload = ByteArray(PAYLOAD_BYTES) { i -> (i % 251).toByte() }
    private val client = OkHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = rangedDispatcher(payload)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `range requests fetch bounded Content-Range slices`() {
        openStream().use { stream ->
            assertEquals(payload.size.toLong(), stream.length)
            val buf = ByteArray(64)
            assertEquals(64, stream.read(buf))
            assertEquals(payload.copyOf(64).toList(), buf.toList())
        }
        val ranges = List(server.requestCount) { server.takeRequest().getHeader("Range") }
        assertTrue(ranges.isNotEmpty())
        assertTrue(ranges.all { it != null && it.startsWith("bytes=") }, "ranges=$ranges")
        // Probe (0-0) or first chunk starts at 0.
        assertTrue(ranges.any { it != null && it.startsWith("bytes=0-") }, "ranges=$ranges")
    }

    @Test
    fun `skip Long_MAX_VALUE saturates at the content length without overflow`() {
        openStream().use { stream ->
            val moved = stream.skip(Long.MAX_VALUE)
            assertEquals(payload.size.toLong(), moved)
            assertEquals(-1, stream.read())
            assertEquals(0, stream.available())
        }
    }

    @Test
    fun `forward skip within the open range reuses the body without a new request`() {
        // Small chunks so the first open covers a known window.
        val chunk = 8 * 1024L
        openStream(chunkBytes = chunk).use { stream ->
            val first = ByteArray(100)
            assertEquals(100, stream.read(first))
            val afterFirstRead = stream.requests
            // Stay inside the open range and inside MAX_FORWARD_SKIP.
            stream.skip(1_000)
            val mid = ByteArray(50)
            assertEquals(50, stream.read(mid))
            assertEquals(
                "forward skip should reuse the open range",
                afterFirstRead,
                stream.requests,
            )
            val expectedStart = 100 + 1_000
            assertEquals(
                payload.copyOfRange(expectedStart, expectedStart + 50).toList(),
                mid.toList(),
            )
        }
    }

    @Test
    fun `mid-stream 403 recovers through the resolver callback at the same position`() {
        val recoveredPath = "/fresh"
        val failAfterBytes = AtomicLong(Long.MAX_VALUE)
        val recoveredAt = AtomicLong(-1)
        val recoveryCalls = AtomicInteger(0)
        val lastFailure = AtomicReference<HttpFailure?>(null)

        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path
                    val range = request.getHeader("Range")
                    val start =
                        if (path != null && range != null) {
                            parseRange(range, payload.size.toLong()).first
                        } else {
                            -1L
                        }
                    return when {
                        path == null -> MockResponse().setResponseCode(404)
                        range == null -> probeOrFull(payload)
                        !path.startsWith(recoveredPath) &&
                            start >= failAfterBytes.get() &&
                            start > 0 -> MockResponse().setResponseCode(403)
                        else -> {
                            val (from, to) = parseRange(range, payload.size.toLong())
                            partial(payload, from, to)
                        }
                    }
                }
            }

        val original = StreamEndpoint(server.url("/stale").toString(), USER_AGENT)
        val fresh = StreamEndpoint(server.url(recoveredPath).toString(), USER_AGENT)
        failAfterBytes.set(512)

        openStream(endpoint = original, chunkBytes = 512) { failure, position ->
                recoveryCalls.incrementAndGet()
                lastFailure.set(failure)
                recoveredAt.set(position)
                fresh
            }
            .use { stream ->
                val out = ByteArray(payload.size)
                var filled = 0
                while (filled < out.size) {
                    val n = stream.read(out, filled, out.size - filled)
                    if (n < 0) break
                    filled += n
                }
                assertEquals(payload.size, filled)
                assertEquals(payload.toList(), out.toList())
                assertEquals(fresh.url, stream.url)
            }

        assertEquals(1, recoveryCalls.get())
        assertEquals(403, lastFailure.get()?.code)
        // Recovery runs when opening the range that starts at the fail threshold.
        assertEquals(512L, recoveredAt.get())
    }

    @Test
    fun `a connection dropped mid-range resumes at the same byte`() {
        // Each range body is cut halfway; real servers drop a slowly drained range this way.
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range") ?: return probeOrFull(payload)
                    val (start, end) = parseRange(range, payload.size.toLong())
                    val response = partial(payload, start, end)
                    return if (start == 0L && range != "bytes=0-0") {
                        response.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    } else {
                        response
                    }
                }
            }

        openStream().use { stream ->
            assertEquals(payload.toList(), stream.readAllBytes().toList())
            assertTrue(stream.requests > 1, "requests=${stream.requests}")
        }
    }

    @Test
    fun `a range downloads in full before it is read`() {
        openStream().use { stream ->
            assertEquals(64, stream.read(ByteArray(64)))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (stream.bytesFetched < payload.size && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            assertEquals(payload.size.toLong(), stream.bytesFetched)
        }
    }

    @Test
    fun `close wakes a read waiting for bytes without a new request`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range") ?: return probeOrFull(payload)
                    val (start, end) = parseRange(range, payload.size.toLong())
                    return partial(payload, start, end).throttleBody(1024, 1, TimeUnit.SECONDS)
                }
            }
        val stream = openStream()
        assertEquals(1, stream.read(ByteArray(1)))
        val requests = stream.requests
        // Inside the range but past what has arrived: the read waits for the download.
        stream.skip(64 * 1024L)
        val closer = thread {
            Thread.sleep(300)
            stream.close()
        }
        val started = System.nanoTime()
        assertThrows(IOException::class.java) { stream.read(ByteArray(64)) }
        closer.join()
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3), "close was slow")
        assertEquals(requests, stream.requests)
        assertEquals(null, stream.failure)
    }

    @Test
    fun `a read that fails for good keeps the failure`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return when (request.getHeader("Range")) {
                        null -> probeOrFull(payload)
                        "bytes=0-0" -> partial(payload, 0, 0)
                        else -> MockResponse().setResponseCode(503)
                    }
                }
            }
        openStream().use { stream ->
            assertThrows(IOException::class.java) { stream.read(ByteArray(64)) }
            assertTrue(stream.failure?.message.orEmpty().contains("503"), "${stream.failure}")
        }
    }

    @Test
    fun `a closed stream does not reopen a range`() {
        openStream().use { stream ->
            assertEquals(64, stream.read(ByteArray(64)))
            val requests = stream.requests
            stream.close()
            assertThrows(IOException::class.java) { stream.read(ByteArray(64)) }
            assertEquals(requests, stream.requests)
        }
    }

    @Test
    fun `unrecoverable 403 fails closed without retrying forever`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range")
                    if (range == "bytes=0-0") {
                        return MockResponse()
                            .setResponseCode(206)
                            .addHeader("Content-Range", "bytes 0-0/${payload.size}")
                            .setBody(Buffer().write(byteArrayOf(payload[0])))
                    }
                    return MockResponse().setResponseCode(403)
                }
            }
        try {
            openStream(recovery = { _, _ -> null }).use { it.read() }
            throw AssertionError("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("403"), e.message!!)
        }
    }

    @Test
    fun `HTTP 200 on probeLength and position 0 open works without Content-Range`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = probeOrFull(payload)
            }
        openStream(chunkBytes = 1024L).use { stream ->
            assertEquals(payload.size.toLong(), stream.length)
            val buf = ByteArray(128)
            assertEquals(128, stream.read(buf))
            assertEquals(payload.copyOf(128).toList(), buf.toList())
        }
    }

    @Test
    fun `a renewed link only counts once it could be read`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path.orEmpty().startsWith("/fresh")) probeOrFull(payload)
                    else MockResponse().setResponseCode(403)
            }
        for (path in listOf("/fresh", "/expired")) {
            var readAgain = 0
            val recovery =
                object : StreamUrlRecovery {
                    override fun recover(failure: HttpFailure, position: Long) =
                        StreamEndpoint(server.url(path).toString(), USER_AGENT)

                    override fun onReadAgain() {
                        readAgain++
                    }
                }
            // a link that never expired has nothing to count
            openStream(
                    StreamEndpoint(server.url("/fresh").toString(), USER_AGENT),
                    recovery = recovery,
                )
                .close()
            assertEquals(0, readAgain)
            runCatching { openStream(recovery = recovery).close() }
            assertEquals(if (path == "/fresh") 1 else 0, readAgain)
        }
    }

    @Test
    fun `probeLength recovers from HTTP 403 via StreamUrlRecovery`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val range = request.getHeader("Range")
                    return when {
                        !path.startsWith("/fresh") -> MockResponse().setResponseCode(403)
                        range == null -> probeOrFull(payload)
                        else -> {
                            val (start, end) = parseRange(range, payload.size.toLong())
                            partial(payload, start, end)
                        }
                    }
                }
            }
        val freshUrl = server.url("/fresh").toString()
        openStream(
                recovery = { failure, pos ->
                    assertEquals(403, failure.code)
                    assertEquals(0L, pos)
                    StreamEndpoint(freshUrl, USER_AGENT)
                },
            )
            .use { stream ->
                assertEquals(payload.size.toLong(), stream.length)
                assertEquals(freshUrl, stream.url)
                val buf = ByteArray(32)
                assertEquals(32, stream.read(buf))
                assertEquals(payload.copyOf(32).toList(), buf.toList())
            }
    }

    @Test
    fun `reading past half of a chunk prefetches and promotes the next range`() {
        val chunk = 16 * 1024L
        openStream(chunkBytes = chunk).use { stream ->
            val firstHalfPlus = ByteArray((chunk / 2 + 256).toInt())
            var readTotal = 0
            while (readTotal < firstHalfPlus.size) {
                val n = stream.read(firstHalfPlus, readTotal, firstHalfPlus.size - readTotal)
                assertTrue(n > 0)
                readTotal += n
            }
            // Wait briefly for the background prefetch of [16K, 32K) to complete
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (stream.requests < 2 && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            assertTrue("expected prefetched second range request", stream.requests >= 2)

            val rest = ByteArray(chunk.toInt())
            var restRead = 0
            while (restRead < rest.size) {
                val n = stream.read(rest, restRead, rest.size - restRead)
                assertTrue(n > 0)
                restRead += n
            }
            val expected =
                payload.copyOfRange(firstHalfPlus.size, firstHalfPlus.size + rest.size).toList()
            assertEquals(expected, rest.toList())
        }
    }

    private fun openStream(
        endpoint: StreamEndpoint = StreamEndpoint(server.url("/media").toString(), USER_AGENT),
        chunkBytes: Long = RangedHttpInputStream.DEFAULT_CHUNK_BYTES,
        recovery: StreamUrlRecovery? = null,
    ): RangedHttpInputStream =
        RangedHttpInputStream(
            initialEndpoint = endpoint,
            client = client,
            recovery = recovery,
            chunkBytes = chunkBytes,
        )

    private fun rangedDispatcher(body: ByteArray) =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range") ?: return probeOrFull(body)
                val (start, end) = parseRange(range, body.size.toLong())
                return partial(body, start, end)
            }
        }

    private fun probeOrFull(body: ByteArray): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Length", body.size.toString())
            .setBody(Buffer().write(body))

    private fun partial(body: ByteArray, start: Long, end: Long): MockResponse {
        val from = start.toInt()
        val toExclusive = (end + 1).toInt().coerceAtMost(body.size)
        val slice = body.copyOfRange(from, toExclusive)
        return MockResponse()
            .setResponseCode(206)
            .addHeader("Content-Range", "bytes $start-$end/${body.size}")
            .setBody(Buffer().write(slice))
    }

    private fun parseRange(header: String, length: Long): Pair<Long, Long> {
        val spec = header.removePrefix("bytes=")
        val start = spec.substringBefore('-').toLong()
        val endPart = spec.substringAfter('-')
        val end = if (endPart.isEmpty()) length - 1 else endPart.toLong()
        return start to end
    }

    private fun assertTrue(condition: Boolean, message: String) {
        assertTrue(message, condition)
    }

    private companion object {
        const val PAYLOAD_BYTES = 256 * 1024
        const val USER_AGENT = "TubikTest/1.0"
    }
}
