package com.github.libretube.ui.video

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

/** Back leaves full screen, then minimizes the player, and then is left to what is behind it. */
internal class VideoBack(
    private val activity: ComponentActivity,
    private val layer: VideoPlayerLayer,
) {
    private val isFullscreen
        get() = layer.isOpen && layer.isFullscreen

    private val isMaximized
        get() = layer.isOpen && !layer.session.position.isMini

    private val callback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                when {
                    isFullscreen -> layer.leaveFullscreen()
                    isMaximized -> layer.minimize()
                    else -> {
                        isEnabled = false
                        activity.onBackPressedDispatcher.onBackPressed()
                    }
                }
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (isMaximized && !isFullscreen) layer.session.position.hold(backEvent.progress)
            }

            override fun handleOnBackCancelled() {
                if (isMaximized && !isFullscreen) layer.session.position.maximize()
            }
        }

    fun attach() = activity.onBackPressedDispatcher.addCallback(callback)

    @Composable
    fun Handling() {
        val handles = isFullscreen || isMaximized
        SideEffect { callback.isEnabled = handles }
    }
}
