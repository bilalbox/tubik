package com.github.libretube.ui.video

import android.view.KeyEvent
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.util.PlayingQueue

/** @return whether that could be done, which is only if the player is ready for it */
fun VideoPlayerLayer.play(videoId: String): Boolean {
    val connection = session.connection ?: return false
    PlayingQueue.clearAfterCurrent()
    connection.play(videoId)
    return true
}

/** Whether a download is played, and [data] would be streamed in a new player. */
fun VideoPlayerLayer.playsDownloadRather(data: PlayerData) = isOpen && isOffline && !data.isOffline

/** @see VideoConnecting.switchToDownload */
fun VideoPlayerLayer.switchToDownload(
    videoId: String,
    onDownload: () -> Unit,
    onStreamed: () -> Unit,
) = connecting.switchToDownload(videoId, onDownload, onStreamed)

fun VideoPlayerLayer.switchToAudio() {
    val connection = session.connection ?: return
    val wasOffline = isOffline
    connection.switchToAudio()
    // otherwise the next video would wait for the end of a countdown nobody sees
    connection.setCountdown(false)
    close(stopsService = false)
    NavigationHelper.openAudioPlayer(activity, offlinePlayer = wasOffline)
}

fun VideoPlayerLayer.maximize() = session.position.maximize()

fun VideoPlayerLayer.onUserLeaveHint() = pip.enterIfPlaying()

fun VideoPlayerLayer.onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
    screen?.view?.onKeyUp(keyCode, event) ?: false
