package com.github.libretube.ui.controllers

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.github.libretube.player.PlaybackSession

/** Plays faster while the video is pressed, though never faster than [session] allows. */
class LongPressSpeed(private val session: PlaybackSession, private val maximum: Float) {
    fun change(player: Player, isFast: Boolean) = if (isFast) begin(player) else end(player)

    private fun begin(player: Player) {
        // it couldn't be any faster
        if (player.playbackParameters.speed >= maximum) return
        play(player, session.beginLongPressFastForward())
    }

    private fun end(player: Player) = play(player, session.endLongPressFastForward())

    private fun play(player: Player, speed: Float) {
        player.playbackParameters = PlaybackParameters(speed, player.playbackParameters.pitch)
    }
}
