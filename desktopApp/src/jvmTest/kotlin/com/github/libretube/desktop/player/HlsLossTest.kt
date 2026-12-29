package com.github.libretube.desktop.player

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Frame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FFmpeg reads HLS by itself and reports a lost connection as the end of the stream. */
class HlsLossTest {
    private val server = MockWebServer()
    private val folder: File = Files.createTempDirectory("tubik-hls-test").toFile()
    private val isCut = AtomicBoolean(false)
    private val ended = CountDownLatch(1)
    private val lost = CountDownLatch(1)
    @Volatile private var wasPlaying: Boolean? = null

    @Before
    fun setUp() {
        ensureDesktopMediaRuntime()
        record()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val name = request.path.orEmpty().removePrefix("/")
                    val segment = name.removePrefix("part").removeSuffix(".ts").toIntOrNull()
                    val isLost = isCut.get() && segment != null && segment >= LOST_FROM
                    val file = folder.resolve(name)
                    if (isLost || !file.isFile) return MockResponse().setResponseCode(403)
                    return MockResponse().setBody(Buffer().write(file.readBytes()))
                }
            }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        folder.deleteRecursively()
    }

    @Test
    fun `an HLS stream that breaks off is lost, not over`() {
        isCut.set(true)
        player().use { player ->
            player.play(item())
            assertTrue(lost.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertTrue(player.streamFailed)
            assertFalse(player.isPlaying)
            assertEquals(true, wasPlaying)
        }
        assertEquals(1, ended.count)
    }

    @Test
    fun `an HLS stream that was read in full is over`() {
        player().use { player ->
            player.play(item(), startMs = SECONDS * 1_000L - 2_000L)
            assertTrue(ended.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertFalse(player.streamFailed)
        }
        assertEquals(1, lost.count)
    }

    @Test
    fun `seeking to the end of an HLS stream isn't a loss`() {
        player().use { player ->
            player.play(item())
            player.seekTo(SECONDS * 1_000L)
            assertTrue(ended.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertFalse(player.streamFailed)
        }
        assertEquals(1, lost.count)
    }

    @Test
    fun `nobody knows when a live stream is over`() {
        player().use { player ->
            player.play(item().copy(durationMs = 0L), startMs = SECONDS * 1_000L - 2_000L)
            assertTrue(lost.await(WAIT_SECONDS, TimeUnit.SECONDS))
        }
        assertEquals(1, ended.count)
    }

    private fun player() =
        DesktopPlayer(
            engineFactory = { null },
            output = ClockOnlySink(),
            onItemEnded = { ended.countDown() },
            onItemFailed = {
                wasPlaying = it
                lost.countDown()
            },
        )

    private fun item() =
        DesktopMediaItem(
            id = "hls",
            hls = StreamEndpoint(server.url("/list.m3u8").toString(), "TubikTest/1.0"),
            hlsAudioOnly = true,
            durationMs = SECONDS * 1_000L,
        )

    /** Silence is enough; only how much of it arrives matters. */
    private fun record() {
        FFmpegFrameRecorder(folder.resolve("list.m3u8"), 1).use { recorder ->
            recorder.format = "hls"
            recorder.audioCodec = avcodec.AV_CODEC_ID_AAC
            recorder.sampleRate = RATE
            recorder.setOption("hls_time", "2")
            recorder.setOption("hls_list_size", "0")
            recorder.setOption("hls_segment_filename", folder.resolve("part%d.ts").path)
            recorder.start()
            repeat(SECONDS) {
                val frame = Frame()
                frame.sampleRate = RATE
                frame.audioChannels = 1
                frame.samples = arrayOf(java.nio.ShortBuffer.allocate(RATE))
                recorder.record(frame)
            }
            recorder.stop()
        }
    }

    private companion object {
        const val RATE = 44_100
        const val SECONDS = 20
        const val LOST_FROM = 2
        const val WAIT_SECONDS = 15L
    }
}
