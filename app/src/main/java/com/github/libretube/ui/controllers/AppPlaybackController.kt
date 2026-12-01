package com.github.libretube.ui.controllers

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackSessionState
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.Semitones
import com.github.libretube.shared.ui.player.SpeedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Plays at the speed that [session] allows, whichever speed is asked for. */
class AppPlaybackController(
    scope: CoroutineScope,
    private val player: Player,
    private val session: PlaybackSession,
    private val service: ServiceCommands,
) : PlaybackController {
    interface ServiceCommands {
        fun skipSilence(skip: Boolean)

        fun navigate(videoId: String)
    }

    override var speed by mutableStateOf(session.state.value.toSpeedState())
        private set

    override var pitch by mutableFloatStateOf(0f)
        private set

    override var skipsSilence by mutableStateOf(false)
        private set

    init {
        refresh()
        scope.launch { session.state.collect { speed = it.toSpeedState() } }
    }

    /** Reads what can have been changed elsewhere. */
    fun refresh() {
        speed = session.state.value.toSpeedState()
        pitch = Semitones.fromPitch(player.playbackParameters.pitch)
        skipsSilence = PreferenceHelper.getBoolean(PreferenceKeys.SKIP_SILENCE, false)
    }

    override fun choosePreferredSpeed(speed: Float) {
        val effectiveSpeed = session.setPreferredSpeed(speed)
        player.playbackParameters = PlaybackParameters(effectiveSpeed, Semitones.toPitch(pitch))
        this.speed = session.state.value.toSpeedState()
    }

    override fun changePitch(semitones: Float) {
        pitch = Semitones.coerce(semitones)
        player.playbackParameters =
            PlaybackParameters(session.state.value.effectiveSpeed, Semitones.toPitch(pitch))
    }

    override fun skipSilence(skip: Boolean) {
        service.skipSilence(skip)
        PreferenceHelper.putBoolean(PreferenceKeys.SKIP_SILENCE, skip)
        skipsSilence = skip
    }

    override fun seekTo(positionMillis: Long) = player.seekTo(positionMillis)

    override fun play(videoId: String) = service.navigate(videoId)
}

private fun PlaybackSessionState.toSpeedState() = SpeedState(effectiveSpeed, isMusicRemovalEnabled)
