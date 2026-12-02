package com.github.libretube.desktop.player

import com.github.libretube.player.PlaybackSession
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlaybackControllerTest {
    private val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
    private val accessControl = AccessControl(InMemoryAccessControlStorage())
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private var storedSpeed = 1f
    private val played = mutableListOf<String>()
    private val session =
        PlaybackSession(
            isMusicRemovalEnabledForChannel = accessControl::isMusicRemovalEnabledForChannel,
            musicRemovalRevision = accessControl.musicRemovalRevision,
            readPreferredSpeed = { storedSpeed },
            writePreferredSpeed = { storedSpeed = it },
        )
    private lateinit var player: DesktopPlayer
    private lateinit var controller: DesktopPlaybackController
    private lateinit var clip: File

    @Before
    fun setUp() {
        clip =
            File(
                checkNotNull(javaClass.classLoader!!.getResource("media/sync-test.mp4")).toURI(),
            )
        player =
            DesktopPlayer(
                engineFactory = { null },
                sink = PauseableSink(ClockOnlySink()),
            )
        controller = DesktopPlaybackController(scope, player, session) { id -> played += id }
    }

    @After
    fun tearDown() {
        player.close()
        scope.cancel()
    }

    @Test
    fun `Preferred Speed is capped at 1_5x while Music Removal is on`() {
        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        controller.choosePreferredSpeed(3f)
        assertEquals(1.5f, player.effectiveSpeed, 1e-4f)
        assertEquals(1.5f, controller.speed.effective, 1e-4f)
        assertEquals(3f, storedSpeed)
    }

    @Test
    fun `seek and play forward to the player`() {
        player.play(DesktopMediaItem.local(clip, durationMs = 2_000), startMs = 0)
        Thread.sleep(200)
        controller.seekTo(500)
        assertTrue(player.positionMs in 0..2_000)
        controller.play("abc")
        assertEquals(listOf("abc"), played)
        player.stop()
    }
}
