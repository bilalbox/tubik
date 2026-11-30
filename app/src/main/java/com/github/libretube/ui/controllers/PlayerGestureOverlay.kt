package com.github.libretube.ui.controllers

import android.os.Handler
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.os.postDelayed
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.github.libretube.R
import com.github.libretube.databinding.DoubleTapOverlayBinding
import com.github.libretube.databinding.PlayerGestureControlsViewBinding
import com.github.libretube.extensions.normalize
import com.github.libretube.helpers.AudioHelper
import com.github.libretube.helpers.BrightnessHelper
import com.github.libretube.ui.base.BaseActivity

/** Brightness, volume and seek feedback on top of the video while the user makes a gesture. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerGestureOverlay(
    private val activity: BaseActivity,
    private val binding: PlayerGestureControlsViewBinding,
    private val doubleTapBinding: DoubleTapOverlayBinding,
    private val handler: Handler,
) {
    val brightnessHelper = BrightnessHelper(activity)
    private val audioHelper = AudioHelper(activity)

    fun initializeProgress() {
        binding.brightnessProgressBar.let { bar ->
            bar.progress =
                (brightnessHelper.savedWindowBrightness * bar.max).toInt().coerceIn(0, bar.max)
        }
        syncVolume()
    }

    private fun syncVolume() {
        val bar = binding.volumeProgressBar
        bar.progress = (audioHelper.deviceVolume * bar.max).toInt().coerceIn(0, bar.max)
    }

    fun updateBrightness(distance: Float) {
        binding.brightnessControlView.isVisible = true
        val bar = binding.brightnessProgressBar

        if (bar.progress == 0) {
            // If brightness progress goes to below 0, set to system brightness
            if (distance <= 0) {
                brightnessHelper.resetToSystemBrightness()
                binding.brightnessImageView.setImageResource(R.drawable.ic_brightness_auto)
                binding.brightnessTextView.text = activity.getString(R.string.auto)
                return
            }
            binding.brightnessImageView.setImageResource(R.drawable.ic_brightness)
        }

        bar.incrementProgressBy(distance.toInt())
        binding.brightnessTextView.text = "${bar.progress.normalize(0, bar.max, 0, MAX_PERCENT)}"
        brightnessHelper.windowBrightness = bar.progress.toFloat() / bar.max
    }

    fun updateVolume(distance: Float) {
        val bar = binding.volumeProgressBar
        if (binding.volumeControlView.isGone) {
            binding.volumeControlView.isVisible = true
            // Volume could be changed using other mediums, sync progress bar with new value.
            syncVolume()
        }

        if (bar.progress == 0) {
            binding.volumeImageView.setImageResource(
                if (distance > 0) R.drawable.ic_volume_up else R.drawable.ic_volume_off,
            )
        }
        bar.incrementProgressBy(distance.toInt())
        audioHelper.deviceVolume = bar.progress.toFloat() / bar.max

        binding.volumeTextView.text = "${bar.progress.normalize(0, bar.max, 0, MAX_PERCENT)}"
    }

    fun hideProgress() {
        binding.brightnessControlView.isGone = true
        binding.volumeControlView.isGone = true
    }

    fun showRewind() =
        doubleTapBinding.rewindLayout.run {
            animateSeeking(rewindBTN, rewindIV, rewindTV, true)
            hideLater(rewindBTN, HIDE_REWIND_BUTTON_TOKEN)
        }

    fun showForward() =
        doubleTapBinding.forwardLayout.run {
            animateSeeking(forwardBTN, forwardIV, forwardTV, false)
            hideLater(forwardBTN, HIDE_FORWARD_BUTTON_TOKEN)
        }

    private fun hideLater(container: FrameLayout, token: String) {
        handler.removeCallbacksAndMessages(token)
        handler.postDelayed(HIDE_SEEK_BUTTON_DELAY, token) { container.isGone = true }
    }

    private fun animateSeeking(
        container: FrameLayout,
        imageView: ImageView,
        textView: TextView,
        isRewind: Boolean,
    ) {
        container.isVisible = true
        // the direction of the action
        val direction = if (isRewind) -1 else 1

        // clear previous animation
        imageView.animate().rotation(0F).setDuration(0).start()

        textView.animate().translationX(0f).setDuration(0).start()

        // start the rotate animation of the drawable
        imageView
            .animate()
            .rotation(direction * SEEK_ROTATION)
            .setDuration(ANIMATION_DURATION)
            .withEndAction {
                // reset the animation when finished
                imageView.animate().rotation(0F).setDuration(ANIMATION_DURATION).start()
            }
            .start()

        // animate the text view to move outside the image view
        textView
            .animate()
            .translationX(direction * SEEK_TRANSLATION)
            .setDuration(TEXT_ANIMATION_DURATION)
            .withEndAction {
                // move the text back into the button
                handler.postDelayed(ANIMATION_DURATION) {
                    textView.animate().setDuration(ANIMATION_DURATION / 2).translationX(0f).start()
                }
            }
    }

    private companion object {
        const val HIDE_FORWARD_BUTTON_TOKEN = "hideForwardButton"
        const val HIDE_REWIND_BUTTON_TOKEN = "hideRewindButton"
        const val HIDE_SEEK_BUTTON_DELAY = 700L
        const val ANIMATION_DURATION = 100L
        const val TEXT_ANIMATION_DURATION = 150L
        const val SEEK_ROTATION = 30f
        const val SEEK_TRANSLATION = 100f
        const val MAX_PERCENT = 100
    }
}
