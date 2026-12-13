package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.desktop.DesktopOutside
import com.github.libretube.enums.FileType
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
                options = DesktopVideoOptions(DesktopOutside {}, {}, {}),
                maxHeight = { 1080 },
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val error = runCatching {
            resolver.resolve(
                PlayRequest(videoId = "vid-blocked", preferOffline = true),
                channelOptOut = false,
            )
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
                options = DesktopVideoOptions(DesktopOutside {}, {}, {}),
                maxHeight = { 1080 },
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val resolved =
            resolver.resolve(
                PlayRequest(videoId = "vid-ok", preferOffline = true),
                channelOptOut = false,
            )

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
                options = DesktopVideoOptions(DesktopOutside {}, {}, {}),
                maxHeight = { 1080 },
                findDownload = { entry },
                isChannelAllowed = { uploaderUrl ->
                    accessControl.snapshot().isChannelAllowed(uploaderUrl)
                },
            )

        val resolved =
            resolver.resolve(
                PlayRequest(videoId = "vid-any", preferOffline = true),
                channelOptOut = false,
            )

        assertTrue(resolved.isOffline)
        assertEquals("vid-any", resolved.item.id)
    }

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
