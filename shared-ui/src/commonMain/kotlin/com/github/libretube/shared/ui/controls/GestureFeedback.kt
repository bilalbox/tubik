package com.github.libretube.shared.ui.controls

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.shared.ui.audio.VolumeSwipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MaxPercent = 100

interface Brightness {
    /** From 0 to 1. */
    var value: Float

    /** Uses that of the system. */
    fun reset()
}

/** Changes the brightness by swiping. Swiping below 0 leaves it to the system. */
class BrightnessSwipe(
    private val brightness: Brightness,
    private val pixelsPerPercent: () -> Float,
) {
    /** In percent, or null while it isn't changed. */
    var shown by mutableStateOf<Int?>(null)
        private set

    var isAutomatic by mutableStateOf(false)
        private set

    private var distance = 0f

    /** @param distanceY in pixels, upwards */
    fun swipe(distanceY: Float) {
        val current = shown ?: (brightness.value * MaxPercent).toInt().coerceIn(0, MaxPercent)
        shown = current
        if (current == 0 && distanceY <= 0) {
            distance = 0f
            isAutomatic = true
            brightness.reset()
            return
        }
        isAutomatic = false
        distance += distanceY
        val step = pixelsPerPercent()
        val steps = (distance / step).toInt()
        distance -= steps * step
        val percent = (current + steps).coerceIn(0, MaxPercent)
        shown = percent
        brightness.value = percent.toFloat() / MaxPercent
    }

    fun end() {
        shown = null
        distance = 0f
    }
}

/** Shows what a gesture did. */
class GestureFeedback(
    private val scope: CoroutineScope,
    val volume: VolumeSwipe,
    val brightness: BrightnessSwipe,
) {
    /** Whether the video was just forwarded (or else rewound) by a double tap. */
    var seeked by mutableStateOf<Boolean?>(null)
        private set

    private var hiding: Job? = null

    fun showSeek(forward: Boolean) {
        seeked = forward
        hiding?.cancel()
        hiding = scope.launch {
            delay(SEEK_MILLIS)
            seeked = null
        }
    }

    fun endSwipe() {
        volume.end()
        brightness.end()
    }

    private companion object {
        const val SEEK_MILLIS = 700L
    }
}

/**
 * @property gestures null if they are detected elsewhere
 * @property seekSeconds how far a double tap goes
 */
class VideoControlsUi(
    val controller: VideoControlsController,
    val feedback: GestureFeedback,
    val gestures: VideoGestures?,
    val host: VideoControlsHost,
    val seekSeconds: () -> Long,
)
