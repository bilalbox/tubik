package com.github.libretube.ui.video

import android.view.KeyEvent
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.QueueSource
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.parcelable.PlayerData

/** @return whether that could be done, which is only if the player is ready for it */
fun VideoPlayerLayer.play(data: PlayerData): Boolean {
    val connection = session.connection
    val videoId = data.videoId?.toID()
    if (connection == null || videoId == null) return false
    PlaybackQueue.instance.open(data)
    connection.play(videoId)
    return true
}

/** The running player goes on with [data], after which the user can still go back. */
internal fun PlaybackQueue.open(data: PlayerData) =
    open(
        QueueSource.of(data.playlistId, data.channelId).takeIf { !data.isOffline },
        keepsQueue = data.keepQueue,
        keepsPrevious = true,
    )

/** @see VideoConnecting.resolveDownload */
fun VideoPlayerLayer.resolveDownload(videoId: String, onResolved: (isOffline: Boolean) -> Unit) =
    connecting.resolveDownload(videoId, onResolved)

fun VideoPlayerLayer.switchToAudio() {
    val connection = session.connection ?: return
    val wasOffline = isOffline
    connection.switchToAudio()
    close(stopsService = false)
    NavigationHelper.openAudioPlayer(activity, offlinePlayer = wasOffline)
}

fun VideoPlayerLayer.maximize() = session.position.maximize()

fun VideoPlayerLayer.onUserLeaveHint() = pip.enterIfPlaying()

fun VideoPlayerLayer.onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
    screen?.view?.onKeyUp(keyCode, event) ?: false
