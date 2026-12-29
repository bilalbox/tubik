package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.desktop.DesktopOutside
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.enums.FileType
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopMusicRemovalToggleTest {
    private val approve = PinPromptAdapter { onVerified, _ -> onVerified() }

    private fun unusedRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, _ ->
            error(method.name)
        } as MediaServiceRepository

    private fun noopUserDataRepo(): UserDataRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(UserDataRepository::class.java),
        ) { _, _, _ ->
            Unit
        } as UserDataRepository

    private val previousSettings = DomainRuntime.settingsProvider

    @Before
    fun setUp() {
        DomainRuntime.settingsProvider = { InMemorySettingsStore() }
        MediaServiceRepository.resetForTesting(unusedRepo())
    }

    @After
    fun tearDown() {
        PlaybackQueue.instance.isOffline = false
        MediaServiceRepository.resetForTesting()
        DomainRuntime.settingsProvider = previousSettings
    }

    @Test
    fun `toggling global Music Removal on mid-playback enables it without frozen channelOptOut`() =
        runBlocking {
            val accessControl = AccessControl(InMemoryAccessControlStorage())
            accessControl.apply(PolicyChange.SetMusicRemoval(false), approve)

            withOfflineLayer(accessControl, videoId = "v1") { layer ->
                layer.play(
                    PlayRequest(
                        videoId = "v1",
                        ownerChannelId = "UC_GLOBAL_TOGGLE",
                        preferOffline = true,
                    ),
                )
                awaitCurrentItem(layer, "v1")

                assertFalse(layer.player.musicRemoval)
                assertFalse(
                    "channelOptOut must not freeze global Music Removal off",
                    layer.player.currentItem!!.channelOptOut,
                )

                accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)

                assertTrue(layer.player.musicRemoval)
                assertFalse(layer.player.currentItem!!.channelOptOut)
            }
        }

    @Test
    fun `toggling Channel Opt-Out off mid-playback enables Music Removal`() = runBlocking {
        val channelId = "UC_OPT_OUT_CHANNEL"
        val accessControl = AccessControl(InMemoryAccessControlStorage())
        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        accessControl.apply(
            PolicyChange.SetChannelMusicRemoval(channelId, enabled = false),
            approve,
        )

        withOfflineLayer(accessControl, videoId = "v2", uploaderUrl = "/channel/$channelId") { layer
            ->
            layer.play(
                PlayRequest(
                    videoId = "v2",
                    ownerChannelId = channelId,
                    preferOffline = true,
                ),
            )
            awaitCurrentItem(layer, "v2")

            assertFalse(layer.player.musicRemoval)
            assertFalse(
                "channelOptOut must not freeze per-channel opt-out on the item",
                layer.player.currentItem!!.channelOptOut,
            )

            accessControl.apply(
                PolicyChange.SetChannelMusicRemoval(channelId, enabled = true),
                approve,
            )

            assertTrue(layer.player.musicRemoval)
            assertFalse(layer.player.currentItem!!.channelOptOut)
        }
    }

    @Test
    fun `a channel only named by the request doesn't turn Music Removal off`() = runBlocking {
        val accessControl = AccessControl(InMemoryAccessControlStorage())
        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        accessControl.apply(PolicyChange.SetChannelMusicRemoval("UC_GUESS", false), approve)

        withOfflineLayer(accessControl, videoId = "v3") { layer ->
            layer.play(PlayRequest("v3", ownerChannelId = "UC_GUESS", preferOffline = true))
            awaitCurrentItem(layer, "v3")

            assertTrue(layer.player.musicRemoval)
        }
    }

    private suspend fun withOfflineLayer(
        accessControl: AccessControl,
        videoId: String,
        uploaderUrl: String? = null,
        block: suspend (DesktopPlayerLayer) -> Unit,
    ) {
        val tempDir = Files.createTempDirectory("tubik-mr-toggle-test").toFile()
        val dispatcher = UnconfinedTestDispatcher()
        val layerScope = CoroutineScope(SupervisorJob() + dispatcher)
        var layer: DesktopPlayerLayer? = null
        try {
            val wav = File(tempDir, "clip.wav").apply { writeBytes(silentWavBytes()) }
            val download = testAudioDownload(videoId, wav, uploaderUrl)
            layer =
                DesktopPlayerLayer(
                    scope = layerScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = accessControl,
                    io = dispatcher,
                    findDownload = { download },
                    userData = { noopUserDataRepo() },
                )
            block(layer)
        } finally {
            layer?.close()
            layer?.dispose()
            layerScope.cancel()
            tempDir.deleteRecursively()
        }
    }

    private suspend fun awaitCurrentItem(layer: DesktopPlayerLayer, expectedId: String) {
        withTimeout(5_000L) {
            while (layer.player.currentItem?.id != expectedId) {
                delay(10L)
            }
        }
        assertNotNull(layer.player.currentItem)
    }

    private fun testAudioDownload(videoId: String, wav: File, uploaderUrl: String?) =
        DownloadWithItems(
            download =
                Download(
                    videoId = videoId,
                    uploaderUrl = uploaderUrl,
                    title = "Test Video",
                    uploader = "Test Channel",
                    duration = 10L,
                ),
            downloadItems =
                listOf(
                    DownloadItem(
                        id = 1,
                        type = FileType.AUDIO,
                        videoId = videoId,
                        fileName = wav.name,
                        path = wav.absolutePath,
                        downloadSize = wav.length(),
                    ),
                ),
        )

    private fun silentWavBytes(): ByteArray {
        val dataBytes = 4_800 * 2 * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(2)
        buf.putInt(48_000)
        buf.putInt(48_000 * 4)
        buf.putShort(4)
        buf.putShort(16)
        buf.put("data".toByteArray())
        buf.putInt(dataBytes)
        return buf.array()
    }
}
