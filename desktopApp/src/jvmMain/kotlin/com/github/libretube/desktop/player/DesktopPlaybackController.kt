package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackSessionState
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.Semitones
import com.github.libretube.shared.ui.player.SpeedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Applies Preferred Speed through [session] so the Music Removal 1.5× cap holds, then pushes the
 * effective speed into [player].
 */
class DesktopPlaybackController(
    scope: CoroutineScope,
    private val player: DesktopPlayer,
    private val session: PlaybackSession,
    private val onSeek: (Long) -> Unit = player::seekTo,
    private val onPlayVideo: (String) -> Unit,
) : PlaybackController {
    override var speed by mutableStateOf(session.state.value.toSpeedState())
        private set

    override var pitch by mutableFloatStateOf(0f)
        private set

    override var skipsSilence by mutableStateOf(false)
        private set

    init {
        refresh()
        scope.launch {
            session.state.collect {
                speed = it.toSpeedState()
                player.chooseSpeed(it.effectiveSpeed)
                player.enableMusicRemoval(it.isMusicRemovalEnabled)
            }
        }
    }

    fun refresh() {
        speed = session.state.value.toSpeedState()
        player.chooseSpeed(session.state.value.effectiveSpeed)
        player.enableMusicRemoval(session.state.value.isMusicRemovalEnabled)
    }

    override fun choosePreferredSpeed(speed: Float) {
        val effective = session.setPreferredSpeed(speed)
        player.chooseSpeed(effective)
        this.speed = session.state.value.toSpeedState()
    }

    override fun changePitch(semitones: Float) {
        pitch = Semitones.coerce(semitones)
        // Desktop time-stretch does not expose pitch yet; Preferred Speed still reapplies.
        player.chooseSpeed(session.state.value.effectiveSpeed)
    }

    override fun skipSilence(skip: Boolean) {
        skipsSilence = skip
    }

    override fun seekTo(positionMillis: Long) = onSeek(positionMillis)

    override fun play(videoId: String) = onPlayVideo(videoId)
}

internal fun PlaybackSessionState.toSpeedState() = SpeedState(effectiveSpeed, isMusicRemovalEnabled)
