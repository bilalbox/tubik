package com.github.libretube.desktop.player

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.desktop.DesktopOutside
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, InternalComposeUiApi::class)
class DesktopWatchStateTest {
    @Before
    fun setUp() {
        // DesktopPlayerLayer constructs PlaybackStreamResolver, which needs a repository.
        val unused =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, method, _ ->
                error(method.name)
            } as MediaServiceRepository
        MediaServiceRepository.resetForTesting(unused)
    }

    @After
    fun tearDown() {
        MediaServiceRepository.resetForTesting()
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
}
