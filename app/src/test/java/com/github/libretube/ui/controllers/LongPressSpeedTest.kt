package com.github.libretube.ui.controllers

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.ClassRule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LongPressSpeedTest {
    companion object {
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }

    private var played = PlaybackParameters(1f, 0.5f)
    private val player =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, call, args
            ->
            when (call.name) {
                "getPlaybackParameters" -> played
                "setPlaybackParameters" -> {
                    played = args[0] as PlaybackParameters
                    null
                }
                else -> error("unexpected ${call.name}")
            }
        } as Player

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    private fun longPress(musicRemoval: Boolean, maximum: Float = 4f): LongPressSpeed {
        val access = AccessControl(InMemoryAccessControlStorage(musicRemovalEnabled = musicRemoval))
        var preferred = 1f
        val session =
            PlaybackSession(
                access::isMusicRemovalEnabledForChannel,
                access.musicRemovalRevision,
                { preferred },
                { preferred = it },
            )
        return LongPressSpeed(session, maximum)
    }

    @Test
    fun `Music Removal limits the speed of a long press`() {
        val speed = longPress(musicRemoval = true)
        speed.change(player, isFast = true)
        assertEquals(PlaybackParameters(1.5f, 0.5f), played)
        speed.change(player, isFast = false)
        assertEquals(PlaybackParameters(1f, 0.5f), played)
    }

    @Test
    fun `without Music Removal a long press is faster and ends with the old speed`() {
        val speed = longPress(musicRemoval = false)
        speed.change(player, isFast = true)
        assertEquals(true, played.speed > 1.5f)
        speed.change(player, isFast = false)
        assertEquals(PlaybackParameters(1f, 0.5f), played)
    }

    @Test
    fun `the fastest speed stays`() {
        played = PlaybackParameters(4f)
        longPress(musicRemoval = false).change(player, isFast = true)
        assertEquals(PlaybackParameters(4f), played)
    }
}
