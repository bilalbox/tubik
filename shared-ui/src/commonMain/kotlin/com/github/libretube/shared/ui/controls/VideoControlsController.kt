package com.github.libretube.shared.ui.controls

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which controls are shown and what they show. They hide by themselves after a while. */
@Suppress("TooManyFunctions") // Controller exposes visibility, lock, drag, and position operations.
class VideoControlsController(
    private val scope: CoroutineScope,
    private val listener: ControlsListener = ControlsListener(),
) {
    var state by mutableStateOf(VideoControlsState())
        private set

    var positionMillis by mutableLongStateOf(0L)
        private set

    var isShown by mutableStateOf(false)
        private set

    /** Off in picture-in-picture and in the mini player, where nothing is shown at all. */
    var isEnabled by mutableStateOf(false)
        private set

    /** Only the lock itself is shown then. */
    var isLocked by mutableStateOf(false)
        private set

    private var keepShown = false

    val drag = TimeBarDrag { state.durationMillis }
    val countdown = Countdown(scope)

    private var hiding: Job? = null

    fun update(change: VideoControlsState.() -> VideoControlsState) {
        val old = state.copy(positionMillis = positionMillis)
        val next = old.change()
        positionMillis = next.positionMillis
        val normalized = next.copy(positionMillis = 0L)
        if (normalized != state) {
            state = normalized
            // what is being dragged belongs to another video
            if (old.durationMillis != normalized.durationMillis) drag.cancel()
        }
    }

    fun enable(enable: Boolean) {
        isEnabled = enable
        if (!enable) hide()
    }

    fun show() {
        showPermanently()
        if (isEnabled) hideLater()
    }

    /** Until the user hides them, e.g. at the end of the video. */
    fun showPermanently() {
        hiding?.cancel()
        if (!isEnabled) return
        isShown = true
        listener.onShownChanged(true)
    }

    fun hide() {
        hiding?.cancel()
        drag.cancel()
        isShown = false
        listener.onShownChanged(false)
    }

    /** A tap next to the controls. While they are locked it only shows the lock. */
    fun toggle() = if (isShown && !isLocked) hide() else show()

    /** The user is doing something, so that they don't hide now. */
    fun onTouched() {
        if (isShown) hideLater()
    }

    /** Keeps controls visible (e.g. while mouse hovers controls or playback is paused). */
    fun setKeepShown(keep: Boolean) {
        keepShown = keep
        if (keep) {
            hiding?.cancel()
        } else if (isShown) {
            hideLater()
        }
    }

    private fun hideLater() {
        hiding?.cancel()
        if (keepShown) return
        hiding = scope.launch {
            delay(HIDE_MILLIS)
            hide()
        }
    }

    fun toggleLock() {
        isLocked = !isLocked
        listener.onLockedChanged(isLocked)
    }

    fun startOrMoveDrag(positionMillis: Long) {
        hiding?.cancel()
        drag.move(positionMillis)
    }

    fun endDrag(accept: Boolean, seekTo: (positionMillis: Long) -> Unit) {
        val target = drag.end()
        onTouched()
        if (target == null || !accept) return
        positionMillis = target
        seekTo(target)
    }

    private companion object {
        const val HIDE_MILLIS = 2000L
    }
}

/** The part of the time bar that is dragged. The player isn't sought before that ends. */
class TimeBarDrag(private val duration: () -> Long) {
    var position by mutableStateOf<Long?>(null)
        private set

    fun move(positionMillis: Long) {
        if (duration() > 0) position = positionMillis.coerceIn(0, duration())
    }

    fun end(): Long? = position.also { position = null }

    fun cancel() {
        position = null
    }
}

/** Counts down to the next video. */
class Countdown(private val scope: CoroutineScope) {
    /** Null while there is none. */
    var seconds by mutableStateOf<Int?>(null)
        private set

    private var job: Job? = null
    private var onEnd: () -> Unit = {}
    private var onHidden: () -> Unit = {}
    private var onCancel: () -> Unit = {}

    /** @param onCancel the user doesn't want the next video */
    fun start(onHidden: () -> Unit, onCancel: () -> Unit = {}, onEnd: () -> Unit) {
        job?.cancel()
        this.onCancel = onCancel
        this.onHidden = onHidden
        this.onEnd = onEnd
        // at once, so that it can be cancelled at once
        seconds = SECONDS
        job = scope.launch {
            for (left in SECONDS downTo 1) {
                seconds = left
                delay(MILLIS)
            }
            finish()
        }
    }

    fun playNow() {
        if (seconds == null) return
        job?.cancel()
        finish()
    }

    fun cancel() {
        if (seconds == null) return
        stop()
        onCancel()
    }

    /** It is over, or shown somewhere else. */
    fun stop() {
        if (seconds == null) return
        job?.cancel()
        hide()
    }

    private fun finish() {
        hide()
        onEnd()
    }

    private fun hide() {
        seconds = null
        onHidden()
    }

    private companion object {
        const val SECONDS = 5
        const val MILLIS = 1000L
    }
}
