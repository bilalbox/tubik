package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.enums.FileType
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRequestTest {
    @Test
    fun `requestFor picks video at or below preferred quality`() {
        val streams =
            streams(
                videos =
                    listOf(
                        video("1080p", "mp4", "https://v/1080"),
                        video("720p", "mp4", "https://v/720"),
                        video("360p", "webm", "https://v/360"),
                    ),
                audios = listOf(audio("128kbps", "m4a", "https://a/128")),
            )

        val request =
            DownloadQualityDefaults.requestFor(
                videoId = "vid",
                streams = streams,
                videoQualityPref = "720",
                audioQualityPref = "best",
            )

        assertEquals("720p", request.videoQuality)
        assertEquals("mp4", request.videoFormat)
        assertEquals("128kbps", request.audioQuality)
        assertEquals("m4a", request.audioFormat)
    }

    @Test
    fun `requestFor none video still keeps best audio`() {
        val streams =
            streams(
                videos = listOf(video("1080p", "mp4", "https://v/1080")),
                audios =
                    listOf(
                        audio("256kbps", "m4a", "https://a/256"),
                        audio("64kbps", "webm", "https://a/64"),
                    ),
            )

        val request =
            DownloadQualityDefaults.requestFor(
                videoId = "vid",
                streams = streams,
                videoQualityPref = "none",
                audioQualityPref = "lowest",
            )

        assertNull(request.videoQuality)
        assertEquals("64kbps", request.audioQuality)
        assertEquals("webm", request.audioFormat)
    }

    @Test
    fun `toDownloadItems resolves matching streams`() {
        val streams =
            streams(
                videos = listOf(video("720p", "mp4", "https://v/720")),
                audios = listOf(audio("128kbps", "m4a", "https://a/128", locale = "en")),
            )
        val request =
            DownloadRequest(
                videoId = "vid",
                videoFormat = "mp4",
                videoQuality = "720p",
                audioFormat = "m4a",
                audioQuality = "128kbps",
                audioLanguage = "en",
            )

        val items = streams.toDownloadItems(request)
        assertEquals(2, items.size)
        assertTrue(items.any { it.type == FileType.VIDEO && it.quality == "720p" })
        assertTrue(items.any { it.type == FileType.AUDIO && it.language == "en" })
    }

    @Test
    fun `eligibleVideos drops HLS and empty urls`() {
        val streams =
            streams(
                videos =
                    listOf(
                        video("1080p", "HLS", "https://v/hls"),
                        video("720p", "mp4", null),
                        video("480p", "mp4", "https://v/480"),
                    ),
                audios = emptyList(),
            )
        assertEquals(
            listOf("480p"),
            DownloadQualityDefaults.eligibleVideos(streams).map { it.quality },
        )
    }

    private fun streams(videos: List<PipedStream>, audios: List<PipedStream>) =
        Streams(
            title = "t",
            description = "d",
            uploadTimestamp = Instant.fromEpochMilliseconds(0),
            uploader = "u",
            uploaderUrl = "/channel/UC",
            thumbnailUrl = "https://thumb",
            category = "Music",
            uploaderVerified = false,
            duration = 10,
            videoStreams = videos,
            audioStreams = audios,
        )

    private fun video(quality: String, format: String, url: String?) =
        PipedStream(url = url, format = format, quality = quality, mimeType = "video/mp4")

    private fun audio(quality: String, format: String, url: String?, locale: String? = null) =
        PipedStream(
            url = url,
            format = format,
            quality = quality,
            mimeType = "audio/mp4",
            audioTrackLocale = locale,
        )
}
