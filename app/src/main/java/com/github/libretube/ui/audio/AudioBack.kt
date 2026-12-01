package com.github.libretube.ui.audio

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import com.github.libretube.ui.activities.AbstractPlayerHostActivity

/** Back minimizes the audio player, and is left to the screens behind it once it is. */
internal class AudioBack(
    private val activity: AbstractPlayerHostActivity,
    private val layer: AudioPlayerLayer,
) {
    private val isMaximized
        get() = layer.isOpen && !layer.session.position.isMini

    private val callback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (isMaximized) {
                    layer.session.position.minimize()
                } else {
                    isEnabled = false
                    activity.onBackPressedDispatcher.onBackPressed()
                }
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (isMaximized) layer.session.position.hold(backEvent.progress)
            }

            override fun handleOnBackCancelled() {
                if (isMaximized) layer.session.position.maximize()
            }
        }

    fun attach() = activity.onBackPressedDispatcher.addCallback(callback)

    @Composable
    fun Handling() {
        val handles = isMaximized
        SideEffect { callback.isEnabled = handles }
    }
}
