package com.github.libretube.desktop.player

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.constants.PreferenceKeys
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
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException

@OptIn(ExperimentalCoroutinesApi::class, InternalComposeUiApi::class)
class DesktopWatchStateTest {
    private fun unusedRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, _ ->
            error(method.name)
        } as MediaServiceRepository

    private val previousSettings = DomainRuntime.settingsProvider

    @Before
    fun setUp() {
        DomainRuntime.settingsProvider = { InMemorySettingsStore() }
        // DesktopPlayerLayer constructs PlaybackStreamResolver, which needs a repository.
        MediaServiceRepository.resetForTesting(unusedRepo())
    }

    @After
    fun tearDown() {
        PlaybackQueue.instance.isOffline = false
        MediaServiceRepository.resetForTesting()
        DomainRuntime.settingsProvider = previousSettings
    }

    @Test
    fun `theater minimize and maximize are no-ops while closed and toggle when open`() =
        runTest(UnconfinedTestDispatcher()) {
            val pendingDownload = CompletableDeferred<DownloadWithItems?>()
            val layer =
                DesktopPlayerLayer(
                    scope = backgroundScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { pendingDownload.await() },
                )
            layer.toggleTheater()
            layer.minimize()
            assertFalse(layer.isTheater)
            assertFalse(layer.isOpen)

            layer.play(PlayRequest("v1", preferOffline = true))
            assertTrue(layer.isOpen)
            assertFalse(layer.position.isMini)

            layer.toggleTheater()
            assertTrue(layer.isTheater)

            layer.minimize()
            assertTrue(layer.position.isMini)

            layer.maximize()
            assertFalse(layer.position.isMini)

            layer.close()
            assertFalse(layer.isOpen)
            assertFalse(layer.isTheater)
            pendingDownload.cancel()
            layer.dispose()
        }

    @Test
    fun `parses desktop playback shortcuts including J K L T F11 and digits`() {
        fun keyDown(key: Key) = KeyEvent(key = key, type = KeyEventType.KeyDown)
        assertEquals(PlayerShortcut.SeekBack, DesktopPlayerShortcuts.parse(keyDown(Key.J)))
        assertEquals(PlayerShortcut.TogglePlay, DesktopPlayerShortcuts.parse(keyDown(Key.K)))
        assertEquals(PlayerShortcut.SeekForward, DesktopPlayerShortcuts.parse(keyDown(Key.L)))
        assertEquals(PlayerShortcut.ToggleTheater, DesktopPlayerShortcuts.parse(keyDown(Key.T)))
        assertEquals(
            PlayerShortcut.ToggleFullscreen,
            DesktopPlayerShortcuts.parse(keyDown(Key.F11)),
        )
        assertEquals(PlayerShortcut.SeekPercent(5), DesktopPlayerShortcuts.parse(keyDown(Key.Five)))
    }

    @Test
    fun `scheduled live stream extraction error notifies and closes without crashing`() =
        runTest(UnconfinedTestDispatcher()) {
            val failingRepo =
                object : MediaServiceRepository by unusedRepo() {
                    override suspend fun getStreams(videoId: String): Streams =
                        throw ContentNotAvailableException("Got error: \"LIVE_STREAM_OFFLINE\"")
                }
            MediaServiceRepository.resetForTesting(failingRepo)

            val notices = mutableListOf<String>()
            val layer =
                DesktopPlayerLayer(
                    scope = backgroundScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside(notices::add),
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { null },
                )

            layer.play(PlayRequest("live1"))
            assertFalse(layer.isOpen)
            assertTrue("notices=$notices", notices.any { it.contains("LIVE_STREAM_OFFLINE") })
            layer.dispose()
        }

    @Test
    fun `playing a resolved item records watch history when enabled`() = runBlocking {
        val tempDir = Files.createTempDirectory("tubik-watch-history-test").toFile()
        val dispatcher = UnconfinedTestDispatcher()
        val layerScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val wav = File(tempDir, "clip.wav").apply { writeBytes(silentWavBytes()) }
            val download = testAudioDownload("v1", wav)
            val added = CopyOnWriteArrayList<WatchHistoryEntry>()
            val recorded = CompletableDeferred<Unit>()
            val fakeUserData = recordingUserDataRepo(added, recorded)
            val settings =
                InMemorySettingsStore().apply {
                    putBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)
                }
            val layer =
                DesktopPlayerLayer(
                    scope = layerScope,
                    settings = settings,
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = dispatcher,
                    findDownload = { download },
                    userData = { fakeUserData },
                )

            layer.play(PlayRequest("v1", preferOffline = true, timestampSeconds = 2L))
            withTimeout(5_000L) { recorded.await() }
            assertEquals(listOf("v1"), added.map { it.metadata.videoId })
            assertEquals(2_000L, added.single().metadata.positionMillis)
            layer.close()
            layer.dispose()
        } finally {
            layerScope.cancel()
            tempDir.deleteRecursively()
        }
    }

    private fun testAudioDownload(videoId: String, wav: File) =
        DownloadWithItems(
            download =
                Download(
                    videoId = videoId,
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

    private fun recordingUserDataRepo(
        added: MutableList<WatchHistoryEntry>,
        recorded: CompletableDeferred<Unit>,
    ): UserDataRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(UserDataRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addToWatchHistory" -> {
                    added += args!![0] as WatchHistoryEntry
                    recorded.complete(Unit)
                    Unit
                }
                "updateWatchHistoryEntry" -> Unit
                else -> error(method.name)
            }
        } as UserDataRepository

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
