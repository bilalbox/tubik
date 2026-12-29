package com.github.libretube.ui.video

import android.os.PowerManager
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.value
import com.github.libretube.ui.activities.AbstractPlayerHostActivity

/** There is no picture while the screen is off. */
internal class VideoVisibility(
    private val activity: AbstractPlayerHostActivity,
    private val layer: VideoPlayerLayer,
    private val screen: VideoScreen,
) {
    private val connection
        get() = layer.session.connection

    /** Also in picture-in-picture, in which the activity is only paused. */
    private var isVisible = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    fun on(event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_START -> setVisible(true)
            Lifecycle.Event.ON_RESUME -> onResume()
            Lifecycle.Event.ON_PAUSE -> onPause()
            Lifecycle.Event.ON_STOP -> onStop()
            else -> Unit
        }
    }

    private fun onResume() {
        // the Allowlist may have been turned on in the meantime
        screen.page.onShown()
        if (!screen.page.details.state.canComment) screen.panels.closeComments()
        setVisible(true)
        connection?.disableVideo(false)
    }

    private fun onPause() {
        val isScreenOn = activity.getSystemService<PowerManager>()?.isInteractive != false
        if (layer.pip.wasEntering() || isScreenOn) return
        setVisible(false)
        connection?.disableVideo(true)
        if (AppSettings.PauseOnScreenOff.value) connection?.player?.pause()
    }

    private fun onStop() {
        // it is about to be seen again, or it was closed
        if (!activity.isChangingConfigurations && !screen.isEnded) setVisible(false)
    }

    private fun setVisible(isVisible: Boolean) {
        this.isVisible = isVisible
        tell()
    }

    /** The service, which may be another one than before. */
    fun tell() {
        connection?.setVisible(isVisible)
    }
}
