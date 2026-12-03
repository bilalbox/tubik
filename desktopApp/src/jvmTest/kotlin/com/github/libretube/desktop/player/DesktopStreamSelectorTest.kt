package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopStreamSelectorTest {
    @Test
    fun `choose picks tallest video under the height cap and loudest audio`() {
        val streams =
            baseStreams(
                video =
                    listOf(
                        video(360, "http://v/360"),
                        video(1080, "http://v/1080"),
                        video(1440, "http://v/1440"),
                    ),
                audio =
                    listOf(
                        audio(64_000, "http://a/64"),
                        audio(160_000, "http://a/160"),
                    ),
            )
        val chosen = DesktopStreamSelector.choose(streams, maxHeight = 1080)!!
        assertEquals("http://v/1080", chosen.video.url)
        assertEquals("http://a/160", chosen.audio.url)
    }

    @Test
    fun `choose returns null without a progressive pair`() {
        assertNull(
            DesktopStreamSelector.choose(
                baseStreams(video = listOf(video(720, "http://v")), audio = emptyList()),
            ),
        )
    }

    @Test
    fun `chooseAudio picks the loudest progressive audio`() {
        val streams =
            baseStreams(
                video = emptyList(),
                audio =
                    listOf(
                        audio(64_000, "http://a/64"),
                        audio(160_000, "http://a/160"),
                    ),
            )
        assertEquals("http://a/160", DesktopStreamSelector.chooseAudio(streams)!!.url)
    }

    private fun video(height: Int, url: String) =
        PipedStream(url = url, videoOnly = true, height = height, fps = 30, bitrate = 1_000_000)

    private fun audio(bitrate: Int, url: String) =
        PipedStream(url = url, videoOnly = false, bitrate = bitrate)

    private fun baseStreams(video: List<PipedStream>, audio: List<PipedStream>) =
        Streams(
            title = "t",
            description = "",
            uploadTimestamp = Instant.fromEpochMilliseconds(0),
            uploader = "u",
            uploaderUrl = "/c",
            thumbnailUrl = "",
            category = "Education",
            uploaderVerified = false,
            duration = 10,
            videoStreams = video,
            audioStreams = audio,
        )
}
