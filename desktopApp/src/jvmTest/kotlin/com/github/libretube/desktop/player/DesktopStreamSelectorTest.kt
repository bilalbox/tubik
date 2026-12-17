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

    @Test
    fun `choose falls back to lowest available video when all exceed maxHeight`() {
        val streams =
            baseStreams(
                video = listOf(video(1440, "http://v/1440"), video(2160, "http://v/2160")),
                audio = listOf(audio(160_000, "http://a/160")),
            )
        val chosen = DesktopStreamSelector.choose(streams, maxHeight = 1080)!!
        assertEquals("http://v/1440", chosen.video.url)
        assertEquals("http://a/160", chosen.audio.url)
    }

    @Test
    fun `choose and chooseAudio fall back to muxed stream when adaptive streams are absent`() {
        val muxed720 =
            PipedStream(
                url = "http://m/720",
                videoOnly = false,
                height = 720,
                fps = 30,
                bitrate = 1_000_000,
            )
        val streams = baseStreams(video = listOf(muxed720), audio = emptyList())
        val chosen = DesktopStreamSelector.choose(streams, maxHeight = 1080)!!
        assertEquals("http://m/720", chosen.video.url)
        assertEquals("http://m/720", chosen.audio.url)
        assertEquals("http://m/720", DesktopStreamSelector.chooseAudio(streams)!!.url)
    }

    @Test
    fun `chooseSabr and chooseSabrAudio select best itag streams under maxHeight`() {
        val streams =
            baseStreams(
                video =
                    listOf(
                        video(720, "sabr://720").copy(itag = 136),
                        video(1440, "sabr://1440").copy(itag = 271),
                    ),
                audio =
                    listOf(
                        audio(64_000, "sabr://a64").copy(itag = 139),
                        audio(160_000, "sabr://a160").copy(itag = 251),
                    ),
            )
        val (sabrVideo, sabrAudio) = DesktopStreamSelector.chooseSabr(streams, maxHeight = 1080)!!
        assertEquals(136, sabrVideo!!.stream.itag)
        assertEquals(251, sabrAudio.stream.itag)
        assertEquals(251, DesktopStreamSelector.chooseSabrAudio(streams)!!.stream.itag)
    }

    @Test
    fun `audio prefers the original track over a higher-bitrate dub`() {
        // Shape of a real multi-language video: dubs often edge out the original on bitrate.
        val streams =
            baseStreams(
                video = listOf(video(720, "http://v/720")),
                audio =
                    listOf(
                        dub("id", 155_984, "http://a/id"),
                        original(144_266, "http://a/en"),
                        original(59_602, "http://a/en-low"),
                        dub("es", 149_818, "http://a/es"),
                    ),
            )
        assertEquals("http://a/en", DesktopStreamSelector.choose(streams)!!.audio.url)
        assertEquals("http://a/en", DesktopStreamSelector.chooseAudio(streams)!!.url)
    }

    @Test
    fun `audio follows the chosen track and ignores a track the video does not have`() {
        val streams =
            baseStreams(
                video = listOf(video(720, "http://v/720").copy(itag = 136)),
                audio =
                    listOf(
                        original(144_266, "http://a/en").copy(itag = 251),
                        dub("es", 70_000, "http://a/es-low").copy(itag = 250),
                        dub("es", 149_818, "http://a/es").copy(itag = 251),
                    ),
            )
        val spanish = "es.3"
        assertEquals(
            "http://a/es",
            DesktopStreamSelector.choose(streams, 1080, spanish)!!.audio.url,
        )
        assertEquals("http://a/es", DesktopStreamSelector.chooseAudio(streams, spanish)!!.url)
        assertEquals(
            "http://a/es",
            DesktopStreamSelector.chooseSabr(streams, 1080, spanish)!!.second.stream.url,
        )
        assertEquals("http://a/en", DesktopStreamSelector.choose(streams, 1080, "ta.3")!!.audio.url)
    }

    @Test
    fun `audio avoids dubbed and descriptive tracks when none is marked original`() {
        val streams =
            baseStreams(
                video = emptyList(),
                audio =
                    listOf(
                        dub("es", 160_000, "http://a/es"),
                        audio(128_000, "http://a/plain"),
                        audio(150_000, "http://a/described")
                            .copy(audioTrackId = "en.2", audioTrackType = "DESCRIPTIVE"),
                    ),
            )
        assertEquals("http://a/plain", DesktopStreamSelector.chooseAudio(streams)!!.url)
    }

    private fun original(bitrate: Int, url: String) =
        audio(bitrate, url).copy(audioTrackId = "en-US.4", audioTrackType = "ORIGINAL")

    private fun dub(language: String, bitrate: Int, url: String) =
        audio(bitrate, url).copy(audioTrackId = "$language.3", audioTrackType = "DUBBED")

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
