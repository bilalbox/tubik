package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.desktop.DesktopOutside
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.FileType
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlayerLayerPlayLifecycleTest {
    private val clip by lazy {
        File(checkNotNull(javaClass.classLoader!!.getResource("media/sync-test.mp4")).toURI())
    }

    private fun unusedRepo(): MediaServiceRepository =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, _ ->
            error(method.name)
        } as MediaServiceRepository

    private fun offlineDownload(id: String): DownloadWithItems =
        DownloadWithItems(
            download = Download(videoId = id, title = "Clip $id", duration = 3L),
            downloadItems =
                listOf(
                    DownloadItem(
                        id = 1,
                        videoId = id,
                        type = FileType.AUDIO,
                        fileName = clip.name,
                        path = clip.absolutePath,
                    ),
                ),
        )

    private val previousSettings = DomainRuntime.settingsProvider

    @Before
    fun setUp() {
        val settings = InMemorySettingsStore()
        DomainRuntime.settingsProvider = { settings }
        MediaServiceRepository.resetForTesting(unusedRepo())
    }

    @After
    fun tearDown() {
        DomainRuntime.settingsProvider = previousSettings
        MediaServiceRepository.resetForTesting()
    }

    @Test
    fun `rapid double play cancels first in-flight resolve`() =
        runTest(UnconfinedTestDispatcher()) {
            val firstCancelled = AtomicBoolean(false)
            val firstGate = CompletableDeferred<DownloadWithItems?>()
            val layer =
                DesktopPlayerLayer(
                    scope = backgroundScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { id ->
                        if (id == "first") {
                            try {
                                firstGate.await()
                            } catch (e: CancellationException) {
                                firstCancelled.set(true)
                                throw e
                            }
                        } else {
                            offlineDownload(id)
                        }
                    },
                )
            try {
                layer.play(PlayRequest("first", preferOffline = true))
                layer.play(PlayRequest("second", preferOffline = true))
                assertTrue("first play job must be cancelled", firstCancelled.get())
                waitUntil { layer.player.currentItem?.id == "second" }
                assertEquals("second", layer.player.currentItem?.id)
            } finally {
                firstGate.cancel()
                layer.dispose()
            }
        }

    @Test
    fun `close during in-flight play prevents playback from starting`() =
        runTest(UnconfinedTestDispatcher()) {
            val resolveCancelled = AtomicBoolean(false)
            val gate = CompletableDeferred<DownloadWithItems?>()
            val layer =
                DesktopPlayerLayer(
                    scope = backgroundScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = {
                        try {
                            gate.await()
                        } catch (e: CancellationException) {
                            resolveCancelled.set(true)
                            throw e
                        }
                    },
                )
            try {
                layer.play(PlayRequest("closing-item", preferOffline = true))
                assertTrue(layer.isOpen)
                layer.close()
                assertTrue("in-flight play must be cancelled on close", resolveCancelled.get())
                assertFalse(layer.isOpen)
                assertNull(layer.player.currentItem)
            } finally {
                gate.cancel()
                layer.dispose()
            }
        }

    @Test
    fun `seek while the next video loads is dropped`() =
        runTest(UnconfinedTestDispatcher()) {
            val secondGate = CompletableDeferred<DownloadWithItems?>()
            val layer =
                DesktopPlayerLayer(
                    scope = backgroundScope,
                    settings = InMemorySettingsStore(),
                    outside = DesktopOutside {},
                    images = null,
                    accessControl = AccessControl(InMemoryAccessControlStorage()),
                    io = UnconfinedTestDispatcher(testScheduler),
                    findDownload = { id ->
                        if (id == "second") secondGate.await() else offlineDownload(id)
                    },
                )
            try {
                layer.play(PlayRequest("first", preferOffline = true))
                waitUntil { layer.player.currentItem?.id == "first" }
                layer.play(PlayRequest("second", preferOffline = true))

                // the controls still show "first"; a click on its time bar must not seek anything
                layer.seekAsync(2_500L)
                waitUntil(timeoutMs = 200L) { false }

                assertEquals("first", layer.player.currentItem?.id)
                assertTrue(
                    "seek leaked while loading: ${layer.player.positionMs}",
                    layer.player.positionMs < 2_000L,
                )
            } finally {
                secondGate.cancel()
                layer.dispose()
            }
        }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
    }
}
