package com.github.libretube.desktop.player

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamLossTest {
    private val server = MockWebServer()
    private val payload = ByteArray(4096) { it.toByte() }
    @Volatile private var failing = false

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range").orEmpty()
                    return when {
                        range == "bytes=0-0" -> rangeOf(0, 0)
                        failing -> MockResponse().setResponseCode(503)
                        else -> rangeOf(0, payload.size - 1)
                    }
                }
            }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `the end of a healthy stream is not a loss`() {
        val reported = mutableListOf<IOException>()
        val loss = StreamLoss { reported += it }
        stream().use { s ->
            assertEquals(payload.size, s.readAllBytes().size)
            assertFalse(loss.check("audio", s))
        }
        assertFalse(loss.check("video", null))
        assertFalse(loss.failed)
        assertTrue(reported.isEmpty())
    }

    @Test
    fun `a lost stream is reported once until reset`() {
        failing = true
        val reported = mutableListOf<IOException>()
        val loss = StreamLoss { reported += it }
        stream().use { s ->
            assertThrows(IOException::class.java) { s.read(ByteArray(16)) }
            // Audio and video workers both end on the same loss; one report.
            assertTrue(loss.check("audio", s))
            assertTrue(loss.check("video", s))
            assertTrue(loss.failed)
            assertEquals(1, reported.size)
            assertTrue(reported.single().message.orEmpty().contains("503"))

            loss.reset()
            assertFalse(loss.failed)
            assertTrue(loss.check("audio", s))
            assertEquals(2, reported.size)
        }
    }

    @Test
    fun `a failed seek counts as a loss and is reported once`() {
        val reported = mutableListOf<IOException>()
        val loss = StreamLoss { reported += it }
        loss.report("seek", IOException("cannot seek"))
        loss.report("seek", IOException("again"))
        assertTrue(loss.failed)
        assertEquals("cannot seek", reported.single().message)
    }

    private fun stream() =
        RangedHttpInputStream(
            StreamEndpoint(server.url("/media").toString(), "TubikTest/1.0"),
            client = OkHttpClient(),
        )

    private fun rangeOf(start: Int, end: Int): MockResponse =
        MockResponse()
            .setResponseCode(206)
            .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
            .setBody(Buffer().write(payload.copyOfRange(start, end + 1)))
}
