package com.github.libretube.ui.video

import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.core.util.Consumer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.github.libretube.compat.PictureInPictureCompat
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.SkipSegments
import com.github.libretube.extensions.parcelable
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.ui.activities.AbstractPlayerHostActivity

/** The video player of an activity, in front of its screens. */
class VideoPlayerLayer(internal val activity: AbstractPlayerHostActivity) {
    internal val models by lazy { VideoModels(activity) }
    internal val window by lazy { VideoWindow(activity, models.common) }
    internal val connecting = VideoConnecting(this)
    private val back = VideoBack(activity, this)
    internal var screen by mutableStateOf<VideoScreen?>(null)
        private set

    internal val pip by lazy { VideoPip(activity, pipHost) }

    internal val session
        get() = models.session

    val isOpen
        get() = session.opened != null

    val isOffline
        get() = session.isOffline

    /** Whether there is nothing but the video. */
    val fills
        get() = isOpen && (isFullscreen || pip.isIn)

    val isFullscreen
        get() = window.isFullscreen

    /** Call when the activity is created, after its screens were attached: it is above them. */
    fun attach(saved: Bundle?) {
        back.attach()
        activity.addOnConfigurationChangedListener(onConfiguration)
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) = hide()
            },
        )
        val data = saved?.parcelable<PlayerData>(STATE_DATA)
        if (isOpen) {
            // only the activity was recreated
            val wasFullscreen = models.common.isFullscreen.value == true
            show()
            if (session.connection != null) {
                screen?.connect()
                screen?.resume()
            } else {
                connecting.connect(starts = false)
            }
            if (wasFullscreen) enterFullscreen()
        } else if (data != null) {
            open(data.copy(isOffline = saved.getBoolean(STATE_OFFLINE)), alreadyStarted = true)
            session.position.place(saved.getBoolean(STATE_MINI))
        }
    }

    fun save() =
        Bundle().apply {
            if (isOpen) putParcelable(STATE_DATA, session.data)
            putBoolean(STATE_OFFLINE, isOffline)
            putBoolean(STATE_MINI, session.position.isMini)
        }

    /**
     * @param alreadyStarted whether the service already plays it
     * @param checkDownload whether to check for a ready local download before connecting
     */
    fun open(data: PlayerData, alreadyStarted: Boolean, checkDownload: Boolean = true) {
        close(stopsService = true)
        session.open(data)
        models.player.segments.value = SkipSegments(session.videoId)
        models.player.currentCaptionId = null
        show()
        session.position.place(mini = true)
        session.position.maximize()
        val video = data.videoId
        val isDecided = alreadyStarted || isOffline || !checkDownload
        if (isDecided || video == null) connecting.connect(starts = !alreadyStarted)
        else connecting.connectPreferringDownload()
        if (window.fullscreenFor(activity.resources.configuration) == true) enterFullscreen()
    }

    private fun show() {
        val shown = VideoScreen(activity, models, this)
        screen = shown
        shown.start()
        pip.open(shown.owner, shown.view)
        window.followSensor()
    }

    private fun hide() {
        pip.close()
        screen?.end()
        screen = null
    }

    fun close(stopsService: Boolean) {
        if (!isOpen) return
        window.leave()
        hide()
        session.close(stopsService)
        models.common.isMiniPlayerVisible.value = false
        // what is behind it isn't rotated by the sensor
        activity.requestOrientationChange()
    }

    fun minimize() {
        leaveFullscreen()
        session.position.minimize()
        activity.requestOrientationChange()
    }

    internal fun enterFullscreen() {
        screen?.panels?.close()
        window.enter(session.streams?.isShort)
    }

    internal fun leaveFullscreen() {
        if (isFullscreen) window.leave()
    }

    private val onConfiguration =
        Consumer<Configuration> { configuration ->
            // in picture-in-picture the orientation is that of its window
            val isInPip = PictureInPictureCompat.isInPictureInPictureMode(activity)
            if (isOpen && !isInPip && !session.position.isMini) {
                when (window.fullscreenFor(configuration)) {
                    true -> enterFullscreen()
                    false -> leaveFullscreen()
                    null -> Unit
                }
            }
        }

    private val pipHost =
        object : VideoPipHost {
            override val player
                get() = session.connection?.player

            override fun onPictureInPicture(isIn: Boolean) {
                screen?.sizes?.onPictureInPicture(isIn)
            }

            override fun onNext() {
                PlaybackQueue.instance.nextId?.let { session.connection?.play(it) }
            }

            override fun onPrevious() {
                PlaybackQueue.instance.previousId?.let { session.connection?.play(it) }
            }

            override fun onBackground() = switchToAudio()
        }

    /** @param bottom what the mini player must not cover */
    @Composable
    fun Content(bottom: Dp) {
        back.Handling()
        val shown = screen ?: return
        if (isOpen) VideoPlayerContent(this, shown, bottom)
    }

    private companion object {
        const val STATE_DATA = "data"
        const val STATE_OFFLINE = "offline"
        const val STATE_MINI = "mini"
    }
}
