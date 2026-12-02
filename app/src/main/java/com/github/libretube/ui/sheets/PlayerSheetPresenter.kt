package com.github.libretube.ui.sheets

import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.shared.ui.player.PlayerSheetHost
import com.github.libretube.shared.ui.player.PlayerSheets
import com.github.libretube.shared.ui.player.QueueController
import com.github.libretube.shared.ui.player.SleepTimerControl
import com.github.libretube.shared.ui.player.VideoOptions
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.controllers.AppPlaybackController
import com.github.libretube.ui.tools.SleepTimer
import com.github.libretube.util.AccessControl
import com.github.libretube.util.DataSaverMode
import kotlinx.coroutines.launch

/** Shows the shared player sheets over the current player for as long as [owner] exists. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerSheetPresenter(
    private val activity: BaseActivity,
    private val owner: LifecycleOwner,
    player: MediaController,
    video: VideoOptions?,
) {
    private var sheet by mutableStateOf<PlayerSheet?>(null)
    private var view: ComposeView? = null

    private val controller =
        AppPlaybackController(
            owner.lifecycleScope,
            player,
            PlaybackSession.instance,
            object : AppPlaybackController.ServiceCommands {
                override fun skipSilence(skip: Boolean) {
                    player.sendCustomCommand(
                        AbstractPlayerService.runPlayerActionCommand,
                        legacyBundleOf(PlayerCommand.SKIP_SILENCE.name to skip),
                    )
                }

                override fun navigate(videoId: String) = player.navigateVideo(videoId)
            },
        )

    private val host =
        PlayerSheetHost(
            controller,
            video,
            AppSleepTimer(activity),
            QueueController(owner.lifecycleScope, AccessControl.instance, RoomWatchStateStore) {
                owner.lifecycleScope.launch {
                    activity.toastFromMainDispatcher(it.message.orEmpty())
                }
            },
            MediaImages(ImageHelper.imageLoader) { !DataSaverMode.isEnabled(activity) },
            { activity.showPlaylistDialog(PlaylistDialog.AddTo(video = null)) },
        )

    // a sheet would hide parts of the video
    private val onPictureInPicture = Consumer<PictureInPictureModeChangedInfo> { sheet = null }

    private val onDestroyed =
        object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = close()
        }

    init {
        activity.addOnPictureInPictureModeChangedListener(onPictureInPicture)
        owner.lifecycle.addObserver(onDestroyed)
    }

    fun open(sheet: PlayerSheet) {
        controller.refresh()
        if (view == null) addView()
        this.sheet = sheet
    }

    private fun addView() {
        // sheets have a window of their own, this only has to be somewhere in the activity
        val composeView = ComposeView(activity)
        composeView.setContent {
            AppTheme(activity) {
                sheet?.let { PlayerSheets(it, host, ::open, { sheet = null }) }
            }
        }
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        root.addView(composeView, ViewGroup.LayoutParams(0, 0))
        view = composeView
    }

    /** The player is gone or was replaced. */
    fun close() {
        sheet = null
        view?.let { (it.parent as? ViewGroup)?.removeView(it) }
        view = null
        host.queue.close()
        owner.lifecycle.removeObserver(onDestroyed)
        activity.removeOnPictureInPictureModeChangedListener(onPictureInPicture)
    }
}

private class AppSleepTimer(private val activity: BaseActivity) : SleepTimerControl {
    override val timeLeftMillis
        get() = SleepTimer.timeLeftMillis

    override fun start(minutes: Long) = SleepTimer.start(activity, minutes)

    override fun stop() = SleepTimer.stop(activity)
}
