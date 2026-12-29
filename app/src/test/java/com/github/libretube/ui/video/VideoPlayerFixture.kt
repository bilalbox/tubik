package com.github.libretube.ui.video

import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import coil3.ImageLoader
import com.github.libretube.TubikCoreBootstrap
import com.github.libretube.api.obj.Streams
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.player.WithoutNativeLibrary
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.audio.AudioConnection
import com.github.libretube.ui.audio.AudioSession
import com.github.libretube.ui.audio.connectToService as connectToAudio
import com.github.libretube.ui.models.CommonPlayerViewModel
import java.time.Duration
import org.junit.After
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowNetworkCapabilities

/** A video player in the real activity, with a service that plays nothing. */
abstract class VideoPlayerFixture {
    @get:Rule val compose = createEmptyComposeRule()

    internal val previousDatabase = DomainRuntime.databaseProvider
    internal val previousSettings = DomainRuntime.settingsProvider
    private val previousFindDownload = VideoConnecting.findDownload
    internal val context = RuntimeEnvironment.getApplication()
    internal val connections = mutableListOf<FakeVideo>()
    internal val audioConnections = mutableListOf<Boolean>()
    internal val pending = mutableListOf<() -> Unit>()
    internal var connectsAtOnce = true
    internal lateinit var controller: ActivityController<out AbstractPlayerHostActivity>
    internal val activity
        get() = controller.get()

    internal val layer
        get() = activity.videoPlayer

    internal val position
        get() = layer.session.position

    internal val view
        get() = checkNotNull(layer.screen).view

    internal val video
        get() = connections.last()

    internal val back
        get() = activity.onBackPressedDispatcher

    internal val isMini
        get() =
            androidx.lifecycle
                .ViewModelProvider(activity)[CommonPlayerViewModel::class.java]
                .isMiniPlayerVisible
                .value == true

    internal val streams =
        Streams(
            title = "Title",
            description = "",
            uploadTimestamp = null,
            uploader = "Channel",
            uploaderUrl = "/channel/UC1",
            uploaderVerified = false,
            duration = 60,
            thumbnailUrl = "",
            category = "",
        )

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
        VideoSession.connector = { _, request, onConnected ->
            val connect: () -> Unit = {
                onConnected(FakeVideo(request).also { connections += it })
            }
            if (connectsAtOnce) connect() else pending += connect
        }
        AudioSession.connector = { _, isOffline, _: (AudioConnection) -> Unit ->
            audioConnections += isOffline
        }
        controller = Robolectric.buildActivity(MainActivity::class.java, Intent()).setup()
        settle()
    }

    @After
    fun tearDown() {
        if (layer.isOpen) layer.close(stopsService = false)
        settle()
        PlaybackQueue.instance.clear()
        VideoSession.connector = ::connectToService
        VideoConnecting.findDownload = previousFindDownload
        AudioSession.connector = ::connectToAudio
        DomainRuntime.databaseProvider = previousDatabase
        DomainRuntime.settingsProvider = previousSettings
        PreferenceHelper.settingsStore.clear()
        PreferenceHelper.authStore.clear()
    }

    internal fun settle() {
        compose.mainClock.advanceTimeBy(1000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        // otherwise that waits for seconds, until something can be seen again
        val isSeen = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (isSeen) compose.waitForIdle()
    }

    internal fun open(data: PlayerData = PlayerData("one"), alreadyStarted: Boolean = true) {
        NavigationHelper.openVideoPlayer(activity, data, alreadyStarted)
        settle()
        if (connections.isNotEmpty()) video.load(streams)
        settle()
    }

    internal fun pressBack() {
        back.onBackPressed()
        settle()
    }

    internal fun setPictureInPicture(isIn: Boolean) {
        activity.onPictureInPictureModeChanged(isIn, activity.resources.configuration)
        settle()
    }

    internal fun rotate(orientation: Int) {
        val configuration = Configuration(activity.resources.configuration)
        configuration.orientation = orientation
        controller.configurationChange(configuration)
        settle()
    }

    companion object {
        @ClassRule @JvmField val withoutNativeLibrary = WithoutNativeLibrary()
    }
}
