package com.github.libretube.shared.ui.audio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** What the play button does. */
enum class PlayAction {
    PLAY,
    PAUSE,
    RESTART,
}

/**
 * @property durationMillis 0 while it isn't known, e.g. for a live video
 * @property artwork null while there is none, see [isLoadingArtwork]
 * @property isMuted whether there is an Overload Mute
 */
data class AudioPlayerState(
    val title: String = "",
    val uploader: String = "",
    val playAction: PlayAction = PlayAction.PLAY,
    val positionMillis: Long = 0,
    val durationMillis: Long = 0,
    val artwork: ImageBitmap? = null,
    val isLoadingArtwork: Boolean = false,
    val hasChapters: Boolean = false,
    val playsNext: Boolean = false,
    val isMuted: Boolean = false,
)

/** What is done to the player. */
interface AudioPlayerHost {
    fun togglePlaying()

    fun seekTo(positionMillis: Long)

    /** Rewinds or forwards by as much as the user chose. */
    fun seek(forward: Boolean)

    fun skip(next: Boolean)

    fun changePlaysNext(playsNext: Boolean)

    fun open(destination: AudioPlayerDestination)

    fun copy(text: String)
}

enum class AudioPlayerDestination {
    MINI_PLAYER,
    CHANNEL,
    QUEUE,
    CHAPTERS,
    SPEED,
    SLEEP_TIMER,
    VIDEO,
    OPTIONS,
}

class AudioPlayerController {
    var state by mutableStateOf(AudioPlayerState())
        private set

    var positionMillis by mutableLongStateOf(0L)
        private set

    /** Where the user is dragging to. The player isn't sought before that ends. */
    var dragged by mutableStateOf<Long?>(null)
        private set

    val shownPosition: Long
        get() = (dragged ?: positionMillis).coerceIn(0, state.durationMillis)

    fun update(change: AudioPlayerState.() -> AudioPlayerState) {
        val old = state.copy(positionMillis = positionMillis)
        val next = old.change()
        positionMillis = next.positionMillis
        val normalized = next.copy(positionMillis = 0L)
        if (normalized != state) {
            state = normalized
            // what is being dragged belongs to another video
            if (old.durationMillis != normalized.durationMillis) dragged = null
        }
    }

    /** Nothing is played anymore. */
    fun reset() {
        state = AudioPlayerState(isMuted = state.isMuted)
        positionMillis = 0L
        dragged = null
    }

    fun drag(positionMillis: Long) {
        if (state.durationMillis > 0) dragged = positionMillis
    }

    fun endDrag(seekTo: (positionMillis: Long) -> Unit) {
        if (dragged != null) {
            val target = shownPosition
            dragged = null
            positionMillis = target
            seekTo(target)
        }
    }
}

/** @property overArtwork what is shown over the artwork, such as the chapters, if anything */
class AudioPlayerUi(
    val controller: AudioPlayerController,
    val volume: VolumeSwipe,
    val host: AudioPlayerHost,
    val overArtwork: @Composable (Modifier) -> Unit = {},
)

/** Changes the volume of the device by swiping. */
class VolumeSwipe(
    private val isOn: () -> Boolean,
    private val getVolume: () -> Float,
    private val setVolume: (Float) -> Unit,
    private val pixelsPerPercent: () -> Float = { PixelsPerPercent },
) {
    /** In percent, or null while it isn't changed. */
    var shown by mutableStateOf<Int?>(null)
        private set

    private var distance = 0f

    /** @param distanceY in pixels, upwards */
    fun swipe(distanceY: Float) {
        if (!isOn()) return
        // it may have been changed elsewhere since the last time
        val current = shown ?: (getVolume() * MaxPercent).toInt()
        distance += distanceY
        val step = pixelsPerPercent()
        val steps = (distance / step).toInt()
        distance -= steps * step
        val volume = (current + steps).coerceIn(0, MaxPercent)
        shown = volume
        if (steps != 0) setVolume(volume.toFloat() / MaxPercent)
    }

    fun end() {
        shown = null
        distance = 0f
    }

    private companion object {
        const val MaxPercent = 100
        const val PixelsPerPercent = 3f
    }
}
