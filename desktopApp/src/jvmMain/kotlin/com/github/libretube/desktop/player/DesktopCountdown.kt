package com.github.libretube.desktop.player

import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.shared.ui.controls.Countdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Shows the countdown of the [PlaybackQueue] for as long as somebody can see it. */
internal class DesktopCountdown(
    scope: CoroutineScope,
    private val countdown: Countdown,
    private val isPictureInPicture: () -> Boolean,
    private val onEnd: () -> Unit,
) {
    private val queue = PlaybackQueue.instance
    private var isWindowShown = true

    val isVideoVisible: Boolean
        get() = isWindowShown || isPictureInPicture()

    init {
        scope.launch { queue.countdown.collect { show(it != null) } }
    }

    /** @param isShown false while the main window is minimized or only in the tray */
    fun onWindowShown(isShown: Boolean) {
        isWindowShown = isShown
        if (!isVideoVisible) onEnd()
    }

    private fun show(isOn: Boolean) {
        if (!isOn) return countdown.stop()
        countdown.start(onHidden = {}, onCancel = queue::cancelCountdown, onEnd = onEnd)
    }
}
