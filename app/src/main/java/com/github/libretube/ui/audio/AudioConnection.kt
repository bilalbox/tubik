package com.github.libretube.ui.audio

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.services.OfflinePlayerService
import com.github.libretube.services.OnlinePlayerService
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.sheets.PlayerSheetPresenter

/** The service that plays, as the audio player sees it. */
interface AudioConnection {
    val player: Player

    fun play(videoId: String)

    fun enableVideo()

    fun stopService()

    fun release()

    /** The sheets over the player, for as long as [owner] exists. */
    fun sheets(activity: BaseActivity, owner: LifecycleOwner): PlayerSheetPresenter?
}

/** Calls back as soon as there is a connection, which is never if the service can't be started. */
typealias AudioConnector =
    (context: Context, isOffline: Boolean, onConnected: (AudioConnection) -> Unit) -> Unit

@OptIn(UnstableApi::class)
internal fun connectToService(
    context: Context,
    isOffline: Boolean,
    onConnected: (AudioConnection) -> Unit,
) {
    val service =
        if (isOffline) OfflinePlayerService::class.java else OnlinePlayerService::class.java
    BackgroundHelper.startMediaService(context, service) { onConnected(ServiceConnection(it)) }
}

@OptIn(UnstableApi::class)
private class ServiceConnection(override val player: MediaController) : AudioConnection {
    override fun play(videoId: String) = player.navigateVideo(videoId)

    override fun enableVideo() {
        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(PlayerCommand.TOGGLE_AUDIO_ONLY_MODE.name to false),
        )
    }

    override fun stopService() {
        player.sendCustomCommand(AbstractPlayerService.stopServiceCommand, Bundle.EMPTY)
    }

    override fun release() = player.release()

    override fun sheets(activity: BaseActivity, owner: LifecycleOwner) =
        PlayerSheetPresenter(activity, owner, player, video = null)
}
