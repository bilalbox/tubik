package com.github.libretube.ui.controllers

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.NativeMusicRemovalEngine
import com.github.libretube.player.PlaybackSession
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AppPlaybackControllerTest {
    private val approve = PinPromptAdapter { onVerified, _ -> onVerified() }
    private val accessControl = AccessControl(InMemoryAccessControlStorage())
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val events = mutableListOf<String>()
    private var storedSpeed = 1f
    private var played = PlaybackParameters.DEFAULT
    private val session =
        PlaybackSession(
            isMusicRemovalEnabledForChannel = accessControl::isMusicRemovalEnabledForChannel,
            musicRemovalRevision = accessControl.musicRemovalRevision,
            readPreferredSpeed = { storedSpeed },
            writePreferredSpeed = { storedSpeed = it },
        )
    private val player =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, call, args
            ->
            when (call.name) {
                "getPlaybackParameters" -> played
                "setPlaybackParameters" -> {
                    played = args[0] as PlaybackParameters
                    null
                }
                "seekTo" -> {
                    events += "seek ${args[0]}"
                    null
                }
                else -> error("unexpected ${call.name}")
            }
        } as Player
    private val service =
        object : AppPlaybackController.ServiceCommands {
            override fun skipSilence(skip: Boolean) {
                events += "skip $skip"
            }

            override fun navigate(videoId: String) {
                events += "play $videoId"
            }
        }
    private val controller by lazy { AppPlaybackController(scope, player, session, service) }

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    @After fun tearDown() = scope.cancel()

    private fun removeMusic(isOn: Boolean) =
        accessControl.apply(PolicyChange.SetMusicRemoval(isOn), approve)

    @Test
    fun `the player never gets a speed above the Music Removal limit`() {
        removeMusic(true)
        controller.choosePreferredSpeed(3f)
        assertEquals(1.5f, played.speed)
        assertEquals(1.5f, controller.speed.effective)
        assertEquals(1.5f, controller.speed.max)
        controller.changePitch(4f)
        assertEquals(1.5f, played.speed)
    }

    @Test
    fun `the Preferred Speed is kept and offered again after a Channel Opt-Out`() {
        removeMusic(true)
        session.bindTrack(session.nextSessionToken(), "video", "UC_1")
        controller.choosePreferredSpeed(2f)
        assertEquals(2f, storedSpeed)
        assertEquals(1.5f, controller.speed.effective)
        accessControl.apply(PolicyChange.SetChannelMusicRemoval("UC_1", false), approve)
        assertEquals(2f, controller.speed.effective)
        assertEquals(4f, controller.speed.max)
        controller.changePitch(0f)
        assertEquals(2f, played.speed)
    }

    @Test
    fun `the limit applies at once when Music Removal is turned on`() {
        removeMusic(false)
        controller.choosePreferredSpeed(2f)
        assertEquals(2f, played.speed)
        removeMusic(true)
        assertTrue(controller.speed.removesMusic)
        assertEquals(1.5f, controller.speed.effective)
        controller.changePitch(1f)
        assertEquals(1.5f, played.speed)
    }

    @Test
    fun `changing the speed keeps the pitch`() {
        controller.changePitch(12f)
        controller.choosePreferredSpeed(1.25f)
        assertEquals(PlaybackParameters(1.25f, 2f), played)
        played = PlaybackParameters(1f, 0.5f)
        controller.refresh()
        assertEquals(-12f, controller.pitch)
    }

    @Test
    fun `opening the sheet changes neither the speed nor the Preferred Speed`() {
        removeMusic(true)
        storedSpeed = 2f
        controller.refresh()
        assertEquals(2f, storedSpeed)
        assertEquals(PlaybackParameters.DEFAULT, played)
    }

    @Test
    fun `other changes reach the service`() {
        controller.skipSilence(true)
        controller.seekTo(5000)
        controller.play("id1")
        assertEquals(listOf("skip true", "seek 5000", "play id1"), events)
        assertTrue(PreferenceHelper.getBoolean(PreferenceKeys.SKIP_SILENCE, false))
        assertTrue(controller.skipsSilence)
    }

    companion object {
        private const val NATIVE_DIR = "tubik.dsp.nativeDir"
        private var nativeDir: String? = null

        // A native library can only be loaded by one class loader of a process. If this was that
        // of Robolectric, the tests of Music Removal in the same process couldn't load it.
        // PlaybackSession limits the speed with PlaybackPolicy then.
        @BeforeClass
        @JvmStatic
        fun withoutNativeLibrary() {
            nativeDir = System.clearProperty(NATIVE_DIR)
            assertEquals(1.5f, NativeMusicRemovalEngine.clampPlaybackSpeed(2f, true))
        }

        @AfterClass
        @JvmStatic
        fun restoreNativeLibrary() {
            nativeDir?.let { System.setProperty(NATIVE_DIR, it) }
        }
    }
}
