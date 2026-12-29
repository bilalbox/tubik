package com.github.libretube.ui.video

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.services.OfflinePlayerService
import com.github.libretube.services.OnlinePlayerService
import com.github.libretube.shared.ui.downloads.DownloadTab

/** The service that plays, as the video player sees it. */
interface VideoConnection {
    val player: Player

    /** Either both videos are online or both are offline. */
    fun play(videoId: String)

    /** At once, instead of when the countdown is over. */
    fun playNext()

    /** The service goes on without a picture. */
    fun switchToAudio()

    /** Without a picture, the next video starts without a countdown. */
    fun setVisible(isVisible: Boolean)

    fun disableVideo(isOff: Boolean)

    fun useMainAudio()

    fun stopService()

    fun release()
}

/** @property starts whether it plays [data], instead of going on with what is already played */
class VideoRequest(
    val data: PlayerData,
    val isOffline: Boolean,
    val isNoInternet: Boolean,
    val starts: Boolean,
)

/** Calls back as soon as there is a connection, which is never if the service can't be started. */
typealias VideoConnector = (Context, VideoRequest, (VideoConnection) -> Unit) -> Unit

@OptIn(UnstableApi::class)
internal fun connectToService(
    context: Context,
    request: VideoRequest,
    onConnected: (VideoConnection) -> Unit,
) {
    val data = request.data
    val (service, args) =
        if (request.isOffline) {
            val tab = data.downloadTab ?: DownloadTab.VIDEO
            OfflinePlayerService::class.java to
                legacyBundleOf(
                    IntentData.playerData to data.copy(downloadTab = tab),
                    IntentData.noInternet to request.isNoInternet,
                )
        } else {
            OnlinePlayerService::class.java to
                legacyBundleOf(
                    IntentData.playerData to data,
                    IntentData.audioOnly to false,
                )
        }
    BackgroundHelper.startMediaService(
        context,
        service,
        if (request.starts) args else Bundle.EMPTY,
    ) {
        onConnected(ServiceConnection(it))
    }
}

@OptIn(UnstableApi::class)
private class ServiceConnection(override val player: MediaController) : VideoConnection {
    private fun send(command: PlayerCommand, value: Any?) {
        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(command.name to value),
        )
    }

    override fun play(videoId: String) = send(PlayerCommand.PLAY_VIDEO_BY_ID, videoId)

    override fun playNext() = send(PlayerCommand.PLAY_NEXT_VIDEO, null)

    override fun switchToAudio() = send(PlayerCommand.TOGGLE_AUDIO_ONLY_MODE, true)

    override fun setVisible(isVisible: Boolean) = send(PlayerCommand.SET_VIDEO_VISIBLE, isVisible)

    override fun disableVideo(isOff: Boolean) =
        send(PlayerCommand.SET_VIDEO_TRACK_TYPE_DISABLED, isOff)

    override fun useMainAudio() = send(PlayerCommand.SET_AUDIO_ROLE_FLAGS, C.ROLE_FLAG_MAIN)

    override fun stopService() {
        if (!player.isConnected) return
        player.pause()
        player.sendCustomCommand(AbstractPlayerService.stopServiceCommand, Bundle.EMPTY)
    }

    override fun release() = player.release()
}
