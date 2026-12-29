package com.github.libretube.player

import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.NewPipeMediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.NewPipeDownloaderImpl
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request

class PlaybackStreamResolverTest {

    private fun disabledAccessControl(): AccessControl =
        AccessControl(storage = InMemoryAccessControlStorage(allowlistEnabled = false))

    private fun playableVideo() =
        PipedStream(
            url = "https://example.com/video",
            videoOnly = true,
            mimeType = "video/mp4",
            codec = "avc1.4d401f",
            initStart = 0,
            initEnd = 700,
            indexStart = 701,
            indexEnd = 1200,
            width = 1280,
            height = 720,
            fps = 30,
            bitrate = 1_000_000,
        )

    private fun playableAudio() =
        PipedStream(
            url = "https://example.com/audio",
            videoOnly = false,
            mimeType = "audio/mp4",
            codec = "mp4a.40.2",
            initStart = 0,
            initEnd = 600,
            indexStart = 601,
            indexEnd = 900,
            bitrate = 128000,
        )

    private fun sampleStreams(
        title: String = "Video",
        videoStreams: List<PipedStream> = emptyList(),
        audioStreams: List<PipedStream> = emptyList(),
        serverAbrStreamingUrl: String? = null,
        videoPlaybackUstreamerConfig: String? = null,
        dash: String? = null,
        hls: String? = null,
        isLive: Boolean = false,
    ): Streams =
        Streams(
            title = title,
            description = "Description",
            uploader = "Channel",
            uploaderUrl = "UCchannel",
            thumbnailUrl = "https://example.com/thumb.jpg",
            category = "Education",
            uploaderVerified = false,
            duration = 120,
            videoStreams = videoStreams,
            audioStreams = audioStreams,
            serverAbrStreamingUrl = serverAbrStreamingUrl,
            videoPlaybackUstreamerConfig = videoPlaybackUstreamerConfig,
            dash = dash,
            hls = hls,
            livestream = isLive,
        )

    private fun fakeIosClient(attemptProvider: () -> Int): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body =
                    if (req.header("User-Agent") == NewPipeDownloaderImpl.IOS_USER_AGENT) {
                        """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"itag":140,"url":"https://rr1---sn-test.googlevideo.com/videoplayback?c=IOS&attempt=${attemptProvider()}"}]}}"""
                    } else {
                        """{"playabilityStatus":{"status":"OK"}}"""
                    }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun `choosePlaybackSource picks generated DASH, SABR fallback, HLS, and live sources cleanly`() {
        val unindexedWithSabr =
            sampleStreams(
                videoStreams =
                    listOf(
                        PipedStream(
                            url = "https://example.com/video",
                            videoOnly = true,
                            mimeType = "video/mp4",
                            codec = "avc1.4d401f",
                            indexEnd = 0,
                        ),
                    ),
                audioStreams =
                    listOf(
                        PipedStream(
                            url = "https://example.com/audio",
                            mimeType = "audio/mp4",
                            codec = "mp4a.40.2",
                            videoOnly = false,
                            indexEnd = 0,
                        ),
                    ),
                serverAbrStreamingUrl = "https://example.com/sabr",
                videoPlaybackUstreamerConfig = "ustreamer",
            )
        assertEquals(
            PlaybackSource.Sabr,
            PlaybackStreamResolver.choosePlaybackSource(unindexedWithSabr),
        )

        val indexedDash =
            sampleStreams(
                videoStreams = listOf(playableVideo()),
                audioStreams = listOf(playableAudio()),
                serverAbrStreamingUrl = "https://example.com/sabr",
                videoPlaybackUstreamerConfig = "ustreamer",
            )
        assertEquals(
            PlaybackSource.GeneratedDash,
            PlaybackStreamResolver.choosePlaybackSource(indexedDash),
        )

        val liveDash = sampleStreams(isLive = true, dash = "https://example.com/live.mpd")
        assertEquals(
            PlaybackSource.RemoteDash("https://example.com/live.mpd"),
            PlaybackStreamResolver.choosePlaybackSource(liveDash),
        )

        val liveHls = sampleStreams(isLive = true, hls = "https://example.com/live.m3u8")
        assertEquals(
            PlaybackSource.Hls("https://example.com/live.m3u8"),
            PlaybackStreamResolver.choosePlaybackSource(liveHls),
        )
    }

    @Test
    fun `refused direct links give way to HLS, if there is any`() {
        val direct =
            sampleStreams(
                videoStreams = listOf(playableVideo()),
                audioStreams = listOf(playableAudio()),
            )
        val both = direct.copy(hls = "https://example.com/list.m3u8")
        fun source(streams: Streams, avoids: Boolean) =
            PlaybackStreamResolver.choosePlaybackSource(streams, avoidsDirectLinks = avoids)

        assertEquals(PlaybackSource.GeneratedDash, source(both, false))
        assertEquals(PlaybackSource.Hls("https://example.com/list.m3u8"), source(both, true))
        assertEquals(PlaybackSource.GeneratedDash, source(direct, true))
    }

