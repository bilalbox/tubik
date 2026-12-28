package com.github.libretube.ui.views

import androidx.media3.common.Player
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.value
import com.github.libretube.shared.ui.audio.PlayAction

/** Whether the button plays, pauses or starts again. */
internal fun CustomExoPlayerView.updatePlayAction(player: Player) {
    val action =
        when {
            player.isPlaying -> PlayAction.PAUSE
            player.playbackState == Player.STATE_ENDED -> PlayAction.RESTART
            else -> PlayAction.PLAY
        }
    controls.update { copy(playAction = action) }
}

/** What the controls show of what [player] does. */
internal fun CustomExoPlayerView.onPlaybackEvents(player: Player, events: Player.Events) {
    if (
        events.containsAny(
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_PLAY_WHEN_READY_CHANGED,
        )
    ) {
        updatePlayAction(player)
        // the screen stays on while the video plays
        keepScreenOn = player.isPlaying
    }
    // if the video doesn't start by itself, the controls stay
    if (
        events.contains(Player.EVENT_RENDERED_FIRST_FRAME) && !AppSettings.PlayAutomatically.value
    ) {
        controls.showPermanently()
    }
    // a live stream shows the time left instead of the duration
    if (captions.onEvents(player, events)) timeline.setDurationType()
    if (
        events.containsAny(
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_POSITION_DISCONTINUITY,
            Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
            Player.EVENT_TIMELINE_CHANGED,
        )
    ) {
        timeline.updateChapter()
        timeline.updatePosition()
    }
    timeline.updateDuration()
}
