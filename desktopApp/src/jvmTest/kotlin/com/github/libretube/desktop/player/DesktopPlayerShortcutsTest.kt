package com.github.libretube.desktop.player

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.WatchProgress
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlayerShortcutsTest {
    private val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
    private val accessControl = AccessControl(InMemoryAccessControlStorage())
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private var storedSpeed = 1f
    private val session =
        PlaybackSession(
            isMusicRemovalEnabledForChannel = accessControl::isMusicRemovalEnabledForChannel,
            musicRemovalRevision = accessControl.musicRemovalRevision,
            readPreferredSpeed = { storedSpeed },
            writePreferredSpeed = { storedSpeed = it },
        )
    private lateinit var player: DesktopPlayer
    private lateinit var coordinator: DesktopPlaybackCoordinator

    @Before
    fun setUp() {
        player = DesktopPlayer(engineFactory = { null }, output = ClockOnlySink())
        val repo =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, method, _ ->
                error(method.name)
            } as MediaServiceRepository
        coordinator =
            DesktopPlaybackCoordinator(
                scope = scope,
                engine = player,
                session = session,
                itemResolver = DesktopItemResolver(PlaybackStreamResolver(repo), { null }),
                preferences = DesktopPlaybackSettings(InMemorySettingsStore()),
                watchProgress =
                    WatchProgress(
                        scope,
                        ::InMemorySettingsStore,
                        UnconfinedTestDispatcher(),
                    ) {
                        error("unused")
                    },
            )
    }

    @After
    fun tearDown() {
        coordinator.dispose()
        scope.cancel()
    }

    @Test
    fun `stepped speed through shortcut path stays at 1_5x while Music Removal is on`() {
        assertEquals(1.25f, DesktopPlayerShortcuts.steppedSpeed(1f, up = true, removesMusic = true))
        assertEquals(
            1.5f,
            DesktopPlayerShortcuts.steppedSpeed(1.5f, up = true, removesMusic = true),
        )
        assertEquals(
            1.75f,
            DesktopPlayerShortcuts.steppedSpeed(1.5f, up = true, removesMusic = false),
        )

        accessControl.apply(PolicyChange.SetMusicRemoval(true), approve)
        session.setPreferredSpeed(1.5f)
        val next =
            DesktopPlayerShortcuts.steppedSpeed(
                session.state.value.preferredSpeed,
                up = true,
                removesMusic = true,
            )
        coordinator.choosePreferredSpeed(next)
        assertEquals(1.5f, player.effectiveSpeed, 1e-4f)
        assertEquals(1.5f, storedSpeed)
    }

    @Test
    fun `volume steps and mute stay in unit range`() {
        player.setVolume(0.98f)
        player.setVolume(player.volume + DesktopPlayerShortcuts.VolumeStep)
        assertEquals(1f, player.volume, 1e-4f)
        player.setVolume(0.02f)
        player.setVolume(player.volume - DesktopPlayerShortcuts.VolumeStep)
        assertEquals(0f, player.volume, 1e-4f)
        player.toggleUserMute()
        assertTrue(player.userMuted)
        player.setVolume(0.5f)
        assertFalse(player.userMuted)
    }
}
