package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** User volume and mute, applied through [VolumeGainSink] ahead of the device sink. */
internal class DesktopVolume(output: PcmSink) {
    private val gainSink = VolumeGainSink(output)
    val sink: PauseableSink = PauseableSink(gainSink)

    private var level by mutableFloatStateOf(1f)
    private var muted by mutableStateOf(false)

    val volume: Float
        get() = level

    val userMuted: Boolean
        get() = muted

    fun setVolume(value: Float) {
        level = value.coerceIn(0f, 1f)
        gainSink.gain = level
        if (level > 0f && muted) {
            muted = false
            gainSink.muted = false
        }
    }

    fun setUserMuted(value: Boolean) {
        muted = value
        gainSink.muted = value
    }

    fun toggleUserMute() = setUserMuted(!muted)
}
