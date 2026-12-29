package com.github.libretube.ui.views

import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.extensions.togglePlayPauseState

/**
 * What the keys of a keyboard or remote do to [player].
 *
 * @return whether the key was for the video
 */
internal fun onPlayerKey(
    keyCode: Int,
    player: Player?,
    seek: (forward: Boolean) -> Unit,
    toggleFullscreen: () -> Unit,
): Boolean {
    when (keyCode) {
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> player?.togglePlayPauseState()
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seek(true)
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_MEDIA_REWIND -> seek(false)
        KeyEvent.KEYCODE_N,
        KeyEvent.KEYCODE_NAVIGATE_NEXT ->
            PlaybackQueue.instance.nextId?.let { (player as? MediaController)?.navigateVideo(it) }
        KeyEvent.KEYCODE_P,
        KeyEvent.KEYCODE_NAVIGATE_PREVIOUS ->
            PlaybackQueue.instance.previousId?.let {
                (player as? MediaController)?.navigateVideo(it)
            }
        KeyEvent.KEYCODE_F -> toggleFullscreen()
        else -> return false
    }
    return true
}
