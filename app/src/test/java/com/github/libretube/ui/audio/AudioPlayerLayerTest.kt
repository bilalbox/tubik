package com.github.libretube.ui.audio

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import coil3.ImageLoader
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.NoInternetActivity
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.sheets.PlayerSheetPresenter
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class AudioPlayerLayerTest {
    private class FakeConnection(val isOffline: Boolean) : AudioConnection {
        val events = mutableListOf<String>()
        val listeners = mutableListOf<Player.Listener>()
        var isPlaying = false
        override val player =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(Player::class.java),
            ) { _, call, args ->
                when (call.name) {
                    "addListener" -> listeners.add(args[0] as Player.Listener).let {}
                    "removeListener" -> listeners.remove(args[0] as Player.Listener).let {}
                    "getMediaMetadata" ->
                        MediaMetadata.Builder().setTitle("Title").setComposer("UC1").build()
                    "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                    "isPlaying" -> isPlaying
                    "getPlaybackState" -> Player.STATE_READY
                    "getDuration" -> DURATION
                    "getCurrentPosition" -> 1000L
                    "getPlayerError" -> null
                    "play",
                    "pause" -> events.add(call.name).let {}
                    else -> error("unexpected ${call.name}")
                }
            } as Player

        override fun play(videoId: String) {
            events += "play $videoId"
        }

        override fun enableVideo() {
            events += "video"
        }

        override fun stopService() {
            events += "stop"
        }

        override fun release() {
            events += "release"
        }

        override fun sheets(
            activity: BaseActivity,
            owner: LifecycleOwner,
        ): PlayerSheetPresenter? {
            events += "sheets"
            owners += owner
            return null
        }

        val owners = mutableListOf<LifecycleOwner>()
    }

    @get:Rule val compose = createEmptyComposeRule()

    private val previousDatabase = DomainRuntime.databaseProvider
    private val previousSettings = DomainRuntime.settingsProvider
    private val context = RuntimeEnvironment.getApplication()
    private val connections = mutableListOf<FakeConnection>()

    /** Connections that aren't there yet. */
    private val pending = mutableListOf<() -> Unit>()
    private var connectsAtOnce = true
    private lateinit var controller: ActivityController<out AbstractPlayerHostActivity>
    private val activity
        get() = controller.get()

    private val layer
        get() = activity.audioPlayer

    private val position
        get() = layer.session.position

    private val isMiniPlayerVisible
        get() = ViewModelProvider(activity)[CommonPlayerViewModel::class.java].isMiniPlayerVisible

    private val back
        get() = activity.onBackPressedDispatcher

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        TubikCoreBootstrap.initialize(context)
        ImageHelper.imageLoader = ImageLoader(context)
        DomainRuntime.databaseProvider = { error("no database in this test") }
        DomainRuntime.settingsProvider = { PreferenceHelper.settingsStore }
        PreferenceHelper.putBoolean(PreferenceKeys.SEARCH_HISTORY_TOGGLE, false)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val internet = ShadowNetworkCapabilities.newInstance()
        shadowOf(internet).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, internet)
        AudioSession.connector = { _, isOffline, onConnected ->
            val connect: () -> Unit = {
                onConnected(FakeConnection(isOffline).also { connections += it })
            }
            if (connectsAtOnce) connect() else pending += connect
        }
        controller = Robolectric.buildActivity(MainActivity::class.java, Intent()).setup()
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        // all tests of the process share it
        PlaybackSession.instance.run { state.value.sessionToken?.let(::clearTrack) }
        AudioSession.connector = ::connectToService
        DomainRuntime.databaseProvider = previousDatabase
        DomainRuntime.settingsProvider = previousSettings
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    private fun open(isOffline: Boolean = false, isMini: Boolean = false) {
        NavigationHelper.openAudioPlayer(activity, isOffline, isMini)
        compose.waitForIdle()
    }

    private fun pressBack() {
        back.onBackPressed()
        compose.waitForIdle()
    }

    @Test
    fun `the player opens in the size that was asked for`() {
        assertFalse(layer.isOpen)
        open(isMini = true)
        assertTrue(position.isMini && isMiniPlayerVisible.value == true)
        compose.onNodeWithContentDescription("Minimize").assertDoesNotExist()
        open()
        assertFalse(position.isMini || isMiniPlayerVisible.value == true)
        compose.onNodeWithContentDescription("Minimize").performClick()
        compose.waitForIdle()
        assertTrue(position.isMini && isMiniPlayerVisible.value == true)
    }

    @Test
    fun `the mini player leaves Back to the screens, and leaving the app to Android`() {
        open(isMini = true)
        assertFalse(back.hasEnabledCallbacks())
        position.maximize()
        compose.waitForIdle()
        assertTrue(back.hasEnabledCallbacks())
        pressBack()
        assertTrue(position.isMini)
        assertFalse(back.hasEnabledCallbacks() || activity.isFinishing)
    }

    @Test
    fun `Back closes one thing after the other`() {
        activity.browse.open(Destination.Library)
        activity.browse.openSearch()
        open()
        assertFalse(activity.browse.search.isFocused)
        activity.browse.search.isFocused = true
        pressBack()
        assertTrue(position.isMini && activity.browse.search.isFocused)
        pressBack()
        assertFalse(activity.browse.search.isFocused)
        pressBack()
        assertEquals(Destination.Library, activity.browse.navigator.current.destination)
        pressBack()
        assertFalse(back.hasEnabledCallbacks())
        assertTrue(layer.isOpen)
    }

    @Test
    fun `the predictive Back gesture moves the player and can be cancelled`() {
        open()
        val event = BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_LEFT)
        back.dispatchOnBackStarted(event)
        back.dispatchOnBackProgressed(event)
        compose.waitForIdle()
        assertEquals(0.4f, position.progress)
        back.dispatchOnBackCancelled()
        compose.waitForIdle()
        assertEquals(0f, position.progress)
        assertTrue(back.hasEnabledCallbacks())
    }

    @Test
    fun `closing the player stops what is played`() {
        open(isMini = true)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        assertFalse(layer.isOpen)
        assertEquals(listOf("stop", "release"), connections.single().events)
        assertTrue(connections.single().listeners.isEmpty())
        assertEquals(false, isMiniPlayerVisible.value)
        assertNull(layer.session.connection)
    }

    @Test
    fun `recreating the activity neither stops nor reconnects it`() {
        open(isMini = true)
        controller.recreate()
        compose.waitForIdle()
        assertTrue(layer.isOpen && position.isMini)
        assertEquals(emptyList<String>(), connections.single().events)
        assertEquals(1, connections.single().listeners.size)
    }

    @Test
    fun `it is opened again after the app was killed`() {
        open(isOffline = true, isMini = false)
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved)
        controller = Robolectric.buildActivity(MainActivity::class.java).create(saved)
        assertTrue(layer.isOpen && layer.isOffline)
        assertFalse(position.isMini)
        assertTrue(connections.last().isOffline)
    }

    @Test
    fun `leaving the app lets it play on`() {
        open()
        controller.pause().stop().destroy()
        assertEquals(listOf("release"), connections.single().events)
    }

    @Test
    fun `there is only one player after switching`() {
        open()
        open(isOffline = true)
        assertEquals(listOf("release"), connections.first().events)
        assertEquals(1, connections.last().listeners.size)
        layer.close(stopsService = false)
        assertEquals(listOf("release"), connections.last().events)
    }

    @Test
    fun `another video is played by the player that is open`() {
        open(isMini = true)
        val audio = PlayerData(videoId = "other")
        NavigationHelper.navigateVideo(activity, audio, audioOnlyPlayerRequested = true)
        compose.waitForIdle()
        assertEquals(listOf("play other"), connections.single().events)
        assertFalse(position.isMini)
    }

    @Test
    fun `a connection that comes too late is given back, and stopped if the user closed it`() {
        connectsAtOnce = false
        open()
        layer.close(stopsService = true)
        pending.removeFirst()()
        assertEquals(listOf("stop", "release"), connections.last().events)
        open()
        layer.close(stopsService = false)
        pending.removeFirst()()
        assertEquals(listOf("release"), connections.last().events)
        assertNull(layer.session.connection)
    }

    @Test
    fun `a channel is shown in front of the player`() {
        open()
        NavigationHelper.navigateChannel(activity, "UC1")
        compose.waitForIdle()
        assertTrue(position.isMini)
        assertEquals(Destination.Channel("UC1"), activity.browse.navigator.current.destination)
    }

    @Test
    fun `sheets end with the player they are for`() {
        open()
        val sheets = AudioSheets(activity)
        val first = connections.single()
        sheets.open(first, PlayerSheet.QUEUE)
        val owner = first.owners.single()
        assertTrue(
            owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED),
        )
        val second = FakeConnection(false)
        sheets.open(second, PlayerSheet.QUEUE)
        assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, owner.lifecycle.currentState)
        sheets.close()
        assertEquals(
            androidx.lifecycle.Lifecycle.State.DESTROYED,
            second.owners.single().lifecycle.currentState,
        )
    }

    @Test
    fun `the notification opens the player that is there`() {
        open(isMini = true)
        val intent =
            Intent().putExtra(IntentData.maximizePlayer, true).putExtra(IntentData.audioOnly, true)
        @Suppress("UNCHECKED_CAST")
        (controller as ActivityController<MainActivity>).newIntent(intent)
        compose.waitForIdle()
        assertFalse(position.isMini)
        assertEquals(1, connections.size)
    }

    @Test
    fun `without internet the notification opens the offline player`() {
        val offline = Robolectric.buildActivity(NoInternetActivity::class.java).setup()
        controller = offline
        offline.newIntent(Intent().putExtra(IntentData.maximizePlayer, true))
        compose.waitForIdle()
        assertTrue(layer.isOpen && layer.isOffline)
        assertTrue(connections.single().isOffline)
        pressBack()
        assertTrue(position.isMini)
        assertFalse(back.hasEnabledCallbacks())
    }

    @Test
    fun `an Overload Mute is told by the full and by the mini player`() {
        PreferenceHelper.putBoolean(PreferenceKeys.MUSIC_REMOVAL_ENABLED, true)
        val playback = PlaybackSession.instance
        val token = playback.nextSessionToken()
        playback.bindTrack(token, "video")
        open()
        val notice = "Audio muted: device is too slow for Music Removal"
        compose.onNodeWithText(notice).assertDoesNotExist()
        playback.setOverloadMuted(token, true)
        assertTrue(playback.state.value.isOverloadMuted)
        compose.waitForIdle()
        compose.onNodeWithText(notice).assertExists()
        position.minimize()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(notice).assertExists()
        // it outlives what is played
        layer.close(stopsService = false)
        open(isMini = true)
        compose.onNodeWithContentDescription(notice).assertExists()
        playback.clearTrack(token)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(notice).assertDoesNotExist()
    }

    @Test
    fun `nothing is kept up to date that can't be seen`() {
        open()
        connections.single().isPlaying = true
        connections.single().listeners.single().onIsPlayingChanged(true)
        assertTrue(layer.session.isActive)
        controller.pause().stop()
        assertFalse(layer.session.isActive)
        controller.start().resume()
        assertTrue(layer.session.isActive)
        assertEquals(DURATION, layer.session.audio.state.durationMillis)
        controller.pause().stop()
    }

    companion object {
        private const val DURATION = 60_000L

        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }

    @Test
    fun `the chapters are over the player, and Back or the mini player close them`() {
        open()
        layer.chapters.toggle()
        compose.waitForIdle()
        assertTrue(layer.chapters.isOpen)
        compose.onNodeWithText("Chapters").assertExists()
        // over the artwork, below which the controls stay usable
        val panel =
            compose
                .onNode(
                    SemanticsMatcher("a panel") { node ->
                        node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any {
                            it.label == "Close"
                        }
                    },
                )
                .fetchSemanticsNode()
                .boundsInRoot
        val queue = compose.onNodeWithContentDescription("Queue").fetchSemanticsNode().boundsInRoot
        assertTrue("${panel.bottom} above ${queue.top}", panel.bottom <= queue.top)
        pressBack()
        assertFalse(layer.chapters.isOpen || position.isMini)
        layer.chapters.toggle()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Minimize").performClick()
        compose.waitForIdle()
        assertFalse(layer.chapters.isOpen)
        assertTrue(position.isMini)
    }
}