    @Test
    fun `resolve pairs streams, video-scoped transport context, and chosen source in one call`() =
        runBlocking {
            val clientA = OkHttpClient.Builder().build()
            val repo =
                AllowlistMediaServiceRepository(
                    delegate =
                        NewPipeMediaServiceRepository(
                            httpClient = clientA,
                            resolveRecordedUserAgent = { id ->
                                if (id == "vid_1") StreamTransportContext.IOS_USER_AGENT else null
                            },
                            remoteStreamsFetcher = {
                                sampleStreams(
                                    title = "Original",
                                    videoStreams = listOf(playableVideo()),
                                    audioStreams = listOf(playableAudio()),
                                )
                            },
                        ),
                    accessControl = disabledAccessControl(),
                )
            val resolver =
                PlaybackStreamResolver(
                    repository = repo,
                )

            val resolved = resolver.resolve("vid_1")
            assertEquals("vid_1", resolved.videoId)
            assertEquals(PlaybackSource.GeneratedDash, resolved.source)
            assertEquals(StreamTransportContext.IOS_USER_AGENT, resolved.transportContext.userAgent)
            assertSame(clientA, resolved.transportContext.httpClient)
        }

    @Test
    fun `mid-stream 403 refreshes expired stream URL and propagates updated downloader User-Agent`() =
        runBlocking {
            val videoId = "vid_e2e_403"
            var attempt = 0
            val fakeHttp = fakeIosClient { attempt }
            val downloader = NewPipeDownloaderImpl(fakeHttp)
            val repo =
                AllowlistMediaServiceRepository(
                    delegate =
                        NewPipeMediaServiceRepository(
                            httpClient = fakeHttp,
                            resolveRecordedUserAgent = downloader::recordedUserAgent,
                            remoteStreamsFetcher = { id ->
                                attempt++
                                if (attempt >= 2) {
                                    val payload =
                                        """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20260101.00.00","hl":"en","gl":"US"}},"videoId":"$id"}"""
                                            .toByteArray(StandardCharsets.UTF_8)
                                    downloader.execute(
                                        Request.Builder()
                                            .post(
                                                "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                                                payload,
                                            )
                                            .build(),
                                    )
                                }
                                sampleStreams(title = "Attempt #$attempt")
                            },
                        ),
                    accessControl = disabledAccessControl(),
                )
            val resolver = PlaybackStreamResolver(repository = repo)
            val initial = resolver.resolve(videoId)
            assertEquals(
                StreamTransportContext.DEFAULT_USER_AGENT,
                initial.transportContext.userAgent,
            )

            val renewed = resolver.resolveFresh(videoId)
            assertEquals("Attempt #2", renewed.streams.title)
            assertEquals(
                StreamTransportContext.IOS_USER_AGENT,
                renewed.transportContext.userAgent,
            )
        }

    @Test
    fun `choosePlaybackSource selects Progressive for muxed-only streams`() {
        val muxedStreams =
            sampleStreams(
                videoStreams =
                    listOf(
                        PipedStream(
                            url = "https://example.com/muxed-360.mp4",
                            videoOnly = false,
                            mimeType = "video/mp4",
                            height = 360,
                            bitrate = 500_000,
                        ),
                        PipedStream(
                            url = "https://example.com/muxed-720.mp4",
                            videoOnly = false,
                            mimeType = "video/mp4",
                            height = 720,
                            bitrate = 1_200_000,
                        ),
                    ),
            )
        assertEquals(
            PlaybackSource.Progressive("https://example.com/muxed-720.mp4"),
            PlaybackStreamResolver.choosePlaybackSource(muxedStreams),
        )
    }

    @Test
    fun `resolveFresh invalidates cached streams`() = runBlocking {
        var fetchCount = 0
        val repo =
            AllowlistMediaServiceRepository(
                delegate =
                    NewPipeMediaServiceRepository(
                        remoteStreamsFetcher = { id ->
                            fetchCount++
                            sampleStreams(title = "Fetch #$fetchCount for $id")
                        },
                    ),
                accessControl = disabledAccessControl(),
            )
        val resolver = PlaybackStreamResolver(repository = repo)

        val first = resolver.resolve("vid_cache")
        val cached = resolver.resolve("vid_cache")
        val refreshed = resolver.resolveFresh("vid_cache")
        assertEquals("Fetch #1 for vid_cache", first.streams.title)
        assertEquals("Fetch #1 for vid_cache", cached.streams.title)
        assertEquals("Fetch #2 for vid_cache", refreshed.streams.title)
    }

    @Test
    fun `only a link to the very same file can replace another`() {
        val stream =
            PipedStream(
                url = "https://example.com/old",
                itag = 140,
                lastModified = 1_700_000_000L,
                contentLength = 5_000L,
                audioTrackId = "en.4",
            )
        assertTrue(stream.isSameFileAs(stream.copy(url = "https://example.com/new")))
        val others =
            listOf(
                stream.copy(itag = 251),
                stream.copy(lastModified = 1_800_000_000L),
                stream.copy(contentLength = 5_001L),
                stream.copy(audioTrackId = "de.3"),
                stream.copy(isDrc = true),
                stream.copy(xtags = "drc=1"),
            )
        for (other in others) assertFalse(stream.isSameFileAs(other))
        val unknown = stream.copy(lastModified = null, contentLength = 0L)
        assertFalse(unknown.isSameFileAs(unknown))
        assertFalse(stream.copy(itag = null).isSameFileAs(stream.copy(itag = null)))
    }
}
