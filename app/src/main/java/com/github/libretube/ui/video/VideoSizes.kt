package com.github.libretube.ui.video

import androidx.lifecycle.Lifecycle
import com.github.libretube.ui.activities.AbstractPlayerHostActivity

/** What can be touched and read in the sizes that the video has. */
internal class VideoSizes(
    private val activity: AbstractPlayerHostActivity,
    private val models: VideoModels,
    private val layer: VideoPlayerLayer,
    private val screen: VideoScreen,
) {
    private val view = screen.view

    private val session
        get() = models.session

    fun disableControls() {
        view.controls.enable(false)
        view.controls.hide()
    }

    /** Unless there is no room for them. */
    fun enableControls() = view.controls.enable(!session.position.isMini && !layer.pip.isIn)

    fun onMini(isMini: Boolean) {
        if (isMini) {
            view.updateCurrentSubtitle(null)
            disableControls()
            screen.segments.setCanSkip(false)
            models.common.setSheetExpand(null)
        } else if (!layer.pip.isIn) {
            view.updateCurrentSubtitle(models.player.currentCaptionId)
            view.controls.enable(true)
            models.common.setSheetExpand(true)
            screen.segments.check()
        }
        screen.actions.updateSheetHeight()
    }

    fun onPictureInPicture(isIn: Boolean) {
        view.controls.update { copy(isInPictureInPicture = isIn) }
        if (isIn) {
            disableControls()
            view.updateCurrentSubtitle(null)
            screen.segments.setCanSkip(false)
            return
        }
        // the close button was clicked: pause the video and keep the app alive
        if (activity.lifecycle.currentState == Lifecycle.State.CREATED) {
            session.connection?.player?.pause()
        }
        if (!session.position.isMini) {
            view.controls.enable(true)
            view.updateCurrentSubtitle(models.player.currentCaptionId)
        }
    }
}
