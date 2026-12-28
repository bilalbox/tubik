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

    /** Whether the next video waits until the user had the chance to prevent it. */
    var isCountdownOn = AppSettings.AutoplayCountdown.value
        private set

    fun on(event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_RESUME) onResume()
        if (event == Lifecycle.Event.ON_PAUSE) onPause()
    }

    private fun onResume() {
        // the Allowlist may have been turned on in the meantime
        screen.page.onShown()
        if (!screen.page.details.state.canComment) screen.panels.closeComments()
        setCountdown(AppSettings.AutoplayCountdown.value)
        connection?.disableVideo(false)
    }

    private fun onPause() {
        val isScreenOn = activity.getSystemService<PowerManager>()?.isInteractive != false
        if (layer.pip.wasEntering() || isScreenOn) return
        setCountdown(false)
        connection?.disableVideo(true)
        if (AppSettings.PauseOnScreenOff.value) connection?.player?.pause()
    }

    fun setCountdown(isOn: Boolean) {
        isCountdownOn = isOn
        connection?.setCountdown(isOn)
    }
}
