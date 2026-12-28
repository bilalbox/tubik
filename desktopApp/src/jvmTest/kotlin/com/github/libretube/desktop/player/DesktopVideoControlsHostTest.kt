package com.github.libretube.desktop.player

import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.player.PlayerSheet
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DesktopVideoControlsHostTest {
    private lateinit var player: DesktopPlayer
    private lateinit var clip: File
    private val sheets = mutableListOf<PlayerSheet>()
    private var closed = false
    private var fullscreen = false
    private lateinit var host: DesktopVideoControlsHost

    @Before
    fun setUp() {
        clip =
            File(
                checkNotNull(javaClass.classLoader!!.getResource("media/sync-test.mp4")).toURI(),
            )
        player =
            DesktopPlayer(
                engineFactory = { null },
                output = ClockOnlySink(),
            )
        host =
            DesktopVideoControlsHost(
                player = player,
                callbacks =
                    DesktopControlsCallbacks(
                        onClose = { closed = true },
                        onPlayPrevious = {},
                        onPlayNext = {},
                        onToggleFullscreen = { fullscreen = !fullscreen },
                        onOpenSheet = { sheets += it },
                    ),
                seekMillis = { 5_000L },
            )
    }

    @After
    fun tearDown() {
        player.close()
    }

    @Test
    fun `rewind and forward use the chosen seek step`() {
        val settings = InMemorySettingsStore()
        AppSettings.SeekStep.write(settings, 30f)
        val engine = FakeDesktopPlaybackEngine().apply { positionMs = 60_000L }
        val seeking =
            DesktopVideoControlsHost(
                player = engine,
                callbacks = DesktopControlsCallbacks({}, {}, {}, {}, {}, {}),
                seekMillis = DesktopPlaybackSettings(settings)::seekMillis,
            )

        seeking.run(VideoAction.REWIND)
        seeking.run(VideoAction.FORWARD)

        assertEquals(listOf(30_000L, 60_000L), engine.seeks)
    }

    @Test
    fun `toggle play pause seek and open sheets without Screen Pin`() {
        player.play(DesktopMediaItem.local(clip, durationMs = 2_000))
        Thread.sleep(150)
        assertTrue(player.isPlaying)
        host.run(VideoAction.TOGGLE_PLAYING)
        assertFalse(player.isPlaying)
        host.run(VideoAction.TOGGLE_PLAYING)
        assertTrue(player.isPlaying)
        host.run(VideoAction.REWIND)
        host.run(VideoAction.FORWARD)
        host.run(VideoAction.FULLSCREEN)
        assertTrue(fullscreen)
        host.run(VideoAction.OPTIONS)
        host.run(VideoAction.QUEUE)
        assertEquals(listOf(PlayerSheet.MENU, PlayerSheet.QUEUE), sheets)
        host.run(VideoAction.SCREEN_PIN) // no-op on desktop
        host.run(VideoAction.CLOSE)
        assertTrue(closed)
        runBlocking { assertEquals(null, host.preview(0)) }
        player.stop()
    }
}
