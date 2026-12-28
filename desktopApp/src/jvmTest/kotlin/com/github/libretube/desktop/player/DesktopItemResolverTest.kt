package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopItemResolverTest {
    private val temp = Files.createTempDirectory("desktop-item-resolver")

    @After
    fun tearDown() {
        PlayingQueue.clear()
        PlayingQueue.queueMode = PlayingQueueMode.ONLINE
        temp.toFile().deleteRecursively()
    }

    @Test
    fun `resolveOffline rejects video whose channel is not in Allowed Channels`() = runBlocking {
        val entry = downloadedEntry("vid-blocked", "/channel/UC_BLOCKED")
        val accessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = true),
                getAllowedChannelIds = { setOf("UC_ALLOWED") },
            )
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(unusedRepository()),
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val error = runCatching {
            resolver.resolve(PlayRequest(videoId = "vid-blocked", preferOffline = true))
        }
            .exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals("Channel is not in your Allowed Channels", error?.message)
    }

    @Test
    fun `resolveOffline allows video whose channel is in Allowed Channels`() = runBlocking {
        val entry = downloadedEntry("vid-ok", "/channel/UC_ALLOWED")
        val accessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = true),
                getAllowedChannelIds = { setOf("UC_ALLOWED") },
            )
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(unusedRepository()),
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val resolved = resolver.resolve(PlayRequest(videoId = "vid-ok", preferOffline = true))

        assertTrue(resolved.isOffline)
        assertEquals("vid-ok", resolved.item.id)
    }

    @Test
    fun `resolveOffline allows any channel when Allowlist is disabled`() = runBlocking {
        val entry = downloadedEntry("vid-any", "/channel/UC_OTHER")
        val accessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = false),
                getAllowedChannelIds = { emptySet() },
            )
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(unusedRepository()),
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val resolved = resolver.resolve(PlayRequest(videoId = "vid-any", preferOffline = true))

        assertTrue(resolved.isOffline)
        assertEquals("vid-any", resolved.item.id)
    }

    @Test
    fun `resolve prefers a ready local download for online requests`() = runBlocking {
        val entry = downloadedEntry("vid-local", "/channel/UC_ALLOWED")
        val accessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = true),
                getAllowedChannelIds = { setOf("UC_ALLOWED") },
            )
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(unusedRepository()),
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val resolved = resolver.resolve(PlayRequest(videoId = "vid-local", preferOffline = false))

        assertTrue(resolved.isOffline)
        assertEquals("vid-local", resolved.item.id)
    }

    @Test
    fun `resolve enforces Allowlist when auto-playing a ready local download`() = runBlocking {
        val entry = downloadedEntry("vid-blocked", "/channel/UC_BLOCKED")
        val accessControl =
            AccessControl(
                storage = InMemoryAccessControlStorage(allowlistEnabled = true),
                getAllowedChannelIds = { setOf("UC_ALLOWED") },
            )
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(unusedRepository()),
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val error = runCatching {
            resolver.resolve(PlayRequest(videoId = "vid-blocked", preferOffline = false))
        }
            .exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals("Channel is not in your Allowed Channels", error?.message)
    }

    @Test
    fun `a leftover offline queue does not keep online requests offline`() = runBlocking {
        PlayingQueue.queueMode = PlayingQueueMode.OFFLINE
        val streams = onlineTestStreams()
        val repo =
            Proxy.newProxyInstance(
                MediaServiceRepository::class.java.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getStreams" -> streams
                    "getStreamTransportContext" -> StreamTransportContext()
                    else -> error("unexpected ${method.name}")
                }
            } as MediaServiceRepository
        val resolver =
            DesktopItemResolver(resolver = PlaybackStreamResolver(repo), findDownload = { null })

        assertFalse(resolver.resolve(PlayRequest(videoId = "vid-online")).isOffline)
    }

    @Test
    fun `resolve falls back to online when local download is incomplete`() = runBlocking {
        val partial = temp.resolve("vid-partial.mp4").also { it.writeBytes(ByteArray(4)) }
        val entry =
            DownloadWithItems(
                Download(
                    videoId = "vid-partial",
                    title = "Title",
                    uploader = "Uploader",
                    uploaderUrl = "/channel/UC_ALLOWED",
                    duration = 30,
                ),
                listOf(
                    DownloadItem(
                        id = 1,
                        type = FileType.VIDEO,
                        videoId = "vid-partial",
                        fileName = "vid-partial.mp4",
                        path = partial.toString(),
                        downloadSize = 100,
                    ),
                ),
            )
        var networkCalled = false
        val repo =
            Proxy.newProxyInstance(
                MediaServiceRepository::class.java.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, _, _ ->
                networkCalled = true
                error("online fallback reached")
            } as MediaServiceRepository
        val resolver =
            DesktopItemResolver(
                resolver = PlaybackStreamResolver(repo),
                findDownload = { entry },
            )

        val error = runCatching {
            resolver.resolve(PlayRequest(videoId = "vid-partial", preferOffline = false))
        }
            .exceptionOrNull()

        assertTrue("expected online fallback to be attempted", networkCalled)
        assertTrue(error != null)
    }

    @Test
    fun `resolve online returns pure choices and honors setMaxHeight and chooseAudioTrack`() =
        runBlocking {
            val streams = onlineTestStreams()
            val repo =
                Proxy.newProxyInstance(
                    MediaServiceRepository::class.java.classLoader,
                    arrayOf(MediaServiceRepository::class.java),
                ) { _, method, _ ->
                    when (method.name) {
                        "getStreams" -> streams
                        "getStreamTransportContext" -> StreamTransportContext()
                        else -> error("unexpected ${method.name}")
                    }
                } as MediaServiceRepository
            val resolver =
                DesktopItemResolver(
                    resolver = PlaybackStreamResolver(repo),
                    findDownload = { null },
                )

            resolver.setMaxHeight(480)
            resolver.chooseAudioTrack("vid-online", "es")
            val resolved = resolver.resolve(PlayRequest(videoId = "vid-online"))

            assertFalse(resolved.isOffline)
            assertEquals("https://example.test/v480.mp4", resolved.item.video?.url)
            assertEquals("https://example.test/a-es.m4a", resolved.item.audio?.url)
            assertNotNull(resolved.choices)
            assertEquals(480, resolved.choices?.selectedVideo?.height)
            assertEquals("es", resolved.choices?.selectedAudio?.audioTrackId)
            assertTrue(PlayingQueue.getStreams().isEmpty())
        }

    private fun onlineTestStreams(): Streams =
        Streams(
            title = "Demo",
            description = "",
            uploadTimestamp = Instant.fromEpochMilliseconds(0),
            uploader = "Uploader",
            uploaderUrl = "/channel/UC_ALLOWED",
            thumbnailUrl = "",
            category = "Education",
            uploaderVerified = false,
            duration = 60,
            videoStreams =
                listOf(
                    PipedStream(
                        url = "https://example.test/v1080.mp4",
                        format = "MPEG_4",
                        quality = "1080p",
                        mimeType = "video/mp4",
                        height = 1080,
                        fps = 30,
                        bitrate = 2_000_000,
                        videoOnly = true,
                    ),
                    PipedStream(
                        url = "https://example.test/v480.mp4",
                        format = "MPEG_4",
                        quality = "480p",
                        mimeType = "video/mp4",
                        height = 480,
                        fps = 30,
                        bitrate = 800_000,
                        videoOnly = true,
                    ),
                ),
            audioStreams =
                listOf(
                    PipedStream(
                        url = "https://example.test/a-en.m4a",
                        format = "M4A",
                        mimeType = "audio/mp4",
                        audioTrackId = "en",
                        audioTrackType = "ORIGINAL",
                        bitrate = 128_000,
                        videoOnly = false,
                    ),
                    PipedStream(
                        url = "https://example.test/a-es.m4a",
                        format = "M4A",
                        mimeType = "audio/mp4",
                        audioTrackId = "es",
                        audioTrackType = "DUBBED",
                        bitrate = 128_000,
                        videoOnly = false,
                    ),
                ),
        )

    private fun unusedRepository(): MediaServiceRepository =
        Proxy.newProxyInstance(
            MediaServiceRepository::class.java.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, _, _ ->
            error("network unused")
        } as MediaServiceRepository

    private fun downloadedEntry(videoId: String, uploaderUrl: String): DownloadWithItems {
        val video = temp.resolve("$videoId.mp4").also { it.writeBytes(ByteArray(8)) }
        return DownloadWithItems(
            Download(
                videoId = videoId,
                title = "Title $videoId",
                uploader = "Uploader",
                uploaderUrl = uploaderUrl,
                duration = 30,
            ),
            listOf(
                DownloadItem(
                    id = 1,
                    type = FileType.VIDEO,
                    videoId = videoId,
                    fileName = "$videoId.mp4",
                    path = video.toString(),
                    downloadSize = 8,
                ),
            ),
        )
    }
}
