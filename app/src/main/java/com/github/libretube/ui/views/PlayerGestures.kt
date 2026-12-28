package com.github.libretube.ui.views

import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.helpers.seekStepMillis
import com.github.libretube.helpers.value
import com.github.libretube.shared.ui.controls.GestureSettings
import com.github.libretube.shared.ui.controls.VideoGestureHost
import com.github.libretube.ui.controllers.LongPressSpeed

private const val ScaleBackMillis = 150L

/** What the user chose about the gestures on the video. */
internal fun videoGestureSettings() =
    object : GestureSettings {
        override val doubleTapSeeks
            get() = AppSettings.DoubleTapSeek.value

        override val swipesChangeLevels
            get() = AppSettings.SwipeControls.value

        override val swipesChangeFullscreen
            get() = AppSettings.FullscreenGestures.value

        override val pinches
            get() = AppSettings.PinchControl.value

        override val longPressFastForwards
            get() = AppSettings.LongPressFastForward.value

        override val isLandscape
            get() =
                Resources.getSystem().configuration.orientation ==
                    Configuration.ORIENTATION_LANDSCAPE
    }

/** What the gestures on the video do to it. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlayerGestureHost(
    private val view: PlayerView,
    private val longPressSpeed: LongPressSpeed,
    private val onToggleFullscreen: () -> Unit,
) : VideoGestureHost {
    override fun togglePlaying() {
        view.player?.togglePlayPauseState()
    }

    override fun seek(forward: Boolean) {
        val increment = seekStepMillis
        view.player?.seekBy(if (forward) increment else -increment)
    }

    override fun toggleFullscreen() = onToggleFullscreen()

    override fun zoom(fills: Boolean) {
        view.resizeMode =
            if (fills) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else AspectRatioFrameLayout.RESIZE_MODE_FIT
        val isLandscape =
            view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!fills) {
            view.subtitleView?.setBottomPaddingFraction(
                SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION,
            )
        } else if (isLandscape) {
            view.subtitleView?.setBottomPaddingFraction(SubtitleBottomPaddingFraction)
        }
    }

    override fun fastForward(isOn: Boolean) {
        view.player?.let { longPressSpeed.change(it, isOn) }
    }
}

/** A pinch grows the video out of its bottom; letting go of it shrinks the video back. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun PlayerView.scaleVideo(scale: Float) {
    val video = findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)
    video.pivotX = video.width / 2f
    video.pivotY = video.height.toFloat()
    if (scale != 1f) {
        video.animate().cancel()
        video.scaleX = scale
        video.scaleY = scale
    } else if (video.scaleX != 1f) {
        video.animate().scaleX(1f).scaleY(1f).setDuration(ScaleBackMillis).start()
    }
}
