package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.player.HttpFailure
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.RecoveryStep
import com.github.libretube.player.StreamRecovery
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.shared.ui.app.PlayRequest
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LinkRenewalTest {
    private var loads = 0
    private var videos = listOf(video(itag = 135, height = 480))
    private val recovery = StreamRecovery { 0L }
    private val resolver =
        DesktopItemResolver(
            PlaybackStreamResolver(repository()),
            findDownload = { null },
            recovery = recovery,
        )
    private val expired = HttpFailure(403)

    @Test
    fun `an expired link is replaced by one to the same file`() {
        val item = open()
        // a better format has turned up in the meantime, which has other bytes
        videos = listOf(video(itag = 137, height = 720)) + videos
        val fresh = resolver.recoveryFor(item, isVideo = true)?.recover(expired, 512L)
        assertEquals("https://example.test/135?load=2", fresh?.url)
    }

    @Test
    fun `without the same file the link isn't renewed, and the video is opened again`() {
        val item = open()
        videos = listOf(video(itag = 137, height = 720))
        assertNull(resolver.recoveryFor(item, isVideo = true)?.recover(expired, 512L))
        assertEquals(RecoveryStep.REOPEN, recovery.onLost())

        val other = open()
        recovery.reset()
        videos = listOf(video(itag = 137, height = 720, lastModified = 2L))
        assertNull(resolver.recoveryFor(other, isVideo = true)?.recover(expired, 512L))
    }

    @Test
    fun `audio and video share one renewal`() {
        val item = open()
        val video = resolver.recoveryFor(item, isVideo = true)!!
        val audio = resolver.recoveryFor(item, isVideo = false)!!
        assertEquals("https://example.test/135?load=2", video.recover(expired, 512L)?.url)
        video.onReadAgain()
        assertEquals("https://example.test/140?load=2", audio.recover(expired, 256L)?.url)
        assertEquals(2, loads)
        // the renewed link is of no use either, so it isn't handed out again
        assertNull(video.recover(expired, 512L))
        assertEquals(2, loads)
    }

    @Test
    fun `another item doesn't get the links of an earlier renewal`() {
        val first = resolver.recoveryFor(open(), isVideo = true)!!
        assertNotNull(first.recover(expired, 0L))
        resolver.invalidate("one")
        val item = open()
        recovery.reset()
        val fresh = resolver.recoveryFor(item, isVideo = true)?.recover(expired, 0L)
        assertEquals("https://example.test/135?load=4", fresh?.url)
    }

    private fun open() = runBlocking { resolver.resolve(PlayRequest("one")).item }

    private fun video(itag: Int, height: Int, lastModified: Long = 1L) =
        PipedStream(
            url = "https://example.test/$itag",
            itag = itag,
            lastModified = lastModified,
            mimeType = "video/mp4",
            height = height,
            videoOnly = true,
        )

    private fun repository(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getStreams" -> streams(++loads)
                "getStreamTransportContext" -> StreamTransportContext()
                "invalidateStreamsCache" -> Unit
                else -> error(method.name)
            }
        } as MediaServiceRepository

    private fun streams(load: Int) =
        Streams(
            title = "One",
            description = "",
            uploader = "Uploader",
            uploaderUrl = "/channel/UC_one",
            thumbnailUrl = "",
            category = "Education",
            uploaderVerified = false,
            duration = 60L,
            videoStreams = videos.map { it.copy(url = "${it.url}?load=$load") },
            audioStreams =
                listOf(
                    PipedStream(
                        url = "https://example.test/140?load=$load",
                        itag = 140,
                        lastModified = 1L,
                        mimeType = "audio/mp4",
                        bitrate = 128_000,
                    ),
                ),
        )
}
